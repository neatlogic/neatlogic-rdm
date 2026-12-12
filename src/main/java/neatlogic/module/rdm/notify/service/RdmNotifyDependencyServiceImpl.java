package neatlogic.module.rdm.notify.service;

import com.alibaba.fastjson.JSONObject;
import neatlogic.framework.dependency.core.DependencyManager;
import neatlogic.framework.rdm.dto.AppVo;
import neatlogic.framework.rdm.dto.ProjectTemplateAppTypeVo;
import neatlogic.framework.rdm.dto.ProjectTemplateVo;
import neatlogic.framework.rdm.dto.ProjectVo;
import neatlogic.module.rdm.dependency.NotifyPolicy2RdmTargetDependencyHandler;
import org.springframework.stereotype.Service;

import java.util.List;

/** 由模板服务在同一事务内维护通知策略依赖，跟随全局默认时不绑定当前默认策略。 */
@Service
public class RdmNotifyDependencyServiceImpl implements RdmNotifyDependencyService {
    @Override
    public void saveTemplate(ProjectTemplateVo template) {
        // 每条策略只属于一个业务分类。按模板整体解除，可一并清理已移除或当前不可用的应用。
        deleteTemplate(template);
        String target = "template#" + template.getId();
        register(template.getConfig(), target, null);
        for (ProjectTemplateAppTypeVo app : template.getAppTypeList()) {
            register(app.getConfig(), target, app.getAppType());
        }
    }

    @Override
    public void deleteTemplate(ProjectTemplateVo template) {
        DependencyManager.delete(NotifyPolicy2RdmTargetDependencyHandler.class, "template#" + template.getId());
    }

    @Override
    public void createProject(ProjectVo project, List<AppVo> apps) {
        register(project.getConfig(), "project#" + project.getId(), null);
        for (AppVo app : apps) {
            register(app.getConfig(), "app#" + app.getId(), null);
        }
    }

    /** 模板应用没有独立 ID，额外记录应用类型，供引用详情定位到通知页签。 */
    private void register(JSONObject config, String target, String templateAppType) {
        if (config == null) {
            return;
        }
        JSONObject policy = config.getJSONObject("notifyPolicyConfig");
        if (policy == null || policy.getIntValue("isCustom") != 1 || policy.getLong("policyId") == null) {
            return;
        }
        JSONObject location = null;
        if (templateAppType != null) {
            location = new JSONObject();
            location.put("appType", templateAppType);
        }
        DependencyManager.insert(NotifyPolicy2RdmTargetDependencyHandler.class, policy.getLong("policyId"), target, location);
    }
}
