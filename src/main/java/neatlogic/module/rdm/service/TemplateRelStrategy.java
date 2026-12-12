package neatlogic.module.rdm.service;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import neatlogic.framework.rdm.dto.AppVo;
import neatlogic.framework.rdm.dto.ProjectTemplateAppTypeVo;
import neatlogic.framework.rdm.enums.IssueRelType;
import neatlogic.module.rdm.exception.RdmTemplateConfigException;

import java.util.Collections;
import java.util.List;

/** 关联策略只携带应用类型、关系类型和动作，避免把项目应用 ID 或其他项目配置带入模板。 */
final class TemplateRelStrategy {
    static final String KEY = "relStrategyList";
    static final String TARGET = "testcase";

    private TemplateRelStrategy() {
    }

    /** 旧项目可能仅以应用 ID 指向目标，解析范围限定在来源项目，包含已停用的应用。 */
    static JSONArray fromProject(AppVo app, List<AppVo> apps) {
        return convert(app.getType(), app.getConfig(), apps);
    }

    /** 模板必须使用应用类型，每次生成独立配置，避免项目与模板共用可变对象。 */
    static JSONArray fromTemplate(ProjectTemplateAppTypeVo app) {
        return convert(app.getAppType(), app.getConfig(), Collections.emptyList());
    }

    /** 旧客户端缺少关联设置时保留已有值，目标持续停用期间禁止修改。 */
    static void prepare(ProjectTemplateAppTypeVo app, ProjectTemplateAppTypeVo previous, boolean targetLocked) {
        JSONObject config = app.getConfig();
        JSONArray strategies = fromTemplate(app);
        if (previous != null && (config.get(KEY) == null || targetLocked)) {
            JSONArray saved = fromTemplate(previous);
            if (config.get(KEY) == null) {
                strategies = saved;
            } else if (!saved.equals(strategies)) {
                throw new RdmTemplateConfigException(app.getAppType(), "relstrategylocked");
            }
        } else if (targetLocked && previous == null && !strategies.isEmpty()
                && IssueRelStrategyService.ACTION_COPY.equals(strategies.getJSONObject(0).getString("action"))) {
            throw new RdmTemplateConfigException(app.getAppType(), "relstrategylocked");
        }
        if (!strategies.isEmpty()) {
            config.put(KEY, strategies);
        }
    }

    /** 两种来源各支持一条指向测试用例的策略。显式保存默认原件，便于按关系定位后切回原件。 */
    private static JSONArray convert(String source, JSONObject config, List<AppVo> apps) {
        Object value = null;
        if (config != null) {
            value = config.get(KEY);
        }
        if (value != null && !(value instanceof JSONArray)) {
            throw new RdmTemplateConfigException(source, "relstrategy");
        }
        JSONArray list = (JSONArray) value;
        String relation;
        if ("story".equalsIgnoreCase(source)) {
            relation = IssueRelType.RELATIVE.getValue();
        } else if ("testplan".equalsIgnoreCase(source)) {
            relation = IssueRelType.EXTEND.getValue();
        } else if (list == null || list.isEmpty()) {
            return new JSONArray();
        } else {
            throw new RdmTemplateConfigException(source, "relstrategy");
        }

        String action = IssueRelStrategyService.ACTION_ORIGINAL;
        if (list != null && !list.isEmpty()) {
            if (list.size() != 1 || !(list.get(0) instanceof JSONObject)) {
                throw new RdmTemplateConfigException(source, "relstrategy");
            }
            JSONObject row = list.getJSONObject(0);
            String type = row.getString("toAppType");
            String id = row.getString("toAppId");
            if (id != null) {
                if (apps.stream().noneMatch(app -> id.equals(app.getId().toString()) && TARGET.equalsIgnoreCase(app.getType()))) {
                    throw new RdmTemplateConfigException(source, "relstrategy");
                }
                if (type == null) {
                    type = TARGET;
                }
            }
            action = row.getString("action");
            // 与项目执行时的匹配规则一致，写入模板时统一输出小写类型。
            if (!TARGET.equalsIgnoreCase(type) || !relation.equalsIgnoreCase(row.getString("relType"))
                    || (!IssueRelStrategyService.ACTION_ORIGINAL.equals(action) && !IssueRelStrategyService.ACTION_COPY.equals(action))) {
                throw new RdmTemplateConfigException(source, "relstrategy");
            }
        }
        JSONObject row = new JSONObject();
        row.put("toAppType", TARGET);
        row.put("relType", relation);
        row.put("action", action);
        JSONArray result = new JSONArray();
        result.add(row);
        return result;
    }
}
