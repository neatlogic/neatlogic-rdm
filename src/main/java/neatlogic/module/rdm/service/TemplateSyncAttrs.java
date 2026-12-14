package neatlogic.module.rdm.service;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import neatlogic.framework.rdm.app.RdmAppCapability;
import neatlogic.framework.rdm.app.RdmAppCapabilityRegistry;
import neatlogic.framework.rdm.dto.AppAttrVo;
import neatlogic.framework.rdm.dto.AppVo;
import neatlogic.framework.rdm.enums.AppStatAttrType;
import neatlogic.framework.rdm.enums.AttrType;
import neatlogic.framework.rdm.enums.core.AppTypeManager;
import neatlogic.framework.rdm.event.RdmEventRuntimeCapabilityFactory;
import neatlogic.module.rdm.dao.mapper.AppMapper;
import neatlogic.module.rdm.dao.mapper.AttrMapper;
import org.apache.commons.lang3.StringUtils;

import java.util.*;

import static neatlogic.module.rdm.service.TemplateSyncPlan.list;

/** 属性变更按唯一标识独立选择，停用操作不访问删除列接口。 */
final class TemplateSyncAttrs {
    private final TemplateSyncPlan plan;
    private final AppVo app;
    private final AppMapper appMapper;
    private final AttrMapper mapper;
    private final String prefix;
    private final boolean newApp;
    private final Map<String, AppAttrVo> merged = new LinkedHashMap<>();
    private final Set<String> duplicate = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    private final Map<String, String> existing = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private final Map<String, AttrType> builtins = new LinkedHashMap<>();
    final List<AppAttrVo> columns = new ArrayList<>();

    /** 同名或仅大小写不同的历史项禁止按顺序任选一条。 */
    TemplateSyncAttrs(TemplateSyncPlan plan, AppVo app, boolean newApp, AppMapper appMapper, AttrMapper mapper) {
        this.plan = plan;
        this.app = app;
        this.newApp = newApp;
        this.appMapper = appMapper;
        this.mapper = mapper;
        prefix = "attr:" + app.getType() + ":";
        for (AppAttrVo row : app.getAttrList()) {
            if (existing.put(row.getName(), row.getName()) != null) {
                duplicate.add(row.getName());
            }
            merged.put(row.getName(), row);
        }
        AttrType[] types = AppTypeManager.getAttrList(app.getType());
        if (types != null) {
            for (AttrType type : types) {
                builtins.put(type.getName(), type);
            }
        }
    }

    /** 先合并勾选项，再检查最终属性集合，供状态、通知和事件共同使用。 */
    Map<String, AppAttrVo> merge(JSONArray source) {
        Set<String> seen = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        int sort = 0;
        for (Object item : source) {
            JSONObject row = (JSONObject) item;
            String name = row.getString("name");
            seen.add(name);
            AppAttrVo desired = fromTemplate(row, ++sort);
            AppAttrVo old = merged.get(name);
            String error = invalid(desired, old);
            String action = "add";
            JSONObject before = null;
            if (old != null) {
                before = portable(old);
                action = "update";
                if (!Objects.equals(old.getIsActive(), desired.getIsActive())) {
                    if (desired.getIsActive() == 0) {
                        action = "disable";
                    } else {
                        action = "enable";
                    }
                }
            }
            if (plan.item(prefix + name, app.getType(), desired.getLabel(), action, before, portable(desired), newApp, error)) {
                update(old, desired);
            }
        }
        // 首次仅勾选启用应用时，也需要建立系统属性。取消单项时使用应用自身的系统默认配置。
        if (newApp && plan.selected.contains("app:" + app.getType())) {
            for (AttrType type : builtins.values()) {
                if (!merged.containsKey(type.getName())) {
                    AppAttrVo row = new AppAttrVo();
                    row.setAppId(app.getId());
                    row.setName(type.getName());
                    row.setLabel(type.getLabel());
                    row.setType(type.getType());
                    row.setIsPrivate(1);
                    row.setIsActive(1);
                    row.setIsRequired(0);
                    row.setSort(++sort);
                    merged.put(row.getName(), row);
                    plan.updates.add(() -> mapper.insertAppAttr(row));
                }
            }
        }
        for (AppAttrVo old : app.getAttrList()) {
            if (!seen.contains(old.getName()) && Integer.valueOf(0).equals(old.getIsPrivate())) {
                JSONObject after = portable(old);
                after.put("isActive", 0);
                String reason = null;
                if (duplicate.contains(old.getName())) {
                    reason = "属性标识重复";
                } else if (old.getIsActive() == 0) {
                    reason = "项目属性已停用";
                }
                if (plan.item(prefix + old.getName(), app.getType(), old.getLabel(), "disable", portable(old), after, false, reason)) {
                    AppAttrVo inactive = after.toJavaObject(AppAttrVo.class);
                    inactive.setId(old.getId());
                    inactive.setAppId(app.getId());
                    merged.put(old.getName(), inactive);
                    protectEvents(old);
                    plan.updates.add(() -> mapper.updateAppAttrIsActive(inactive));
                }
            }
        }
        Set<String> statKeys = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (AppAttrVo attr : merged.values()) {
            if (StringUtils.isNotBlank(attr.getStatKey()) && !statKeys.add(attr.getStatKey())
                    && plan.selected.stream().anyMatch(k -> k.startsWith(prefix))) {
                plan.error(app.getType() + " 属性统计标识重复 " + attr.getStatKey(), null);
            }
        }
        // 依赖方不可从重复标识中任意挑选一个属性。
        merged.keySet().removeIf(duplicate::contains);
        return merged;
    }

    /** 只读取属性业务配置，绝不让模板内的 ID、UUID 或表名参与项目分配。 */
    private AppAttrVo fromTemplate(JSONObject row, int sort) {
        AppAttrVo result = new AppAttrVo();
        result.setName(row.getString("name"));
        result.setType(row.getString("type"));
        result.setAppId(app.getId());
        result.setSort(sort);
        result.setLabel(row.getString("label"));
        result.setDescription(row.getString("description"));
        result.setConfig(row.getJSONObject("config"));
        result.setStatKey(StringUtils.trimToNull(row.getString("statKey")));
        result.setIsRequired(row.getIntValue("isRequired"));
        result.setIsPrivate(row.getIntValue("isPrivate"));
        result.setIsActive(row.getIntValue("isActive"));
        return result;
    }

    /** 可比较属性字段白名单，避免展示属性与项目主键造成伪差异。 */
    static JSONObject portable(AppAttrVo attr) {
        JSONObject result = new JSONObject(true);
        result.put("name", attr.getName());
        result.put("label", attr.getLabel());
        result.put("type", attr.getType());
        result.put("isActive", attr.getIsActive());
        result.put("isPrivate", attr.getIsPrivate());
        result.put("isRequired", attr.getIsRequired());
        result.put("sort", attr.getSort());
        if (StringUtils.isNotBlank(attr.getDescription())) {
            result.put("description", attr.getDescription());
        }
        if (StringUtils.isNotBlank(attr.getStatKey())) {
            result.put("statKey", attr.getStatKey());
        }
        if (attr.getConfig() != null && !attr.getConfig().isEmpty()) {
            result.put("config", attr.getConfig());
        }
        return result;
    }

    /** 禁止通过同步修改属性类型或把内置属性转换为业务表字段。 */
    private String invalid(AppAttrVo row, AppAttrVo old) {
        String name = row.getName();
        if (duplicate.contains(name) || (existing.containsKey(name) && !name.equals(existing.get(name)))) {
            return "属性标识重复或大小写不一致，请先处理";
        }
        if (old != null && (!Objects.equals(row.getType(), old.getType()) || !Objects.equals(old.getIsPrivate(), row.getIsPrivate()))) {
            return "同名属性的类型或系统属性标记不同，请先处理";
        }
        if (AttrType.get(row.getType()) == null || StringUtils.isBlank(row.getLabel()) || row.getLabel().length() > 50
                || StringUtils.length(row.getDescription()) > 500 || !Arrays.asList(0, 1).contains(row.getIsPrivate())
                || !Arrays.asList(0, 1).contains(row.getIsActive()) || !Arrays.asList(0, 1).contains(row.getIsRequired())) {
            return "属性类型、名称或配置无效";
        }
        if (row.getIsPrivate() == 1) {
            if (!builtins.containsKey(name) || !builtins.get(name).getType().equals(row.getType())) {
                return "当前应用不支持该系统属性";
            }
        } else if (builtins.containsKey(name) || !RdmAppCapabilityRegistry.has(app.getType(), RdmAppCapability.OBJECT_SCHEMA)) {
            return "应用不支持此扩展属性";
        }
        if ("select".equals(row.getType())) {
            JSONArray options = list(row.getConfig(), "members");
            if (options.isEmpty() || new HashSet<>(options).size() != options.size()
                    || options.stream().anyMatch(o -> !(o instanceof String) || StringUtils.isBlank((String) o))) {
                return "下拉选项为空或重复";
            }
        }
        if (row.getStatKey() != null) {
            AppStatAttrType stat = AppStatAttrType.get(row.getStatKey());
            if (stat == null || !stat.getAppType().equalsIgnoreCase(app.getType()) || !stat.isSupportAttrType(row.getType())) {
                return "统计标识与应用或属性类型不兼容";
            }
        }
        return null;
    }

    /** 沿用已有 ID。新建扩展属性需登记业务列，禁止使用模板中的原项目 ID。 */
    private void update(AppAttrVo old, AppAttrVo row) {
        merged.put(row.getName(), row);
        if (old == null) {
            if (row.getIsPrivate() == 0) {
                row.setId(plan.reserve(prefix + row.getName()));
                columns.add(row);
            } else {
                row.getId();
            }
            plan.updates.add(() -> mapper.insertAppAttr(row));
            return;
        }
        row.setId(old.getId());
        if (old.getIsActive() == 1 && row.getIsActive() == 0) {
            protectEvents(old);
        }
        if ("select".equals(row.getType())) {
            List<String> removed = list(old.getConfig(), "members").toJavaList(String.class);
            removed.removeAll(list(row.getConfig(), "members"));
            boolean single = old.getConfig() != null && old.getConfig().getIntValue("isMultiple") == 1
                    && row.getConfig().getIntValue("isMultiple") != 1;
            if (!removed.isEmpty() || single) {
                protectEvents(old);
                if (!plan.executing()) {
                    int affected = appMapper.countSyncOptionIssues(old, removed, single);
                    plan.warn(app.getType() + " / " + row.getLabel() + " 下拉选项缩减或改为单选，移除 " + removed
                            + "，影响 " + affected + " 个工作项，历史值保留");
                }
            }
        }
        if (row.getIsPrivate() == 1) {
            plan.updates.add(() -> mapper.updateSyncBuiltin(row));
        } else {
            plan.updates.add(() -> mapper.updateAppAttr(row));
        }
    }

    /** 商业服务不可用时不能验证隐藏的条件引用，保守阻止相应的缩减操作。 */
    private void protectEvents(AppAttrVo attr) {
        if (RdmEventRuntimeCapabilityFactory.templateService() == null && appMapper.hasSyncEvents(app.getId())) {
            plan.error(app.getType() + " / " + attr.getLabel() + " 无法验证现有事件依赖，请恢复商业授权后重试", null);
        }
    }
}
