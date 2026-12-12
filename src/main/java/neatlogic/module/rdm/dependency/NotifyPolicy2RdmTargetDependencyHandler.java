/* Copyright (C) 2025 TechSure Co., Ltd. All Rights Reserved. */
package neatlogic.module.rdm.dependency;

import com.alibaba.fastjson.JSONObject;
import neatlogic.framework.asynchronization.threadlocal.TenantContext;
import neatlogic.framework.dependency.constvalue.FrameworkFromType;
import neatlogic.framework.dependency.core.DefaultDependencyHandlerBase;
import neatlogic.framework.dependency.core.IFromType;
import neatlogic.framework.dependency.dto.DependencyInfoVo;
import neatlogic.framework.dependency.dto.DependencyVo;
import neatlogic.framework.rdm.dto.AppVo;
import neatlogic.framework.rdm.dto.ProjectTemplateVo;
import neatlogic.framework.rdm.dto.ProjectVo;
import neatlogic.framework.rdm.enums.core.AppTypeManager;
import neatlogic.framework.util.$;
import neatlogic.module.rdm.dao.mapper.AppMapper;
import neatlogic.module.rdm.dao.mapper.ProjectMapper;
import neatlogic.module.rdm.dao.mapper.ProjectTemplateMapper;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.util.ArrayList;
import java.util.List;

/**
 * 通知策略到项目、模板及其应用的引用关系。
 */
@Component
public class NotifyPolicy2RdmTargetDependencyHandler extends DefaultDependencyHandlerBase {

    @Resource
    private ProjectMapper projectMapper;

    @Resource
    private AppMapper appMapper;

    @Resource
    private ProjectTemplateMapper projectTemplateMapper;

    @Override
    protected DependencyInfoVo parse(DependencyVo dependencyVo) {
        String[] target = dependencyVo.getTo().split("#", 2);
        if (target.length != 2) {
            return null;
        }
        Long targetId = Long.valueOf(target[1]);
        if ("template".equals(target[0])) {
            return parseTemplate(dependencyVo, targetId);
        }
        ProjectVo projectVo;
        String targetName;
        if ("project".equals(target[0])) {
            projectVo = projectMapper.getProjectById(targetId);
            if (projectVo == null) {
                return null;
            }
            targetName = projectVo.getName() + " / " + $.t("term.rdm.projectnotification");
        } else if ("app".equals(target[0])) {
            AppVo appVo = appMapper.getAppById(targetId);
            if (appVo == null) {
                return null;
            }
            projectVo = projectMapper.getProjectById(appVo.getProjectId());
            if (projectVo == null) {
                return null;
            }
            targetName = projectVo.getName() + " / " + appVo.getName();
        } else {
            return null;
        }
        JSONObject config = new JSONObject();
        config.put("projectId", projectVo.getId());
        config.put("targetType", target[0]);
        config.put("targetId", targetId);
        List<String> pathList = new ArrayList<>();
        pathList.add($.t("term.rdm.name"));
        pathList.add(projectVo.getName());
        String url = "/" + TenantContext.get().getTenantUuid() + "/rdm.html#/project-edit/${DATA.projectId}?notifyTargetType=${DATA.targetType}&notifyTargetId=${DATA.targetId}";
        return new DependencyInfoVo(dependencyVo.getTo(), config, targetName, pathList, url, getGroupName());
    }

    /** 模板引用按应用类型定位，避免套用项目应用的数据库 ID。 */
    private DependencyInfoVo parseTemplate(DependencyVo dependency, Long templateId) {
        ProjectTemplateVo template = projectTemplateMapper.getProjectTemplateById(templateId);
        if (template == null) {
            return null;
        }
        JSONObject config = new JSONObject();
        config.put("templateId", templateId.toString());
        String url = "/" + TenantContext.get().getTenantUuid() + "/rdm.html#/template-edit/${DATA.templateId}?notifyTargetType=${DATA.targetType}";
        String label;
        JSONObject location = dependency.getConfig();
        if (location != null && location.getString("appType") != null) {
            String appType = location.getString("appType");
            config.put("targetType", "app");
            config.put("appType", appType);
            url += "&appType=${DATA.appType}";
            label = StringUtils.defaultIfBlank(AppTypeManager.getLabel(appType), appType);
        } else {
            config.put("targetType", "project");
            label = $.t("term.rdm.projectnotification");
        }
        List<String> path = new ArrayList<>();
        path.add($.t("term.rdm.name"));
        path.add($.t("term.rdm.projecttemplate"));
        return new DependencyInfoVo(dependency.getTo(), config, template.getName() + " / " + label, path, url, getGroupName());
    }

    @Override
    public IFromType getFromType() {
        return FrameworkFromType.NOTIFY_POLICY;
    }
}
