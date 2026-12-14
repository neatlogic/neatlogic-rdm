package neatlogic.module.rdm.service;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import neatlogic.framework.asynchronization.threadlocal.TenantContext;
import neatlogic.framework.asynchronization.threadlocal.UserContext;
import neatlogic.framework.dependency.core.DependencyManager;
import neatlogic.framework.rdm.app.RdmAppCapability;
import neatlogic.framework.rdm.app.RdmAppCapabilityRegistry;
import neatlogic.framework.rdm.dto.*;
import neatlogic.framework.rdm.enums.core.AppTypeManager;
import neatlogic.framework.rdm.enums.core.IAppType;
import neatlogic.module.rdm.dao.mapper.AppMapper;
import neatlogic.module.rdm.dao.mapper.AttrMapper;
import neatlogic.module.rdm.dao.mapper.ProjectMapper;
import neatlogic.module.rdm.dao.mapper.ProjectSchemaMapper;
import neatlogic.module.rdm.dependency.NotifyPolicy2RdmTargetDependencyHandler;
import neatlogic.module.rdm.exception.RdmTemplateConfigException;
import neatlogic.module.rdm.notify.service.RdmNotifyConfigService;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.*;
import java.util.stream.Collectors;

import static neatlogic.module.rdm.service.TemplateSyncPlan.list;

/** 合并本次选择与项目当前配置，预览、执行共用一套匹配和校验逻辑。 */
@Service
public class ProjectTemplateConfigSyncServiceImpl implements ProjectTemplateConfigSyncService {
    private static final String POLICY = "notifyPolicyConfig";
    @Resource
    private ProjectMapper projectMapper;
    @Resource
    private AppMapper appMapper;
    @Resource
    private AttrMapper attrMapper;
    @Resource
    private ProjectSchemaMapper projectSchemaMapper;
    @Resource
    private RdmNotifyConfigService notifyConfigService;

    @Override
    public List<AppVo> listApps(Long projectId) {
        List<AppVo> apps = appMapper.listSyncApps(projectId);
        Map<Long, List<AppAttrVo>> attrs = projectMapper.getAppAttrByProjectId(projectId).stream()
                .collect(Collectors.groupingBy(AppAttrVo::getAppId));
        Map<Long, List<AppStatusVo>> statuses = projectMapper.getAppStatusByProjectId(projectId).stream()
                .collect(Collectors.groupingBy(AppStatusVo::getAppId));
        for (AppVo app : apps) {
            app.setAttrList(attrs.getOrDefault(app.getId(), Collections.emptyList()));
            app.setStatusList(statuses.getOrDefault(app.getId(), Collections.emptyList()));
        }
        return apps;
    }

    @Override
    public void process(ProjectTemplateVo template, Long projectId, JSONObject data, String phase) {
        TemplateSyncPlan plan = new TemplateSyncPlan(data, phase);
        ProjectVo project = projectMapper.getProjectById(projectId);
        List<AppVo> apps = listApps(projectId);
        Map<Long, List<AppStatusRelVo>> edges = projectMapper.getAppStatusRelByProjectId(projectId).stream()
                .collect(Collectors.groupingBy(AppStatusRelVo::getAppId));
        Map<String, AppVo> index = new LinkedHashMap<>();
        for (AppVo app : apps) {
            if (index.put(app.getType(), app) != null) {
                throw new RdmTemplateConfigException(app.getType(), "duplicate");
            }
        }
        notifications(plan, project, null, template.getConfig(), Collections.emptyMap(), false);
        Set<String> templateOrder = new LinkedHashSet<>();
        int last = apps.stream().mapToInt(AppVo::getSort).max().orElse(0);
        for (ProjectTemplateAppTypeVo source : template.getAppTypeList()) {
            String type = source.getAppType();
            if (!templateOrder.add(type)) {
                throw new RdmTemplateConfigException(type, "duplicate");
            }
            TemplateAppConfig.normalize(source).validate(null);
            AppVo app = index.get(type);
            boolean fresh = app == null;
            if (fresh) {
                app = new AppVo();
                app.setProjectId(projectId);
                app.setType(type);
                app.setSort(++last);
                app.setIsActive(0);
                app.setAttrList(Collections.emptyList());
                app.setStatusList(Collections.emptyList());
            }
            boolean activate = activation(plan, app, fresh);
            if (fresh && activate) {
                index.put(type, app);
            }
            mergeApp(plan, project, app, source, fresh, activate, apps, edges.getOrDefault(app.getId(), Collections.emptyList()));
        }
        sort(plan, apps, index, templateOrder);
        plan.finish();
    }

    /** 不可用的应用和已停用应用均不能越过启用检查去修改从属配置。 */
    private boolean activation(TemplateSyncPlan plan, AppVo app, boolean fresh) {
        String type = app.getType();
        String key = "app:" + type;
        IAppType available = AppTypeManager.get(type);
        String reason = null;
        if (available == null || !available.isValid()) {
            reason = "当前应用未安装或未授权";
        }
        String action = "enable";
        Object previous = app.getIsActive();
        if (fresh) {
            action = "add";
            previous = null;
        }
        boolean take = plan.item(key, type, app.getName(), action, previous, 1, false, reason);
        if (take && fresh) {
            app.setId(plan.reserve(key));
            app.setIsActive(1);
            plan.updates.add(() -> appMapper.insertApp(app));
        } else if (take && !Integer.valueOf(1).equals(app.getIsActive())) {
            app.setIsActive(1);
            plan.updates.add(() -> appMapper.updateAppIsActive(app.getId(), 1));
        }
        for (String chosen : plan.selected) {
            String[] parts = chosen.split(":", 3);
            if (parts.length >= 2 && type.equals(parts[1]) && !"app".equals(parts[0])
                    && (reason != null || !Integer.valueOf(1).equals(app.getIsActive()))) {
                plan.error(type + " 必须先启用应用，才能同步 " + chosen, key);
            }
        }
        return take;
    }

    /** 预期最终属性和状态也提供给商业模块做引用校验，禁止提前写入项目。 */
    private void mergeApp(TemplateSyncPlan plan, ProjectVo project, AppVo app, ProjectTemplateAppTypeVo source,
                          boolean fresh, boolean activate, List<AppVo> apps, List<AppStatusRelVo> edges) {
        JSONObject config = source.getConfig();
        TemplateSyncAttrs merge = new TemplateSyncAttrs(plan, app, fresh, appMapper, attrMapper);
        Map<String, AppAttrVo> attrs = merge.merge(config.getJSONArray("attrList"));
        JSONObject projected = new JSONObject();
        projected.put("isActive", app.getIsActive());
        JSONArray attrList = new JSONArray();
        attrs.values().forEach(a -> attrList.add(TemplateSyncAttrs.portable(a)));
        projected.put("attrList", attrList);
        TemplateSyncStatuses statuses = new TemplateSyncStatuses(appMapper, app, plan, attrs);
        projected.put("statusList", statuses.merge(config, edges, fresh));
        plan.data.getJSONObject("apps").put(app.getType(), projected);
        relation(plan, app, source, apps, fresh);
        notifications(plan, project, app, config, attrs, fresh);
        if ((activate || !merge.columns.isEmpty()) && RdmAppCapabilityRegistry.has(app.getType(), RdmAppCapability.OBJECT_SCHEMA)) {
            List<AppAttrVo> columns = new ArrayList<>(merge.columns);
            if (activate) {
                for (AppAttrVo old : app.getAttrList()) {
                    if (Integer.valueOf(0).equals(old.getIsPrivate())) {
                        columns.add(old);
                    }
                }
            }
            plan.ddl.add(() -> checkTable(app, columns, true));
            // 防止 DDL 后、项目事务开始前，有人切换或删除了应用。
            plan.updates.add(() -> checkTable(app, columns, false));
        }
    }

    /** 模板中的应用排在前面，未勾选新增的应用不占位置，项目独有应用保持相对顺序。 */
    private void sort(TemplateSyncPlan plan, List<AppVo> old, Map<String, AppVo> index, Set<String> order) {
        List<String> before = old.stream().map(AppVo::getType).collect(Collectors.toList());
        List<String> after = new ArrayList<>(order);
        // 首次预览需要允许选择新增应用的排序。确认时仅对最终存在的应用排序。
        if (!"preview".equals(plan.phase)) {
            after.removeIf(type -> !index.containsKey(type));
        }
        before.stream().filter(type -> !order.contains(type)).forEach(after::add);
        if (plan.item("sort:project", "project", "应用排序", "update", before, after, false, null)) {
            plan.updates.add(() -> {
                int sort = 1;
                for (String type : after) {
                    AppVo app = index.get(type);
                    if (app != null) {
                        app.setSort(sort++);
                        appMapper.updateAppSort(app);
                    }
                }
            });
        }
    }

    /** 关联策略只覆盖目标类型和关系相同的配置，不迁移已有工作项关联。 */
    private void relation(TemplateSyncPlan plan, AppVo app, ProjectTemplateAppTypeVo source, List<AppVo> apps, boolean fresh) {
        JSONArray strategies = TemplateRelStrategy.fromTemplate(source);
        if (strategies.isEmpty()) {
            return;
        }
        JSONObject desired = strategies.getJSONObject(0);
        String key = "relation:" + app.getType() + ":" + desired.getString("toAppType") + ":" + desired.getString("relType");
        JSONObject prior = null;
        if (!fresh) {
            prior = TemplateRelStrategy.fromProject(app, apps).getJSONObject(0);
        }
        if (plan.item(key, app.getType(), "关联测试用例", "update", prior, desired, fresh, null)) {
            plan.updates.add(() -> {
                app.getConfig().put(TemplateRelStrategy.KEY, strategies);
                appMapper.saveAppConfig(app);
            });
        }
    }

    /** 先反解原项目参数，再按选中项合并后的属性做校验；未选择的通知也不能产生悬空引用。 */
    private void notifications(TemplateSyncPlan plan, ProjectVo project, AppVo app, JSONObject source,
                               Map<String, AppAttrVo> attrs, boolean fresh) {
        String type = "project";
        JSONObject container = project.getConfig();
        List<AppAttrVo> current = Collections.emptyList();
        if (app != null) {
            type = app.getType();
            container = app.getConfig();
            current = app.getAttrList();
        }
        String key = "notify:" + type;
        JSONObject old = new JSONObject();
        try {
            notifyConfigService.copyToTemplate(type, container, old, current);
        } catch (RdmTemplateConfigException ex) {
            // 现有失效参数可通过覆盖修复，不阻止其他应用的正常同步。
            old.put(POLICY, container.getJSONObject(POLICY));
        }
        JSONObject desired = JSONObject.parseObject(source.toJSONString());
        String blocked = null;
        try {
            notifyConfigService.validateTemplate(type, desired);
        } catch (RdmTemplateConfigException ex) {
            blocked = ex.getMessage();
        }
        boolean take = plan.item(key, type, "通知设置", "update", policy(old), policy(desired), fresh, blocked);
        JSONObject policy = old.getJSONObject(POLICY);
        if (take) {
            policy = desired.getJSONObject(POLICY);
        }
        if (app != null) {
            for (Object value : list(policy, "paramMappingList")) {
                String name = ((JSONObject) value).getString("value");
                String attrKey = "attr:" + type + ":" + name;
                AppAttrVo attr = attrs.get(name);
                if (!take && !plan.selected.contains(attrKey)) {
                    continue;
                }
                String dependency = key;
                if (take) {
                    dependency = attrKey;
                }
                if (attr == null || attr.getIsActive() != 1 || attr.getIsPrivate() != 0
                        || (take && !compatible(source, attr))) {
                    plan.error(type + " 通知参数依赖属性 " + name + "，请检查属性类型和启用状态", dependency);
                }
            }
        }
        if (take) {
            plan.updates.add(() -> savePolicy(project, app, desired, new ArrayList<>(attrs.values())));
        }
    }

    /** 项目参数即使同名，类型不同时也不能绑定。 */
    private boolean compatible(JSONObject config, AppAttrVo attr) {
        for (Object value : list(config, "attrList")) {
            JSONObject row = (JSONObject) value;
            if (attr.getName().equals(row.getString("name"))) {
                return attr.getType().equals(row.getString("type"));
            }
        }
        return false;
    }

    /** 默认策略不固化当前策略 ID，排除前端展示字段和无业务含义的顺序。 */
    private JSONObject policy(JSONObject source) {
        JSONObject raw = source.getJSONObject(POLICY);
        JSONObject out = new JSONObject(true);
        if (raw == null) {
            return out;
        }
        if (raw.getIntValue("isCustom") == 1) {
            out.put("policyId", raw.getString("policyId"));
        }
        List<String> excluded = list(raw, "excludeTriggerList").toJavaList(String.class);
        if (!excluded.isEmpty()) {
            Collections.sort(excluded);
            out.put("excludeTriggerList", excluded);
        }
        Map<String, Object> params = new TreeMap<>();
        for (Object object : list(raw, "paramMappingList")) {
            JSONObject row = (JSONObject) object;
            params.put(row.getString("name"), row.get("value"));
        }
        if (!params.isEmpty()) {
            out.put("paramMappingList", params);
        }
        return out;
    }

    /** 仅重建当前通知目标的依赖，清空时恢复默认策略。 */
    private void savePolicy(ProjectVo project, AppVo app, JSONObject source, List<AppAttrVo> attrs) {
        JSONObject container = project.getConfig();
        String target = "project#" + project.getId();
        String type = "project";
        if (app != null) {
            container = app.getConfig();
            target = "app#" + app.getId();
            type = app.getType();
        }
        container.remove(POLICY);
        notifyConfigService.copyFromTemplate(type, source, container, attrs);
        JSONObject policy = container.getJSONObject(POLICY);
        DependencyManager.delete(NotifyPolicy2RdmTargetDependencyHandler.class, target);
        if (policy != null && policy.getIntValue("isCustom") == 1) {
            DependencyManager.insert(NotifyPolicy2RdmTargetDependencyHandler.class, policy.getLong("policyId"), target);
        }
        if (app == null) {
            project.setLcu(UserContext.get().getUserUuid(true));
            projectMapper.updateProjectConfig(project);
        } else {
            appMapper.saveAppConfig(app);
        }
    }

    /** DDL 和配置事务分离，写入前再次确认列存在且物理类型兼容。 */
    private void checkTable(AppVo app, List<AppAttrVo> columns, boolean create) {
        String schema = TenantContext.get().getDataDbName();
        if (projectSchemaMapper.checkTableIsExists(schema, "rdm_app_" + app.getId()) == 0) {
            if (!create) {
                throw new IllegalStateException(app.getType() + " 业务表不存在");
            }
            projectSchemaMapper.insertAppTable(app.getTableName());
        }
        for (AppAttrVo attr : columns) {
            String type = projectSchemaMapper.getSyncColumnType(schema, app.getId(), attr.getId());
            if (type == null && create) {
                projectSchemaMapper.insertAppTableAttr(app.getTableName(), attr);
                continue;
            }
            String expected = "text";
            if ("number".equals(attr.getType())) {
                expected = "decimal";
            } else if ("enum".equals(attr.getType())) {
                expected = "char";
            } else if (Arrays.asList("date", "time", "datetime").contains(attr.getType())) {
                expected = attr.getType();
            }
            if (!expected.equalsIgnoreCase(type)) {
                throw new IllegalStateException(app.getType() + " 业务列缺失或类型不兼容 " + attr.getName());
            }
        }
    }
}
