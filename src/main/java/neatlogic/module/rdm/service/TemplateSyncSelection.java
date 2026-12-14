package neatlogic.module.rdm.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.alibaba.fastjson.serializer.SerializerFeature;
import neatlogic.framework.exception.core.ApiRuntimeException;
import neatlogic.framework.rdm.dto.ProjectTemplateVo;
import org.apache.commons.codec.digest.DigestUtils;
import org.apache.commons.lang3.StringUtils;

import java.util.*;

/** 仅接受业务键及历史插件绑定。快照、预分配 ID、差异和依赖均由服务端重建。 */
final class TemplateSyncSelection {
    private TemplateSyncSelection() {
    }

    /** 为每个项目和每次重检隔离临时结果。 */
    static JSONObject init(JSONObject input, JSONObject ids) {
        JSONObject plan = new JSONObject();
        plan.put("projectId", input.getLong("projectId"));
        plan.put("ids", ids);
        plan.put("apps", new JSONObject());
        for (String key : Arrays.asList("selected", "items", "errors", "warnings", "required")) {
            plan.put(key, new JSONArray());
        }
        JSONObject bindings = new JSONObject();
        plan.put("bindings", bindings);
        Set<String> keys = new HashSet<>();
        if (input.get("selected") != null) {
            for (Object raw : input.getJSONArray("selected")) {
                if (!(raw instanceof String) || StringUtils.isBlank((String) raw) || !keys.add((String) raw)) {
                    throw new ApiRuntimeException("rdmsync.invalid", "selected");
                }
                String key = (String) raw;
                plan.getJSONArray("selected").add(key);
                if (key.startsWith("event:") && input.get("bindings") != null) {
                    String binding = input.getJSONObject("bindings").getString(key);
                    if (StringUtils.isNotBlank(binding)) {
                        bindings.put(key, binding);
                    }
                }
            }
        }
        return plan;
    }

    /** 不允许客户端绕过预览伪造操作，或把覆盖静默变更为停用。 */
    static void validate(JSONObject plan, JSONObject previous) {
        JSONObject actions = new JSONObject();
        plan.put("actions", actions);
        JSONArray errors = plan.getJSONArray("errors");
        Set<String> missing = new LinkedHashSet<>(plan.getJSONArray("selected").toJavaList(String.class));
        for (Object raw : plan.getJSONArray("items")) {
            JSONObject item = (JSONObject) raw;
            String key = item.getString("key");
            if (!missing.remove(key)) {
                continue;
            }
            String action = item.getString("action");
            actions.put(key, action);
            if (StringUtils.isNotBlank(item.getString("blocked")) || "conflict".equals(action)) {
                errors.add(key + " " + item.getString("blocked"));
            }
            if (previous != null && "disable".equals(action) != "disable".equals(previous.getString(key))) {
                errors.add(key + " " + neatlogic.framework.util.$.t("rdmsync.changed"));
            }
        }
        if (!missing.isEmpty()) {
            errors.add(neatlogic.framework.util.$.t("rdmsync.invalid", String.join(", ", missing)));
        }
    }

    /** 重试仅恢复仍然适用的操作。新增/覆盖不能自动变成停用，失效候选必须重新确认。 */
    static JSONObject retry(JSONObject old, JSONObject preview, boolean events) {
        JSONObject result = init(old, new JSONObject());
        JSONArray selected = result.getJSONArray("selected");
        JSONObject bindings = result.getJSONObject("bindings");
        JSONObject actions = old.getJSONObject("actions");
        Map<String,JSONObject> offered = new HashMap<>();
        for (Object raw : preview.getJSONArray("items")) {
            JSONObject item = (JSONObject) raw;
            offered.put(item.getString("key"), item);
        }
        selected.removeIf(raw -> {
            String key = (String) raw;
            JSONObject item = offered.get(key);
            if (item == null || (!events && key.startsWith("event:")) || item.getString("blocked") != null
                    || "disable".equals(actions.getString(key)) != "disable".equals(item.getString("action"))) {
                return true;
            }
            String uuid = bindings.getString(key);
            if (uuid != null && !"new".equals(uuid)) {
                JSONArray candidates = item.getJSONArray("candidates");
                if (candidates == null || candidates.stream().noneMatch(c -> uuid.equals(((JSONObject)c).getString("uuid")))) {
                    bindings.remove(key);
                    return true;
                }
            }
            return false;
        });
        bindings.keySet().retainAll(selected);
        return result;
    }

    /** 固定模板业务内容与选择，项目本身的并发变更在执行时按最新数据重算。 */
    static String confirmation(ProjectTemplateVo template, List<JSONObject> plans, String operator) {
        List<Object> data = new ArrayList<>();
        data.add(operator);
        data.add(template);
        for (JSONObject plan : plans) {
            data.add(plan.getLong("projectId"));
            data.add(plan.getJSONArray("selected"));
            data.add(plan.getJSONObject("bindings"));
            data.add(plan.getJSONObject("actions"));
        }
        return DigestUtils.sha256Hex(json(data));
    }

    /** 避免序列化共享引用为指向其他配置项的路径。 */
    static String json(Object value) {
        return JSON.toJSONString(value, SerializerFeature.DisableCircularReferenceDetect, SerializerFeature.MapSortField);
    }

    /** 对外仅返回预览和交互需要的字段。 */
    static JSONObject visible(JSONObject plan) {
        JSONObject result = new JSONObject();
        for (String k : Arrays.asList("projectId","name","selected","bindings","items","errors","warnings","required")) {
            result.put(k, plan.get(k));
        }
        return result;
    }

    /** 敏感凭据不进入差异或操作审计。 */
    static void redact(Object value) {
        if (value instanceof Map) {
            Map<?,?> map = (Map<?,?>) value;
            for (Object key : new ArrayList<>(map.keySet())) {
                String name = String.valueOf(key).toLowerCase(Locale.ROOT).replace("_", "");
                if (name.endsWith("password") || name.endsWith("secret") || name.endsWith("token")
                        || name.endsWith("apikey") || name.equals("authorization") || name.endsWith("privatekey")) {
                    map.remove(key);
                } else {
                    redact(map.get(key));
                }
            }
        } else if (value instanceof Collection) {
            for (Object item : (Collection<?>) value) {
                redact(item);
            }
        }
    }
}
