package neatlogic.module.rdm.service;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import neatlogic.framework.rdm.dto.ProjectTemplateAppTypeVo;
import neatlogic.framework.util.Md5Util;
import neatlogic.framework.util.RegexUtils;
import neatlogic.module.rdm.exception.RdmTemplateConfigException;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;

import java.util.*;

/** 单个模板应用的编辑配置。UUID 只负责模板内部引用，属性跨项目按唯一标识定位。 */
final class TemplateAppConfig {
    private final String appType;
    private final JSONArray attrs;
    private final JSONArray statuses;
    private final JSONArray relations;
    private final Map<String, JSONObject> statusByUuid = new HashMap<>();
    private final Map<String, JSONObject> attrByName = new HashMap<>();

    /** 补齐历史字段，读取时保留冲突项供用户修正，保存或建项目时再执行完整校验。 */
    static TemplateAppConfig normalize(ProjectTemplateAppTypeVo app) {
        return new TemplateAppConfig(app);
    }

    /** 在解析旧引用后移除项目主键，防止这些主键被当成模板或新项目的引用。 */
    private TemplateAppConfig(ProjectTemplateAppTypeVo app) {
        appType = app.getAppType();
        JSONObject config = app.getConfig();
        if (config == null) {
            if (StringUtils.isNotBlank(app.getConfigStr())) {
                throw error("config", "invalid");
            }
            config = new JSONObject();
            app.setConfig(config);
        }
        attrs = list(config, "attrList");
        statuses = list(config, "statusList");
        relations = list(config, "statusRelList");
        Map<String, JSONObject> attrById = new HashMap<>();
        for (int i = 0; i < attrs.size(); i++) {
            JSONObject attr = item(attrs, i);
            attrByName.put(attr.getString("name"), attr);
            if (attr.get("id") != null) {
                attrById.put(attr.getString("id"), attr);
                attr.remove("id");
            }
        }
        Map<String, String> uuidById = new HashMap<>();
        for (int i = 0; i < statuses.size(); i++) {
            JSONObject status = item(statuses, i);
            status.put("sort", i + 1);
            status.putIfAbsent("isStart", 0);
            status.putIfAbsent("isEnd", 0);
            status.put("scope", StringUtils.defaultIfBlank(status.getString("scope"), "all"));
            statusByUuid.put(status.getString("uuid"), status);
            if (status.get("id") != null) {
                uuidById.put(status.getString("id"), status.getString("uuid"));
                status.remove("id");
            }
        }
        for (int i = 0; i < relations.size(); i++) {
            JSONObject rel = object(relations, i, "statusRelList");
            normalizeEndpoint(rel, "fromStatus", uuidById);
            normalizeEndpoint(rel, "toStatus", uuidById);
            rel.remove("id");
            rel.remove("appId");
            rel.remove("fromStatusId");
            rel.remove("toStatusId");
            if (rel.get("config") != null && !(rel.get("config") instanceof JSONObject)) {
                throw error("statusRelList.config", "invalid");
            }
            normalizeRequiredAttrs(rel.getJSONObject("config"), attrById);
        }
    }

    /** 空配置也返回可直接编辑的数组。 */
    private JSONArray list(JSONObject config, String key) {
        if (config.get(key) == null) {
            config.put(key, new JSONArray());
        }
        if (!(config.get(key) instanceof JSONArray)) {
            throw error(key, "invalid");
        }
        return config.getJSONArray(key);
    }

    /** 外层 API 只声明了应用数组，内部元素仍需检查结构。 */
    private JSONObject object(JSONArray list, int index, String field) {
        if (!(list.get(index) instanceof JSONObject)) {
            throw error(field + "[" + index + "]", "invalid");
        }
        return list.getJSONObject(index);
    }

    /** 沿用历史项目 ID 派生 UUID 的约定，无 ID 的旧配置按标识生成稳定的编辑键。 */
    private JSONObject item(JSONArray items, int index) {
        JSONObject item = object(items, index, "config");
        item.remove("appId");
        item.remove("_expand");
        item.remove("_selected");
        item.remove("isSelected");
        if (StringUtils.isBlank(item.getString("uuid"))) {
            String source = StringUtils.defaultIfBlank(item.getString("id"), item.getString("name"));
            if (StringUtils.isBlank(source)) {
                throw error(String.valueOf(index + 1), "invalid");
            }
            item.put("uuid", Md5Util.encryptMD5(source));
        }
        return item;
    }

    /** 兼容项目另存模板时的旧 ID 和两种零值，流转展示始终使用当前状态的名称和颜色。 */
    private void normalizeEndpoint(JSONObject rel, String prefix, Map<String, String> uuidById) {
        String id = rel.getString(prefix + "Id");
        String uuid = rel.getString(prefix + "Uuid");
        if ("fromStatus".equals(prefix) && ("0".equals(id) || "0".equals(uuid))) {
            rel.put("fromStatusUuid", 0);
            return;
        }
        if (StringUtils.isBlank(uuid)) {
            uuid = uuidById.get(id);
            rel.put(prefix + "Uuid", uuid);
        }
        JSONObject status = statusByUuid.get(uuid);
        if (status != null) {
            rel.put(prefix + "Name", status.getString("name"));
            rel.put(prefix + "Label", status.getString("label"));
            rel.put(prefix + "Color", status.getString("color"));
        }
    }

    /** 去除项目专属配置，按旧属性 ID 精确还原标识，无法解析的引用留给校验报告。 */
    private void normalizeRequiredAttrs(JSONObject config, Map<String, JSONObject> attrById) {
        if (config == null) {
            return;
        }
        config.remove("authList");
        config.remove("userList");
        JSONArray required = list(config, "requiredAttrList");
        for (int i = 0; i < required.size(); i++) {
            JSONObject row = object(required, i, "requiredAttrList");
            JSONObject attr = attrById.get(row.getString("attrId"));
            if (attr == null) {
                attr = attrByName.get(row.getString("attrName"));
            }
            if (attr != null) {
                row.put("attrName", attr.getString("name"));
                row.put("attrLabel", attr.getString("label"));
                row.remove("attrId");
                if (Strings.CI.equalsAny(attr.getString("type"), "user", "worker", "catalog", "iteration", "file")) {
                    row.remove("defaultValue");
                }
            }
        }
    }

    /** 校验应用内的标识、起止约束、流转方向和属性引用。 */
    void validate(TemplateAppConfig previous) {
        JSONArray oldAttrs = null;
        JSONArray oldStatuses = null;
        if (previous != null) {
            oldAttrs = previous.attrs;
            oldStatuses = previous.statuses;
        }
        validateKeys(attrs, oldAttrs);
        validateKeys(statuses, oldStatuses);
        int starts = 0;
        for (int i = 0; i < statuses.size(); i++) {
            JSONObject status = statuses.getJSONObject(i);
            if (!Strings.CS.equalsAny(status.getString("scope"), "original", "copy", "all")
                    || !Strings.CS.equalsAny(status.getString("isStart"), "0", "1")
                    || !Strings.CS.equalsAny(status.getString("isEnd"), "0", "1")
                    || StringUtils.isBlank(status.getString("label")) || status.getString("label").length() > 50
                    || StringUtils.length(status.getString("description")) > 500) {
                throw error(status.getString("name"), "invalid");
            }
            starts += status.getIntValue("isStart");
        }
        if (starts > 1) {
            throw new RdmTemplateConfigException(appType, "start");
        }
        Set<List<String>> pairs = new HashSet<>();
        for (int i = 0; i < relations.size(); i++) {
            JSONObject rel = relations.getJSONObject(i);
            String fromKey = rel.getString("fromStatusUuid");
            String toKey = rel.getString("toStatusUuid");
            JSONObject from = statusByUuid.get(fromKey);
            JSONObject to = statusByUuid.get(toKey);
            if (to == null || (from == null && !"0".equals(fromKey))) {
                throw error(fromKey + " → " + toKey, "reference");
            }
            String pair = StringUtils.defaultString(rel.getString("fromStatusName"), "0") + " → " + to.getString("name");
            if (from == to || !pairs.add(Arrays.asList(fromKey, toKey))) {
                throw error(pair, "duplicate");
            }
            if (from != null && !StatusScopeUtils.isCompatible(from.getString("scope"), to.getString("scope"))) {
                throw error(pair, "scope");
            }
            if (rel.getJSONObject("config") != null) {
                validateRequiredAttrs(pair, rel.getJSONObject("config").getJSONArray("requiredAttrList"));
            }
        }
    }

    /** 模板整体覆盖保存，必须先按原始 UUID 检查同一项的标识是否被修改。 */
    private void validateKeys(JSONArray items, JSONArray previous) {
        Map<String, String> oldNames = new HashMap<>();
        if (previous != null) {
            for (int i = 0; i < previous.size(); i++) {
                JSONObject old = previous.getJSONObject(i);
                oldNames.put(old.getString("uuid"), old.getString("name"));
            }
        }
        Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        Set<String> uuids = new HashSet<>();
        for (int i = 0; i < items.size(); i++) {
            JSONObject item = items.getJSONObject(i);
            String name = item.getString("name");
            String uuid = item.getString("uuid");
            if (!RegexUtils.isMatch(name, RegexUtils.ENCHAR) || name.length() > 50 || "0".equals(uuid)) {
                throw error(name, "invalid");
            }
            if (oldNames.containsKey(uuid) && !name.equals(oldNames.get(uuid))) {
                throw error(oldNames.get(uuid), "locked");
            }
            if (!names.add(name) || !uuids.add(uuid)) {
                throw error(name, "duplicate");
            }
        }
    }

    /** 防止禁用、删除和重复选择属性后仍生成无法执行的必填规则。 */
    private void validateRequiredAttrs(String pair, JSONArray required) {
        Set<String> names = new HashSet<>();
        for (int i = 0; i < required.size(); i++) {
            String name = required.getJSONObject(i).getString("attrName");
            JSONObject attr = attrByName.get(name);
            if (attr == null || !"1".equals(attr.getString("isActive"))) {
                throw error(pair + " / " + name, "reference");
            }
            if (!names.add(name)) {
                throw error(pair + " / " + name, "duplicate");
            }
        }
    }

    /** 给嵌套错误附上所属应用，方便在多应用模板中定位。 */
    private RdmTemplateConfigException error(String field, String reason) {
        return new RdmTemplateConfigException(appType + " / " + field, reason);
    }
}
