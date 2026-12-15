package neatlogic.module.rdm.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import neatlogic.framework.rdm.attrhandler.code.AttrHandlerFactory;
import neatlogic.framework.rdm.attrhandler.code.IAttrValueHandler;
import neatlogic.framework.rdm.dto.*;
import neatlogic.framework.rdm.enums.AttrType;
import neatlogic.framework.rdm.enums.core.AppTypeManager;
import neatlogic.framework.rdm.event.RdmEventRuntimeCapabilityFactory;
import neatlogic.framework.rdm.event.RdmTemplateEventService;
import neatlogic.framework.rdm.exception.AppTypeIsEmptyException;
import neatlogic.framework.rdm.exception.ProjectNotAuthException;
import neatlogic.framework.rdm.exception.ProjectTemplateNotFoundException;
import neatlogic.framework.rdm.exception.event.RdmEventCapabilityUnavailableException;
import neatlogic.module.rdm.auth.ProjectAuthManager;
import neatlogic.module.rdm.dao.mapper.AppMapper;
import neatlogic.module.rdm.dao.mapper.AttrMapper;
import neatlogic.module.rdm.dao.mapper.ProjectMapper;
import neatlogic.module.rdm.dao.mapper.ProjectTemplateMapper;
import neatlogic.module.rdm.exception.RdmTemplateConfigException;
import neatlogic.module.rdm.notify.service.RdmNotifyConfigService;
import neatlogic.module.rdm.notify.service.RdmNotifyDependencyService;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.util.*;
import java.util.stream.Collectors;

/** 按模板和应用类型隔离配置，项目内的所有引用都重新绑定到新生成的 ID。 */
@Service
public class ProjectTemplateServiceImpl implements ProjectTemplateService {
    @Resource
    private ProjectTemplateMapper projectTemplateMapper;
    @Resource
    private ProjectMapper projectMapper;
    @Resource
    private AppMapper appMapper;
    @Resource
    private AttrMapper attrMapper;
    @Resource
    private RdmNotifyConfigService notifyConfigService;
    @Resource
    private RdmNotifyDependencyService notifyDependencyService;

    @Override
    public ProjectTemplateVo getTemplate(Long id) {
        ProjectTemplateVo template = projectTemplateMapper.getProjectTemplateById(id);
        if (template != null) {
            for (ProjectTemplateAppTypeVo app : template.getAppTypeList()) {
                TemplateAppConfig.normalize(app);
                if (RdmEventRuntimeCapabilityFactory.templateService() == null) {
                    app.getConfig().remove("eventList");
                }
            }
        }
        return template;
    }

    /** 建项目、修改和删除模板都先锁定同一来源，避免并发停用或删除后仍创建项目。 */
    private ProjectTemplateVo lockTemplate(Long id) {
        ProjectTemplateVo template = projectTemplateMapper.getProjectTemplateForUpdate(id);
        if (template == null) {
            throw new ProjectTemplateNotFoundException(id);
        }
        return template;
    }

    @Override
    @Transactional
    public void deleteTemplate(Long id) {
        ProjectTemplateVo template = lockTemplate(id);
        if (projectTemplateMapper.hasProjectByTemplateId(id)) {
            throw new RdmTemplateConfigException(template.getName(), "inuse");
        }
        notifyDependencyService.deleteTemplate(template);
        projectTemplateMapper.deleteProjectTemplateAppTypeByTemplateId(id);
        projectTemplateMapper.deleteProjectTemplate(id);
    }

    @Override
    @Transactional
    public Long saveTemplate(ProjectTemplateVo template, boolean isNew) {
        ProjectTemplateVo saved = null;
        if (!isNew) {
            saved = lockTemplate(template.getId());
        }
        List<ProjectTemplateAppTypeVo> hidden = prepareDraft(template, saved);
        if (isNew) {
            projectTemplateMapper.insertProjectTemplate(template);
        } else {
            projectTemplateMapper.updateProjectTemplate(template);
            projectTemplateMapper.deleteProjectTemplateAppTypeByTemplateId(template.getId());
        }
        int sort = 1;
        for (ProjectTemplateAppTypeVo app : template.getAppTypeList()) {
            app.setTemplateId(template.getId());
            app.setSort(sort++);
            projectTemplateMapper.insertProjectTemplateAppType(app);
        }
        for (ProjectTemplateAppTypeVo app : hidden) {
            app.setTemplateId(template.getId());
            projectTemplateMapper.insertProjectTemplateAppType(app);
        }
        notifyDependencyService.saveTemplate(template);
        return template.getId();
    }

    @Override
    public void validateDraft(ProjectTemplateVo template) {
        ProjectTemplateVo saved = projectTemplateMapper.getProjectTemplateById(template.getId());
        if (saved == null) {
            throw new ProjectTemplateNotFoundException(template.getId());
        }
        prepareDraft(template, saved);
    }

    /** 同步预览与模板保存使用相同的校验和旧配置合并规则。 */
    private List<ProjectTemplateAppTypeVo> prepareDraft(ProjectTemplateVo template, ProjectTemplateVo saved) {
        Map<String, ProjectTemplateAppTypeVo> previous = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        List<ProjectTemplateAppTypeVo> hidden = new ArrayList<>();
        RdmTemplateEventService events = RdmEventRuntimeCapabilityFactory.templateService();
        if (saved != null) {
            // 兼容未提交扩展字段的旧客户端，保留其他设置。
            saved.getConfig().forEach(template.getConfig()::putIfAbsent);
            for (ProjectTemplateAppTypeVo app : saved.getStoredApps()) {
                if (AppTypeManager.isContain(app.getAppType())) {
                    previous.put(app.getAppType(), app);
                } else {
                    // 未安装对应模块时，页面看不到该应用，不能随整表重写丢失配置。
                    hidden.add(app);
                }
            }
        }
        if (CollectionUtils.isEmpty(template.getAppTypeList())) {
            throw new AppTypeIsEmptyException();
        }
        prepareEvents(template, previous, events);
        validate(template, previous, events);
        return hidden;
    }

    /** 客户端未提交事件时沿用数据库原值，只有授权有效时才允许显式清空。 */
    private void prepareEvents(ProjectTemplateVo template, Map<String, ProjectTemplateAppTypeVo> previous,
                               RdmTemplateEventService events) {
        Set<String> submitted = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (ProjectTemplateAppTypeVo app : template.getAppTypeList()) {
            submitted.add(app.getAppType());
            JSONObject config = app.getConfig();
            ProjectTemplateAppTypeVo old = previous.get(app.getAppType());
            if (config != null && config.containsKey("eventList")) {
                if (events == null) {
                    throw new RdmEventCapabilityUnavailableException();
                }
                if (!(config.get("eventList") instanceof JSONArray)) {
                    throw new RdmTemplateConfigException(app.getAppType() + " / eventList", "invalid");
                }
            } else if (hasEvents(old)) {
                if (config == null) {
                    TemplateAppConfig.normalize(app);
                }
                app.getConfig().put("eventList", old.getConfig().get("eventList"));
            }
        }
        if (events == null) {
            for (ProjectTemplateAppTypeVo app : previous.values()) {
                if (!submitted.contains(app.getAppType()) && hasEvents(app)) {
                    throw new RdmEventCapabilityUnavailableException();
                }
            }
        }
    }

    /** 仅识别有无事件，具体插件内容由商业模块处理。 */
    private boolean hasEvents(ProjectTemplateAppTypeVo app) {
        return app != null && app.getConfig() != null && CollectionUtils.isNotEmpty(app.getConfig().getJSONArray("eventList"));
    }

    /** 先检查全部应用，再写项目及其业务表。 */
    private void validate(ProjectTemplateVo template, Map<String, ProjectTemplateAppTypeVo> previous,
                          RdmTemplateEventService events) {
        if (CollectionUtils.isEmpty(template.getAppTypeList())) {
            throw new AppTypeIsEmptyException();
        }
        notifyConfigService.validateTemplate("project", template.getConfig());
        Set<String> types = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (ProjectTemplateAppTypeVo app : template.getAppTypeList()) {
            if (!types.add(app.getAppType())) {
                throw new RdmTemplateConfigException(app.getAppType(), "duplicate");
            }
        }
        // 同一次保存中允许先配置再停用。新模板、项目另存及建项目均须保留随来源带入的策略。
        boolean targetLocked = !previous.isEmpty() && !previous.containsKey(TemplateRelStrategy.TARGET)
                && !types.contains(TemplateRelStrategy.TARGET);
        for (ProjectTemplateAppTypeVo app : template.getAppTypeList()) {
            ProjectTemplateAppTypeVo oldApp = previous.get(app.getAppType());
            TemplateAppConfig oldConfig = null;
            if (oldApp != null) {
                oldConfig = TemplateAppConfig.normalize(oldApp);
            }
            TemplateAppConfig.normalize(app).validate(oldConfig);
            TemplateRelStrategy.prepare(app, oldApp, targetLocked);
            if (oldApp != null && oldApp.getConfig().containsKey("notifyPolicyConfig")) {
                app.getConfig().putIfAbsent("notifyPolicyConfig", oldApp.getConfig().get("notifyPolicyConfig"));
            }
            notifyConfigService.validateTemplate(app.getAppType(), app.getConfig());
            if (events != null && hasEvents(app)) {
                events.validate(app.getAppType(), app.getConfig());
            }
        }
    }

    /** 接口仍要求模板管理权限，复制已有事件规则时还须具有源项目配置权限。 */
    @Override
    @Transactional
    public ProjectTemplateResultVo saveFromProject(ProjectVo project, String name) {
        RdmTemplateEventService events = RdmEventRuntimeCapabilityFactory.templateService();
        boolean hasRules = projectTemplateMapper.hasProjectEvents(project.getId());
        if (events != null && hasRules && !ProjectAuthManager.canManageSettings(project)) {
            throw new ProjectNotAuthException(project.getName());
        }
        List<AppAttrVo> attrs = projectMapper.getAppAttrByProjectId(project.getId());
        List<AppStatusVo> statuses = projectMapper.getAppStatusByProjectId(project.getId());
        List<AppStatusRelVo> relations = projectMapper.getAppStatusRelByProjectId(project.getId());
        ProjectTemplateVo template = new ProjectTemplateVo();
        template.setName(name);
        template.setIsActive(1);
        notifyConfigService.copyToTemplate("project", project.getConfig(), template.getConfig(), null);
        List<ProjectTemplateAppTypeVo> apps = new ArrayList<>();
        List<AppVo> projectApps = project.getAppList();
        for (AppVo app : projectApps) {
            // 模板只列出已启用的目标。解析来源应用的旧策略时仍需在完整列表中查找已停用的测试用例。
            if (TemplateRelStrategy.TARGET.equalsIgnoreCase(app.getType()) && Integer.valueOf(0).equals(app.getIsActive())) {
                continue;
            }
            JSONObject config = new JSONObject();
            JSONArray strategies = TemplateRelStrategy.fromProject(app, projectApps);
            if (!strategies.isEmpty()) {
                config.put(TemplateRelStrategy.KEY, strategies);
            }
            List<AppAttrVo> appAttrs = attrs.stream().filter(a -> app.getId().equals(a.getAppId())).collect(Collectors.toList());
            config.put("attrList", JSON.toJSON(appAttrs));
            notifyConfigService.copyToTemplate(app.getType(), app.getConfig(), config, appAttrs);
            List<AppStatusVo> appStatuses = statuses.stream().filter(s -> app.getId().equals(s.getAppId())).collect(Collectors.toList());
            config.put("statusList", JSON.toJSON(appStatuses));
            if (events != null && hasRules) {
                app.setAttrList(appAttrs);
                app.setStatusList(appStatuses);
                app.setProjectId(project.getId());
                events.exportEvents(app, config);
            }
            config.put("statusRelList", JSON.toJSON(relations.stream().filter(r -> app.getId().equals(r.getAppId())).collect(Collectors.toList())));
            ProjectTemplateAppTypeVo entry = new ProjectTemplateAppTypeVo();
            entry.setAppType(app.getType());
            entry.setConfig(config);
            apps.add(entry);
        }
        template.setAppTypeList(apps);
        Long templateId = saveTemplate(template, true);
        return new ProjectTemplateResultVo(templateId, hasRules && events == null, null);
    }

    @Override
    @Transactional
    public ProjectTemplateResultVo createProject(ProjectVo project) {
        ProjectTemplateVo template = lockTemplate(project.getTemplateId());
        if (!Integer.valueOf(1).equals(template.getIsActive())) {
            throw new RdmTemplateConfigException(template.getName(), "inactive");
        }
        RdmTemplateEventService events = RdmEventRuntimeCapabilityFactory.templateService();
        boolean skipped = events == null && CollectionUtils.isNotEmpty(template.getStoredApps())
                && template.getStoredApps().stream().anyMatch(this::hasEvents);
        validate(template, Collections.emptyMap(), events);
        project.setType(template.getName());
        // 首次创建通知也使用模板策略，忽略建项请求中未经校验的扩展配置。
        JSONObject projectConfig = new JSONObject();
        notifyConfigService.copyFromTemplate("project", template.getConfig(), projectConfig, null);
        project.setConfigStr(null);
        project.setConfig(projectConfig);
        projectMapper.insertProject(project);
        List<AppVo> apps = new ArrayList<>();
        for (ProjectTemplateAppTypeVo entry : template.getAppTypeList()) {
            AppVo app = new AppVo();
            app.setProjectId(project.getId());
            app.setType(entry.getAppType());
            app.setSort(entry.getSort());
            app.setIsActive(1);
            JSONArray strategies = TemplateRelStrategy.fromTemplate(entry);
            if (!strategies.isEmpty()) {
                app.getConfig().put(TemplateRelStrategy.KEY, strategies);
            }
            appMapper.insertApp(app);
            createAttrs(app, entry.getConfig().getJSONArray("attrList"), template);
            // 插入属性后才能用新项目的属性 UUID 绑定通知参数。
            if (entry.getConfig().containsKey("notifyPolicyConfig")) {
                notifyConfigService.copyFromTemplate(app.getType(), entry.getConfig(), app.getConfig(), app.getAttrList());
                appMapper.saveAppConfig(app);
            }
            createStatuses(app, entry.getConfig());
            if (events != null && hasEvents(entry)) {
                events.importEvents(app, entry.getConfig());
            }
            apps.add(app);
        }
        notifyDependencyService.createProject(project, apps);
        return new ProjectTemplateResultVo(project.getId(), skipped, apps);
    }

    /** 保留内置属性的兼容规则，忽略已经移除的内置类型。 */
    private void createAttrs(AppVo app, JSONArray attrs, ProjectTemplateVo template) {
        if (attrs.isEmpty()) {
            addDefaultAttrs(app, template);
            return;
        }
        for (int i = 0; i < attrs.size(); i++) {
            // 模板 UUID 仅供模板内部使用，新项目按属性主键生成自己的 UUID。
            JSONObject row = new JSONObject(new HashMap<>(attrs.getJSONObject(i)));
            row.remove("uuid");
            AppAttrVo attr = row.toJavaObject(AppAttrVo.class);
            attr.setId(null);
            attr.setAppId(app.getId());
            attr.setSort(i + 1);
            if (attr.getIsRequired() == null) {
                attr.setIsRequired(0);
            }
            if (attr.getIsActive() == null) {
                attr.setIsActive(0);
            }
            if (attr.getIsPrivate() == null) {
                attr.setIsPrivate(0);
            }
            if (StringUtils.isBlank(attr.getStatKey())) {
                attr.setStatKey(null);
            }
            if (attr.getIsPrivate() == 0 || (attr.getIsPrivate() == 1 && AttrType.get(attr.getType()) != null)) {
                app.addAppAttr(attr);
                attrMapper.insertAppAttr(attr);
            }
        }
    }

    /** 未配置属性的应用仍按已启用应用和内置处理器初始化。 */
    private void addDefaultAttrs(AppVo app, ProjectTemplateVo template) {
        AttrType[] types = AppTypeManager.getAttrList(app.getType());
        if (types == null) {
            return;
        }
        int sort = 1;
        for (AttrType type : types) {
            IAttrValueHandler handler = AttrHandlerFactory.getHandler(type.getType());
            if (handler == null || (handler.getBelong() != null && template.getAppTypeList().stream()
                    .noneMatch(a -> a.getAppType().equalsIgnoreCase(handler.getBelong())))) {
                continue;
            }
            AppAttrVo attr = new AppAttrVo();
            attr.setName(type.getName());
            attr.setLabel(type.getLabel());
            attr.setType(type.getType());
            attr.setSort(sort++);
            attr.setIsRequired(0);
            attr.setIsPrivate(1);
            attr.setIsActive(1);
            attr.setAppId(app.getId());
            app.addAppAttr(attr);
            attrMapper.insertAppAttr(attr);
        }
    }

    /** 在当前应用内将 UUID 和属性唯一标识分别转换成项目状态 ID 和属性 ID。 */
    private void createStatuses(AppVo app, JSONObject config) {
        Map<String, Long> attrIds = new HashMap<>();
        if (app.getAttrList() != null) {
            for (AppAttrVo attr : app.getAttrList()) {
                attrIds.put(attr.getName(), attr.getId());
            }
        }
        Map<String, Long> statusIds = new HashMap<>();
        statusIds.put("0", 0L);
        app.setStatusList(new ArrayList<>());
        JSONArray statuses = config.getJSONArray("statusList");
        for (int i = 0; i < statuses.size(); i++) {
            AppStatusVo status = statuses.getObject(i, AppStatusVo.class);
            status.setAppId(app.getId());
            status.setId(null);
            statusIds.put(statuses.getJSONObject(i).getString("uuid"), status.getId());
            appMapper.insertAppStatus(status);
            app.getStatusList().add(status);
        }
        JSONArray relations = config.getJSONArray("statusRelList");
        for (int i = 0; i < relations.size(); i++) {
            JSONObject row = relations.getJSONObject(i);
            AppStatusRelVo rel = new AppStatusRelVo();
            rel.setAppId(app.getId());
            rel.setFromStatusId(statusIds.get(row.getString("fromStatusUuid")));
            rel.setToStatusId(statusIds.get(row.getString("toStatusUuid")));
            JSONObject settings = row.getJSONObject("config");
            if (settings != null) {
                // 不把新项目的 ID 回写到模板对象。
                JSONObject copy = JSON.parseObject(settings.toJSONString());
                JSONArray required = copy.getJSONArray("requiredAttrList");
                for (int j = 0; j < required.size(); j++) {
                    JSONObject attr = required.getJSONObject(j);
                    String name = attr.getString("attrName");
                    if (!attrIds.containsKey(name)) {
                        throw new RdmTemplateConfigException(app.getType() + " / " + name, "reference");
                    }
                    attr.put("attrId", attrIds.get(name));
                }
                rel.setConfig(copy);
            }
            appMapper.insertAppStatusRel(rel);
        }
    }
}
