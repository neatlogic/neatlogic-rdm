package neatlogic.module.rdm.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import neatlogic.framework.asynchronization.threadlocal.UserContext;
import neatlogic.framework.auth.core.AuthActionChecker;
import neatlogic.framework.exception.core.ApiRuntimeException;
import neatlogic.framework.rdm.auth.label.PROJECT_TEMPLATE_MANAGE;
import neatlogic.framework.rdm.dto.ProjectTemplateVo;
import neatlogic.framework.rdm.enums.core.AppTypeManager;
import neatlogic.framework.rdm.event.RdmEventRuntimeCapabilityFactory;
import neatlogic.framework.util.SnowflakeUtil;
import neatlogic.framework.util.XssUtil;
import neatlogic.module.rdm.dao.mapper.ProjectTemplateMapper;
import neatlogic.module.rdm.dao.mapper.ProjectTemplateSyncMapper;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.util.*;

/** 模板编辑和关联项目同步共用项目模板管理权限。 */
@Service
public class ProjectTemplateSyncServiceImpl implements ProjectTemplateSyncService {
    @Resource
    private ProjectTemplateService templates;
    @Resource
    private ProjectTemplateMapper templateMapper;
    @Resource
    private ProjectTemplateSyncMapper mapper;
    @Resource
    private ProjectTemplateSyncPlanService planner;
    @Resource
    private ProjectTemplateSyncTaskService tasks;

    /** 后台任务也需以原操作者身份校验项目模板管理权限。 */
    static String authorize() {
        if (!AuthActionChecker.check(PROJECT_TEMPLATE_MANAGE.class)) {
            throw new ApiRuntimeException("rdmsync.denied");
        }
        return UserContext.get().getUserUuid();
    }

    /** 约束分页大小，禁止客户端传入偏移或商业授权标记。 */
    private void page(JSONObject input) {
        authorize();
        int size = Math.min(100, Math.max(1, input.getIntValue("pageSize")));
        input.put("pageSize", size);
        input.put("offset", (long)(Math.max(1, input.getIntValue("currentPage")) - 1) * size);
    }

    /** 统一列表返回结构。 */
    private JSONObject rows(int count, List<JSONObject> data) {
        JSONObject result = new JSONObject();
        result.put("rowNum", count);
        result.put("tbodyList", data);
        return result;
    }

    @Override
    public JSONObject projectSearch(JSONObject input) {
        page(input);
        JSONObject result = rows(mapper.countProjects(input), mapper.projects(input));
        result.put("busy", mapper.active(input.getLong("templateId")) != null);
        return result;
    }

    /** 草稿不落库，使用服务端模板校验及历史引用归一化。 */
    private ProjectTemplateVo source(JSONObject input) {
        Long templateId = input.getLong("templateId");
        JSONObject draft = input.getJSONObject("template");
        if (draft == null) {
            ProjectTemplateVo template = templates.getTemplate(templateId);
            if (template == null) {
                throw new ApiRuntimeException("rdmsync.missing");
            }
            return template;
        }
        if (!templateId.equals(draft.getLong("id")) || StringUtils.isBlank(draft.getString("name"))
                || draft.getString("name").length() > 50 || !Arrays.asList(0, 1).contains(draft.getInteger("isActive"))
                || !(draft.get("appTypeList") instanceof JSONArray)) {
            throw new ApiRuntimeException("rdmsync.invalid", "template");
        }
        XssUtil.escapeXss(draft, "name");
        ProjectTemplateVo template = JSON.parseObject(draft.toJSONString(), ProjectTemplateVo.class);
        templates.validateDraft(template);
        return template;
    }

    /** 对每个项目从同一模板快照重新构造临时数据，忽略客户端伪造的差异及业务 ID。 */
    private List<JSONObject> inspect(ProjectTemplateVo template, JSONObject input, String phase, Map<Long,JSONObject> retry) {
        List<JSONObject> result = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        String snapshot = TemplateSyncSelection.json(template);
        for (Object obj : input.getJSONArray("projects")) {
            if (!(obj instanceof JSONObject)) {
                throw new ApiRuntimeException("rdmsync.invalid", "projects");
            }
            JSONObject request = (JSONObject)obj;
            Long projectId = request.getLong("projectId");
            if (projectId == null || !seen.add(projectId)) {
                throw new ApiRuntimeException("rdmsync.invalid", "projectId");
            }
            JSONObject ids = new JSONObject();
            if (retry != null) {
                if (!retry.containsKey(projectId)) {
                    throw new ApiRuntimeException("rdmsync.changed");
                }
                ids = retry.get(projectId).getJSONObject("ids");
            }
            JSONObject clean = TemplateSyncSelection.init(request, ids);
            JSONObject plan = planner.inspect(JSON.parseObject(snapshot, ProjectTemplateVo.class), clean, ids, phase, false);
            result.add(plan);
        }
        if (result.isEmpty()) {
            throw new ApiRuntimeException("rdmsync.invalid", "projects");
        }
        return result;
    }

    /** 应用类型作为匹配键，页面另用已注册应用的本地化名称。 */
    private void label(JSONObject item) {
        String type = item.getString("appType");
        if (StringUtils.isNotBlank(type) && !"project".equals(type)) {
            item.put("appTypeName", AppTypeManager.getLabel(type));
        }
    }

    /** 差异只包含业务配置，内部快照及预分配 ID 不出服务层。 */
    private JSONObject response(List<JSONObject> plans) {
        JSONObject result = new JSONObject();
        JSONArray projects = new JSONArray();
        for (JSONObject plan : plans) {
            JSONObject visible = TemplateSyncSelection.visible(plan);
            for (Object item : visible.getJSONArray("items")) {
                label((JSONObject)item);
            }
            TemplateSyncSelection.redact(visible.getJSONArray("items"));
            projects.add(visible);
        }
        result.put("projects", projects);
        return result;
    }

    @Override
    public JSONObject preview(JSONObject input) {
        authorize();
        return response(inspect(source(input), input, "preview", null));
    }

    @Override
    public JSONObject check(JSONObject input) {
        String operator = authorize();
        ProjectTemplateVo template = source(input);
        List<JSONObject> plans = inspect(template, input, "check", null);
        JSONObject result = response(plans);
        if (plans.stream().allMatch(p -> p.getJSONArray("errors").isEmpty() && p.getJSONArray("required").isEmpty())) {
            result.put("confirmation", TemplateSyncSelection.confirmation(template, plans, operator));
        }
        return result;
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public JSONObject submit(JSONObject input) {
        String operator = authorize();
        Long id = input.getLong("templateId");
        // 同一模板上的保存、任务创建及删除共用行锁，检查与登记在同一事务完成。
        if (templateMapper.getProjectTemplateForUpdate(id) == null) {
            throw new ApiRuntimeException("rdmsync.missing");
        }
        if (mapper.active(id) != null) {
            throw new ApiRuntimeException("rdmsync.busy");
        }
        Long retryId = input.getLong("retryTaskId");
        Map<Long,JSONObject> old = null;
        if (retryId != null) {
            if (input.get("template") != null || !id.equals(task(retryId).getLong("templateId"))) {
                throw new ApiRuntimeException("rdmsync.changed");
            }
            old = failures(retryId);
        }
        ProjectTemplateVo template = source(input);
        List<JSONObject> plans = inspect(template, input, "check", old);
        for (JSONObject plan : plans) {
            ProjectTemplateSyncPlanServiceImpl.requireValid(plan);
        }
        if (!TemplateSyncSelection.confirmation(template, plans, operator).equals(input.getString("confirmation"))) {
            throw new ApiRuntimeException("rdmsync.changed");
        }
        plans.removeIf(p -> p.getJSONArray("selected").isEmpty());
        if (plans.isEmpty()) {
            throw new ApiRuntimeException("rdmsync.invalid", "selected");
        }
        if (input.get("template") != null) {
            templates.saveTemplate(input.getJSONObject("template").toJavaObject(ProjectTemplateVo.class), false);
            template = templates.getTemplate(id);
        }
        Long taskId = SnowflakeUtil.uniqueLong();
        JSONObject task = new JSONObject();
        task.put("taskId", taskId);
        task.put("templateId", id);
        task.put("templateName", template.getName());
        task.put("snapshot", TemplateSyncSelection.json(template));
        task.put("operatorUuid", operator);
        task.put("totalCount", plans.size());
        task.put("retryTaskId", retryId);
        mapper.addTask(task);
        for (JSONObject plan : plans) {
            JSONObject selected = TemplateSyncSelection.init(plan, plan.getJSONObject("ids"));
            selected.put("actions", plan.get("actions"));
            selected.keySet().retainAll(Arrays.asList("projectId","selected","bindings","ids","actions"));
            plan.put("taskId", taskId);
            plan.put("selection", TemplateSyncSelection.json(selected));
            mapper.addProject(plan);
        }
        tasks.dispatch(taskId);
        JSONObject result = new JSONObject();
        result.put("taskId", taskId);
        return result;
    }

    @Override
    public JSONObject taskSearch(JSONObject input) {
        page(input);
        return rows(mapper.countTasks(input.getLong("templateId")), mapper.tasks(input));
    }

    /** 只访问摘要，避免任务查询返回完整模板。 */
    private JSONObject task(Long id) {
        JSONObject task = mapper.task(id);
        if (task == null) {
            throw new ApiRuntimeException("rdmsync.missing");
        }
        return task;
    }

    @Override
    public JSONObject taskGet(JSONObject input) {
        authorize();
        Long id = input.getLong("taskId");
        JSONObject task = task(id);
        List<JSONObject> projects = mapper.progress(id);
        if (RdmEventRuntimeCapabilityFactory.templateService() == null) {
            for (JSONObject project : projects) {
                if ("failed".equals(project.getString("status")) && project.getBooleanValue("eventRelated")) {
                    project.put("error", neatlogic.framework.util.$.t("rdmsync.restricted"));
                }
            }
        }
        projects.forEach(row -> row.remove("eventRelated"));
        task.put("projects", projects);
        return task;
    }

    @Override
    public JSONObject taskDetailSearch(JSONObject input) {
        page(input);
        input.put("events", RdmEventRuntimeCapabilityFactory.templateService() != null);
        List<JSONObject> list = mapper.details(input);
        for (JSONObject item : list) {
            label(item);
            item.put("before", JSON.parse(item.getString("beforeJson")));
            item.put("after", JSON.parse(item.getString("afterJson")));
            item.remove("beforeJson");
            item.remove("afterJson");
        }
        return rows(mapper.countDetails(input), list);
    }

    /** 重试只接受原任务中已失败的项目，不继承客户端传入的预分配 ID。 */
    private Map<Long,JSONObject> failures(Long id) {
        Map<Long,JSONObject> failures = new LinkedHashMap<>();
        for (JSONObject row : mapper.failures(id)) {
            failures.put(row.getLong("projectId"), JSON.parseObject(row.getString("selection")));
        }
        return failures;
    }

    @Override
    public JSONObject retryPreview(JSONObject input) {
        authorize();
        Long id = input.getLong("taskId");
        JSONObject task = task(id);
        ProjectTemplateVo template = source(task);
        boolean events = RdmEventRuntimeCapabilityFactory.templateService() != null;
        List<JSONObject> plans = new ArrayList<>();
        String snapshot = TemplateSyncSelection.json(template);
        for (JSONObject old : failures(id).values()) {
            Long projectId = old.getLong("projectId");
            JSONObject project = mapper.project(template.getId(), projectId, false);
            if (project == null || project.getIntValue("isClosed") != 0) {
                continue;
            }
            JSONObject empty = new JSONObject();
            empty.put("projectId", projectId);
            JSONObject preview = planner.inspect(JSON.parseObject(snapshot, ProjectTemplateVo.class), empty, new JSONObject(), "preview", false);
            JSONObject selection = TemplateSyncSelection.retry(old, preview, events);
            plans.add(planner.inspect(JSON.parseObject(snapshot, ProjectTemplateVo.class), selection, new JSONObject(), "preview", false));
        }
        JSONObject result = response(plans);
        result.put("templateId", template.getId());
        return result;
    }
}
