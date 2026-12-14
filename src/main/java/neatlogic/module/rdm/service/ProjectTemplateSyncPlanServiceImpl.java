package neatlogic.module.rdm.service;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import neatlogic.framework.exception.core.ApiRuntimeException;
import neatlogic.framework.rdm.dto.AppVo;
import neatlogic.framework.rdm.dto.ProjectTemplateAppTypeVo;
import neatlogic.framework.rdm.dto.ProjectTemplateVo;
import neatlogic.framework.rdm.event.RdmEventRuntimeCapabilityFactory;
import neatlogic.framework.rdm.event.RdmTemplateEventService;
import neatlogic.module.rdm.dao.mapper.ProjectTemplateSyncMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.util.HashMap;
import java.util.Map;

/** 跨模块协调最终配置，事件的树比较、依赖解析及写入由商业模块提供。 */
@Service
public class ProjectTemplateSyncPlanServiceImpl implements ProjectTemplateSyncPlanService {
    @Resource
    private ProjectTemplateSyncMapper mapper;
    @Resource
    private ProjectTemplateConfigSyncService configs;

    @Override
    public JSONObject inspect(ProjectTemplateVo template, JSONObject input, JSONObject ids, String phase, boolean lock) {
        Long id = input.getLong("projectId");
        JSONObject row = mapper.project(template.getId(), id, lock);
        if (row == null || row.getIntValue("isClosed") != 0) {
            throw new ApiRuntimeException("rdmsync.unavailable", id);
        }
        if (lock) {
            mapper.lockApps(id);
        }
        JSONObject plan = TemplateSyncSelection.init(input, ids);
        plan.put("name", row.getString("name"));
        configs.process(template, id, plan, phase);
        events(template, plan, false);
        TemplateSyncSelection.validate(plan, input.getJSONObject("actions"));
        return plan;
    }

    /** 仅在模板应用范围内合并，项目独有应用不产生停用候选。 */
    private void events(ProjectTemplateVo template, JSONObject plan, boolean execute) {
        RdmTemplateEventService provider = RdmEventRuntimeCapabilityFactory.templateService();
        JSONArray selected = plan.getJSONArray("selected");
        boolean requested = selected.stream().anyMatch(k -> k.toString().startsWith("event:"));
        if (provider == null) {
            if (requested) {
                throw new ApiRuntimeException("rdmsync.license");
            }
            return;
        }
        if (execute && !requested) {
            return;
        }
        Long projectId = plan.getLong("projectId");
        Map<String, AppVo> apps = new HashMap<>();
        for (AppVo app : configs.listApps(projectId)) {
            apps.put(app.getType(), app);
        }
        JSONArray added = new JSONArray();
        plan.put("newApps", added);
        for (ProjectTemplateAppTypeVo entry : template.getAppTypeList()) {
            String type = entry.getAppType();
            boolean chosen = selected.stream().anyMatch(k -> k.toString().startsWith("event:" + type + ":"));
            if (execute && !chosen) {
                continue;
            }
            AppVo app = apps.get(type);
            if (app == null) {
                if (execute) {
                    throw new ApiRuntimeException("rdmsync.changed");
                }
                app = new AppVo();
                app.setType(type);
                app.setProjectId(projectId);
                added.add(type);
            }
            JSONObject target = plan.getJSONObject("apps").getJSONObject(type);
            if (target == null) {
                target = new JSONObject();
            }
            provider.syncEvents(app, entry.getConfig(), target, plan, execute);
        }
    }

    /** 任务已在后台线程中，挂起事务直接准备表结构，避免占用线程等待同池的子任务。 */
    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void prepare(ProjectTemplateVo template, JSONObject plan) {
        configs.process(template, plan.getLong("projectId"), plan, "prepare");
    }

    @Override
    public void apply(ProjectTemplateVo template, JSONObject plan) {
        configs.process(template, plan.getLong("projectId"), plan, "apply");
        // 事件写入使用新属性与状态的真实 ID，审计使用执行阶段的完整树。
        plan.getJSONArray("items").removeIf(i -> "event".equals(((JSONObject)i).getString("type")));
        events(template, plan, true);
        requireValid(plan);
    }

    /** 包括跨模块补选依赖在内的任一错误都禁止继续写入。 */
    static void requireValid(JSONObject plan) {
        if (!plan.getJSONArray("errors").isEmpty()) {
            throw new ApiRuntimeException("rdmsync.invalid", plan.getJSONArray("errors").getString(0));
        }
        if (!plan.getJSONArray("required").isEmpty()) {
            throw new ApiRuntimeException("rdmsync.invalid", plan.getJSONArray("required").toJSONString());
        }
    }
}
