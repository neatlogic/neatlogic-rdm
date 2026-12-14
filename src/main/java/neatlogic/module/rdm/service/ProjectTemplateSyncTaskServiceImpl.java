package neatlogic.module.rdm.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import neatlogic.framework.asynchronization.thread.NeatLogicThread;
import neatlogic.framework.asynchronization.threadlocal.UserContext;
import neatlogic.framework.asynchronization.threadpool.TransactionSynchronizationPool;
import neatlogic.framework.dao.mapper.UserMapper;
import neatlogic.framework.dto.UserVo;
import neatlogic.framework.exception.core.ApiRuntimeException;
import neatlogic.framework.rdm.dto.ProjectTemplateVo;
import neatlogic.framework.service.AuthenticationInfoService;
import neatlogic.framework.util.$;
import neatlogic.framework.util.SnowflakeUtil;
import neatlogic.framework.util.UuidUtil;
import neatlogic.module.rdm.dao.mapper.ProjectTemplateSyncMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import javax.annotation.Resource;

/** 数据库租约保证只有当前执行者能写配置；配置、成功进度和审计同事务提交。 */
@Service
public class ProjectTemplateSyncTaskServiceImpl implements ProjectTemplateSyncTaskService {
    private static final Logger LOG = LoggerFactory.getLogger(ProjectTemplateSyncTaskServiceImpl.class);
    @Resource
    private ProjectTemplateSyncMapper mapper;
    @Resource
    private ProjectTemplateSyncPlanService planner;
    @Resource
    private PlatformTransactionManager transactionManager;
    @Resource
    private UserMapper userMapper;
    @Resource
    private AuthenticationInfoService authenticationInfoService;

    @Override
    public void dispatch(Long taskId) {
        TransactionSynchronizationPool.execute(new NeatLogicThread("RDM-TEMPLATE-SYNC-" + taskId) {
            @Override
            protected void execute() {
                consume(taskId);
            }
        });
    }

    @Override
    public void recover() {
        for (Long id : mapper.pending()) {
            dispatch(id);
        }
    }

    /** 按项目推进；进程异常退出后，其他节点只接管未完成项目。 */
    private void consume(Long id) {
        JSONObject lease = new JSONObject();
        lease.put("taskId", id);
        lease.put("worker", UuidUtil.randomUuid());
        if (mapper.claim(lease) != 1) {
            return;
        }
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        JSONObject row;
        while ((row = mapper.next(lease)) != null) {
            lease.put("projectId", row.getLong("projectId"));
            lease.put("step", "prepare");
            lease.remove("error");
            lease.remove("status");
            if (mapper.startProject(lease) == 0) {
                return;
            }
            JSONObject selection = JSON.parseObject(row.getString("selection"));
            UserContext original = UserContext.get();
            try {
                JSONObject task = mapper.owned(lease);
                if (task == null) {
                    return;
                }
                // 调度恢复不继承系统账户权限，每个项目均重新读取原操作者。
                restore(task.getString("operatorUuid"));
                ProjectTemplateVo template = JSON.parseObject(task.getString("snapshot"), ProjectTemplateVo.class);
                JSONObject plan = inspect(template, selection, false);
                planner.prepare(template, plan);
                lease.put("step", "apply");
                if (mapper.startProject(lease) == 0) {
                    return;
                }
                tx.execute(status -> {
                    JSONObject locked = mapper.owned(lease);
                    if (locked == null) {
                        return null;
                    }
                    restore(locked.getString("operatorUuid"));
                    ProjectTemplateVo current = JSON.parseObject(locked.getString("snapshot"), ProjectTemplateVo.class);
                    JSONObject checked = inspect(current, selection, true);
                    planner.apply(current, checked);
                    lease.put("status", "success");
                    audit(lease, checked);
                    lease.put("step", "done");
                    finish(lease);
                    return null;
                });
            } catch (RuntimeException ex) {
                LOG.error("模板同步失败，任务 {} 项目 {}", id, lease.get("projectId"), ex);
                String message = $.t("rdmsync.failed");
                if (ex instanceof ApiRuntimeException || ex instanceof IllegalStateException && ex.getCause() == null) {
                    message = ex.getMessage();
                }
                if ("done".equals(lease.getString("step"))) {
                    lease.put("step", "apply");
                }
                lease.put("error", message);
                lease.put("status", "failed");
                tx.execute(status -> {
                    if (mapper.owned(lease) != null) {
                        auditFailure(lease, selection);
                        finish(lease);
                    }
                    return null;
                });
            } finally {
                UserContext.init(original);
            }
        }
    }

    /** 失效、停用及权限被收回的操作者不能继续覆盖项目。 */
    private void restore(String uuid) {
        UserVo user = userMapper.getUserBaseInfoByUuidWithoutCache(uuid);
        if (user == null || !Integer.valueOf(1).equals(user.getIsActive()) || Integer.valueOf(1).equals(user.getIsDelete())) {
            throw new ApiRuntimeException("rdmsync.denied");
        }
        UserContext.init(user, authenticationInfoService.getAuthenticationInfo(uuid));
        ProjectTemplateSyncServiceImpl.authorize();
    }

    /** 同时防止被重新关联的项目、已关闭项目或已失效选择被写入。 */
    private JSONObject inspect(ProjectTemplateVo template, JSONObject selection, boolean lock) {
        JSONObject plan = planner.inspect(template, selection, selection.getJSONObject("ids"), "check", lock);
        ProjectTemplateSyncPlanServiceImpl.requireValid(plan);
        return plan;
    }

    /** 仅对实际选择的操作保存配置快照，敏感凭据不进入审计。 */
    private void audit(JSONObject lease, JSONObject plan) {
        for (Object raw : plan.getJSONArray("items")) {
            JSONObject item = (JSONObject)raw;
            if (!plan.getJSONArray("selected").contains(item.getString("key"))) {
                continue;
            }
            JSONObject detail = JSON.parseObject(TemplateSyncSelection.json(item));
            TemplateSyncSelection.redact(detail);
            detail.put("id", SnowflakeUtil.uniqueLong());
            detail.put("taskId", lease.get("taskId"));
            detail.put("projectId", lease.get("projectId"));
            detail.put("status", "success");
            detail.put("beforeJson", TemplateSyncSelection.json(detail.get("before")));
            detail.put("afterJson", TemplateSyncSelection.json(detail.get("after")));
            mapper.addDetail(detail);
        }
    }

    /** 项目回滚时只记录未完成的业务键，避免将计划内容误报为已写入的配置。 */
    private void auditFailure(JSONObject lease, JSONObject selection) {
        JSONObject actions = selection.getJSONObject("actions");
        for (String key : actions.keySet()) {
            String[] parts = key.split(":", 3);
            JSONObject detail = new JSONObject();
            detail.put("id", SnowflakeUtil.uniqueLong());
            detail.put("taskId", lease.get("taskId"));
            detail.put("projectId", lease.get("projectId"));
            detail.put("type", parts[0]);
            detail.put("appType", parts[1]);
            detail.put("name", key);
            detail.put("key", key);
            detail.put("action", actions.get(key));
            detail.put("status", "failed");
            // 混合同步时，商业规则的错误信息不写到公共配置明细。
            detail.put("error", $.t("rdmsync.failed"));
            mapper.addDetail(detail);
        }
    }

    /** 更新结果时复核本项目仍在执行中，避免恢复时重复计数。 */
    private void finish(JSONObject lease) {
        if (mapper.finishProject(lease) != 1 || mapper.finishStep(lease) != 1) {
            throw new ApiRuntimeException("rdmsync.changed");
        }
    }
}
