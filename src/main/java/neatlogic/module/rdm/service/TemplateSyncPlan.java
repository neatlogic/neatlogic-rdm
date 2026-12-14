package neatlogic.module.rdm.service;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import neatlogic.framework.util.SnowflakeUtil;

import java.util.*;

/** 单项目一次计算的临时状态。所有写操作延迟至全项目依赖校验结束。 */
final class TemplateSyncPlan {
    final JSONObject data;
    final String phase;
    final List<Runnable> ddl = new ArrayList<>();
    final List<Runnable> updates = new ArrayList<>();
    final Set<String> selected = new HashSet<>();
    final Set<String> offered = new HashSet<>();

    /** 调用方提供可信的任务快照，客户端不参与分配项目内部 ID。 */
    TemplateSyncPlan(JSONObject data, String phase) {
        this.data = data;
        this.phase = phase;
        for (String key : Arrays.asList("items", "warnings", "errors", "required", "selected")) {
            data.putIfAbsent(key, new JSONArray());
        }
        data.putIfAbsent("ids", new JSONObject());
        data.putIfAbsent("apps", new JSONObject());
        selected.addAll(data.getJSONArray("selected").toJavaList(String.class));
    }

    /** 重试始终使用同一组预留 ID，防止已建列在异常恢复时重复创建。 */
    Long reserve(String key) {
        JSONObject ids = data.getJSONObject("ids");
        if (ids.getLong(key) == null) {
            if (executing()) {
                throw new IllegalStateException("同步任务缺少预分配标识，请重新预览 " + key);
            }
            ids.put(key, SnowflakeUtil.uniqueLong());
        }
        return ids.getLong(key);
    }

    /** 预览和检查不得修改数据库。 */
    boolean executing() {
        return "prepare".equals(phase) || "apply".equals(phase);
    }

    /** 新应用的从属项默认推荐，停用操作必须单独确认。 */
    boolean item(String key, String appType, String name, String action, Object before, Object after,
                 boolean recommended, String blocked) {
        boolean chosen = selected.contains(key);
        if (!chosen && blocked == null && Objects.equals(before, after)) {
            return false;
        }
        offered.add(key);
        JSONObject item = new JSONObject(true);
        item.put("key", key);
        item.put("type", key.substring(0, key.indexOf(':')));
        item.put("appType", appType);
        item.put("name", name);
        item.put("before", before);
        item.put("after", after);
        item.put("recommended", blocked == null && recommended && !"disable".equals(action));
        if (blocked != null) {
            item.put("blocked", blocked);
            action = "conflict";
            if (chosen) {
                error(key + " " + blocked, null);
            }
        }
        item.put("action", action);
        if (!executing()) {
            data.getJSONArray("items").add(item);
        }
        return chosen && blocked == null;
    }

    /** 保留依赖信息，无法补选的冲突仍需用户处理。 */
    void error(String message, String required) {
        JSONArray errors = data.getJSONArray("errors");
        if (!errors.contains(message)) {
            errors.add(message);
        }
        if (required != null && !selected.contains(required) && !data.getJSONArray("required").contains(required)) {
            data.getJSONArray("required").add(required);
        }
    }

    /** 预览阶段展示选中操作对历史工作项的影响。 */
    void warn(String message) {
        if (!executing() && !data.getJSONArray("warnings").contains(message)) {
            data.getJSONArray("warnings").add(message);
        }
    }

    /** 只允许补选实际存在、未被阻止的配置项。 */
    void finish() {
        if (!executing()) {
            data.getJSONArray("required").removeIf(key -> !offered.contains(key) && !String.valueOf(key).startsWith("event:"));
            return;
        }
        if (!data.getJSONArray("errors").isEmpty()) {
            throw new IllegalStateException(data.getJSONArray("errors").getString(0));
        }
        if ("prepare".equals(phase)) {
            ddl.forEach(Runnable::run);
        } else {
            updates.forEach(Runnable::run);
        }
    }

    /** 将缺省数组视为空集合，不修改来源 JSON。 */
    static JSONArray list(JSONObject object, String key) {
        if (object == null || object.get(key) == null) {
            return new JSONArray();
        }
        return object.getJSONArray(key);
    }
}
