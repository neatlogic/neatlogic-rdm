package neatlogic.module.rdm.service;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import neatlogic.framework.rdm.dto.AppAttrVo;
import neatlogic.framework.rdm.dto.AppStatusRelVo;
import neatlogic.framework.rdm.dto.AppStatusVo;
import neatlogic.framework.rdm.dto.AppVo;
import neatlogic.module.rdm.dao.mapper.AppMapper;
import org.apache.commons.lang3.StringUtils;

import java.util.*;
import java.util.stream.Collectors;

import static neatlogic.module.rdm.service.TemplateSyncPlan.list;

/** 单个应用的状态整组覆盖。跨对象按名称比对，写入时才转换两端和必填属性 ID。 */
final class TemplateSyncStatuses {
    private static final Set<String> LOCAL = new HashSet<>(Arrays.asList("worker", "catalog", "iteration", "user", "file"));
    private final AppMapper mapper;
    private final AppVo app;
    private final TemplateSyncPlan plan;
    private final String key;
    private final Map<String, AppStatusVo> existing = new LinkedHashMap<>();
    private final Map<String, AppStatusRelVo> oldEdges = new HashMap<>();
    private final Map<Long, AppAttrVo> oldAttrs = new HashMap<>();
    private final Map<String, AppAttrVo> attrs;
    private final Map<String, String> types = new HashMap<>();
    private final List<Long> extra = new ArrayList<>();
    private String blocked;

    /** 每个实例仅处理一个应用，保留数据库顺序和旧关系原件。 */
    TemplateSyncStatuses(AppMapper mapper, AppVo app, TemplateSyncPlan plan, Map<String, AppAttrVo> attrs) {
        this.mapper = mapper;
        this.app = app;
        this.plan = plan;
        this.attrs = attrs;
        key = "status:" + app.getType();
        Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (AppStatusVo status : app.getStatusList()) {
            if (!names.add(status.getName())) {
                blocked = "项目状态标识重复 " + status.getName();
            }
            existing.put(status.getName(), status);
        }
        for (AppAttrVo attr : app.getAttrList()) {
            oldAttrs.put(attr.getId(), attr);
        }
    }

    /** 差异中不包含人员授权、项目专属默认值及本地 ID。 */
    JSONArray merge(JSONObject config, List<AppStatusRelVo> edges, boolean newApp) {
        for (Object value : list(config, "attrList")) {
            JSONObject attr = (JSONObject) value;
            types.put(attr.getString("name"), attr.getString("type"));
        }
        JSONObject current = new JSONObject();
        JSONArray previous = new JSONArray();
        int position = 1;
        for (AppStatusVo status : existing.values()) {
            previous.add(state(status, position++));
        }
        current.put("statusList", previous);
        Map<String, JSONObject> old = new TreeMap<>();
        for (AppStatusRelVo edge : edges) {
            String from = edge.getFromStatusName();
            if (Long.valueOf(0L).equals(edge.getFromStatusId())) {
                from = "0";
            }
            String to = edge.getToStatusName();
            String pair = from + " → " + to;
            if (oldEdges.put(pair, edge) != null || (!"0".equals(from) && !existing.containsKey(from))
                    || !existing.containsKey(to)) {
                blocked = "项目流转两端无效或重复 " + pair;
            }
            old.put(pair, portable(from, to, edge.getConfig(), false));
        }
        current.put("statusRelList", new ArrayList<>(old.values()));

        JSONArray states = new JSONArray();
        Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        Map<String, String> uuids = new HashMap<>();
        uuids.put("0", "0");
        for (Object object : list(config, "statusList")) {
            JSONObject row = (JSONObject) object;
            names.add(row.getString("name"));
            uuids.put(row.getString("uuid"), row.getString("name"));
            states.add(state(row.toJavaObject(AppStatusVo.class), states.size() + 1));
        }
        for (AppStatusVo status : existing.values()) {
            if (!names.contains(status.getName())) {
                JSONObject keep = state(status, states.size() + 1);
                keep.put("isStart", 0);
                states.add(keep);
                extra.add(status.getId());
            } else if (!uuids.containsValue(status.getName())) {
                blocked = "状态标识仅大小写不同，请先处理 " + status.getName();
            }
        }
        Map<String, JSONObject> desired = new TreeMap<>();
        for (Object object : list(config, "statusRelList")) {
            JSONObject row = (JSONObject) object;
            String from = uuids.get(row.getString("fromStatusUuid"));
            String to = uuids.get(row.getString("toStatusUuid"));
            desired.put(from + " → " + to, portable(from, to, row.getJSONObject("config"), true));
        }
        JSONObject next = new JSONObject();
        next.put("statusList", states);
        next.put("statusRelList", new ArrayList<>(desired.values()));
        boolean take = plan.item(key, app.getType(), "状态及流转", "update", current, next, newApp, blocked);
        if (take) {
            if (!extra.isEmpty() && !plan.executing()) {
                int count = mapper.countSyncStatusIssues(app.getId(), extra);
                if (count > 0) {
                    plan.warn(app.getType() + " 有 " + count + " 个工作项使用项目独有状态，保留原状态，移除这些状态的流转");
                }
            }
            if (desired.keySet().stream().anyMatch(pair -> !oldEdges.containsKey(pair))) {
                plan.warn(app.getType() + " 新增流转没有额外的人员授权限制，不自动指定处理人");
            }
            check(desired, true);
            plan.updates.add(() -> save(states, desired));
            return states;
        }
        // 未选择状态时，仅检查这次属性变更影响到的旧规则，不强迫修复无关的历史配置。
        check(old, false);
        return previous;
    }

    /** 使用相对顺序比较，避免排序号存在间隔导致无效更新。 */
    private JSONObject state(AppStatusVo value, int sort) {
        JSONObject out = new JSONObject(true);
        out.put("name", value.getName());
        out.put("label", value.getLabel());
        out.put("scope", value.getScope());
        out.put("isStart", value.getIsStart());
        out.put("isEnd", value.getIsEnd());
        out.put("sort", sort);
        out.put("color", StringUtils.defaultString(value.getColor()));
        out.put("description", StringUtils.defaultString(value.getDescription()));
        return out;
    }

    /** 已有流转按实际引用的属性 ID 反查当前标识，不能使用可能过期的展示名称。 */
    private JSONObject portable(String from, String to, JSONObject config, boolean template) {
        JSONObject edge = new JSONObject(true);
        edge.put("fromStatusName", from);
        edge.put("toStatusName", to);
        JSONArray required = new JSONArray();
        for (Object obj : list(config, "requiredAttrList")) {
            JSONObject raw = (JSONObject) obj;
            String name = raw.getString("attrName");
            if (!template && raw.get("attrId") != null) {
                AppAttrVo attr = oldAttrs.get(raw.getLong("attrId"));
                if (attr == null) {
                    name = "[失效属性]";
                } else {
                    name = attr.getName();
                }
            }
            JSONObject item = new JSONObject();
            item.put("attrName", name);
            String type = types.get(name);
            if (!template && attrs.containsKey(name)) {
                type = attrs.get(name).getType();
            }
            if (!LOCAL.contains(type) && raw.get("defaultValue") != null) {
                item.put("defaultValue", raw.get("defaultValue"));
            }
            required.add(item);
        }
        edge.put("requiredAttrList", required);
        return edge;
    }

    /** 选项变更也会影响未勾选的流转，双向提示需要补选的配置。 */
    private void check(Map<String, JSONObject> edges, boolean template) {
        for (Map.Entry<String, JSONObject> entry : edges.entrySet()) {
            for (Object obj : entry.getValue().getJSONArray("requiredAttrList")) {
                JSONObject required = (JSONObject) obj;
                String name = required.getString("attrName");
                String attrKey = "attr:" + app.getType() + ":" + name;
                if (!template && !plan.selected.contains(attrKey)) {
                    continue;
                }
                AppAttrVo attr = attrs.get(name);
                String dependency = key;
                if (template) {
                    dependency = attrKey;
                }
                String location = app.getType() + " 流转 " + entry.getKey() + " 依赖属性 " + name;
                if (attr == null || !Integer.valueOf(1).equals(attr.getIsActive())
                        || (template && !Objects.equals(attr.getType(), types.get(name)))) {
                    plan.error(location + "，属性不存在、未启用或类型不一致", dependency);
                } else if ("select".equals(attr.getType()) && required.get("defaultValue") != null) {
                    List<?> defaults = values(required.get("defaultValue"));
                    if (!list(attr.getConfig(), "members").containsAll(defaults) ||
                            (defaults.size() > 1 && attr.getConfig().getIntValue("isMultiple") != 1)) {
                        plan.error(location + "，下拉默认值无效 " + defaults, dependency);
                    }
                }
            }
        }
    }

    /** 写入状态时保留既有 ID，移除模板外的边，不删除状态或改动工作项。 */
    private void save(JSONArray states, Map<String, JSONObject> edges) {
        Map<String, Long> ids = new HashMap<>();
        ids.put("0", 0L);
        mapper.resetAppStatusIsStart(app.getId());
        for (Object obj : states) {
            AppStatusVo status = ((JSONObject) obj).toJavaObject(AppStatusVo.class);
            status.setAppId(app.getId());
            AppStatusVo original = existing.get(status.getName());
            if (original == null) {
                mapper.insertAppStatus(status);
            } else {
                status.setId(original.getId());
                if (!extra.contains(original.getId())) {
                    mapper.updateAppStatus(status);
                }
                mapper.updateAppStatusType(status);
                mapper.updateAppStatusSort(status);
            }
            ids.put(status.getName(), status.getId());
        }
        oldEdges.forEach((pair, old) -> {
            if (!edges.containsKey(pair)) {
                mapper.deleteAppStatusRel(old);
            }
        });
        edges.forEach((pair, edge) -> {
            AppStatusRelVo original = oldEdges.get(pair);
            AppStatusRelVo row = new AppStatusRelVo();
            row.setAppId(app.getId());
            row.setFromStatusId(ids.get(edge.getString("fromStatusName")));
            row.setToStatusId(ids.get(edge.getString("toStatusName")));
            row.setConfig(bind(edge, original));
            if (original == null) {
                mapper.insertAppStatusRel(row);
            } else {
                row.setId(original.getId());
                mapper.updateAppStatusRelConfig(row);
            }
        });
    }

    /** 仅同一条保留的流转可继承项目授权和处理人，项目专属默认值还需命中同一属性。 */
    private JSONObject bind(JSONObject edge, AppStatusRelVo original) {
        JSONObject config = new JSONObject();
        Map<Long, Object> local = new HashMap<>();
        if (original != null && original.getConfig() != null) {
            for (String field : Arrays.asList("authList", "userList")) {
                if (original.getConfig().containsKey(field)) {
                    config.put(field, original.getConfig().get(field));
                }
            }
            for (Object value : list(original.getConfig(), "requiredAttrList")) {
                JSONObject old = (JSONObject) value;
                local.put(old.getLong("attrId"), old.get("defaultValue"));
            }
        }
        JSONArray required = new JSONArray();
        for (Object value : edge.getJSONArray("requiredAttrList")) {
            JSONObject row = new JSONObject(new HashMap<>((JSONObject) value));
            AppAttrVo attr = attrs.get(row.getString("attrName"));
            row.put("attrId", attr.getId());
            row.put("attrLabel", attr.getLabel());
            Object existingDefault = local.get(attr.getId());
            if (existingDefault != null && LOCAL.contains(attr.getType())) {
                List<?> valid = values(existingDefault).stream().filter(v -> validResource(attr.getType(), v)).collect(Collectors.toList());
                if (!valid.isEmpty()) {
                    if (existingDefault instanceof List) {
                        row.put("defaultValue", valid);
                    } else {
                        row.put("defaultValue", existingDefault);
                    }
                }
            }
            required.add(row);
        }
        config.put("requiredAttrList", required);
        return config;
    }

    /** 历史流转支持标量及数组形式。 */
    private List<?> values(Object value) {
        if (value instanceof List) {
            return (List<?>) value;
        }
        return Collections.singletonList(value);
    }

    /** 按项目、应用归属校验本地资源，用户选择器支持带前缀的值。 */
    private boolean validResource(String type, Object value) {
        if (value instanceof JSONObject) {
            value = ((JSONObject) value).get("id");
        }
        if (value == null) {
            return false;
        }
        String id = StringUtils.removeStart(value.toString(), "user#");
        if ("worker".equals(type) && "common#loginuser".equals(id)) {
            return true;
        }
        if (!"user".equals(type) && !"worker".equals(type) && !StringUtils.isNumeric(id)) {
            return false;
        }
        return mapper.hasSyncResource(app, type, id);
    }
}
