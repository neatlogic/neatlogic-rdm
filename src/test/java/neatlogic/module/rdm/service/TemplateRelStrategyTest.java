package neatlogic.module.rdm.service;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import neatlogic.framework.rdm.dto.AppVo;
import neatlogic.framework.rdm.dto.ProjectTemplateAppTypeVo;
import neatlogic.module.rdm.exception.RdmTemplateConfigException;

import java.util.Arrays;
import java.util.Collections;

/** 独立验证关联设置的双向转换和停用保护，无需启动租户或依赖商业模块。 */
public class TemplateRelStrategyTest {
    /** 覆盖两种关联、旧项目引用、模板独立保存和不合法的关系。 */
    public static void main(String[] args) {
        ProjectTemplateAppTypeVo story = entry("story", "{}");
        ProjectTemplateAppTypeVo plan = entry("testplan", "{}");
        checkStrategy(TemplateRelStrategy.fromTemplate(story), "relative", "original");
        checkStrategy(TemplateRelStrategy.fromTemplate(plan), "extend", "original");
        check(TemplateRelStrategy.fromTemplate(entry("task", "{}")).isEmpty(), "任务不能凭空增加关联设置");

        AppVo target = new AppVo();
        target.setId(93L);
        target.setType("testcase");
        target.setIsActive(0);
        AppVo source = new AppVo();
        source.setType("testplan");
        source.setConfig(JSONObject.parseObject("{other:1,relStrategyList:[{toAppId:'93',relType:'extend',action:'copy',extra:1}]}"));
        JSONArray exported = TemplateRelStrategy.fromProject(source, Arrays.asList(source, target));
        checkStrategy(exported, "extend", "copy");
        check(source.getConfig().getJSONArray("relStrategyList").getJSONObject(0).containsKey("toAppId"), "不改变来源应用");
        reject(() -> TemplateRelStrategy.fromProject(source, Collections.singletonList(source)));
        plan.getConfig().put("relStrategyList", exported);
        JSONArray first = TemplateRelStrategy.fromTemplate(plan);
        first.getJSONObject(0).put("action", "original");
        checkStrategy(TemplateRelStrategy.fromTemplate(plan), "extend", "copy");

        ProjectTemplateAppTypeVo draft = entry("testplan", "{other:2}");
        TemplateRelStrategy.prepare(draft, plan, true);
        checkStrategy(draft.getConfig().getJSONArray("relStrategyList"), "extend", "copy");
        check(draft.getConfig().getIntValue("other") == 2, "保留无关配置");
        draft.getConfig().put("relStrategyList", new JSONArray());
        reject(() -> TemplateRelStrategy.prepare(draft, plan, true));
        TemplateRelStrategy.prepare(draft, plan, false);
        checkStrategy(TemplateRelStrategy.fromTemplate(draft), "extend", "original");

        reject(() -> TemplateRelStrategy.fromTemplate(entry("story", plan.getConfig().toJSONString())));
        reject(() -> TemplateRelStrategy.fromTemplate(entry("task", plan.getConfig().toJSONString())));
        reject(() -> TemplateRelStrategy.fromTemplate(entry("testplan", source.getConfig().toJSONString())));
        reject(() -> TemplateRelStrategy.fromTemplate(entry("story", "{relStrategyList:{}}")));
        reject(() -> TemplateRelStrategy.fromTemplate(entry("story", "{relStrategyList:[null]}")));
        exported.add(exported.getJSONObject(0));
        reject(() -> TemplateRelStrategy.fromTemplate(plan));
        exported.remove(1);
        exported.getJSONObject(0).put("action", "invalid");
        reject(() -> TemplateRelStrategy.fromTemplate(plan));
        System.out.println("TemplateRelStrategyTest PASSED");
    }

    /** 构造单个来源应用，避免测试依赖当前环境已安装的应用列表。 */
    private static ProjectTemplateAppTypeVo entry(String type, String config) {
        ProjectTemplateAppTypeVo app = new ProjectTemplateAppTypeVo();
        app.setAppType(type);
        app.setConfig(JSONObject.parseObject(config));
        return app;
    }

    /** 核对完整的可移植字段，防止复制项目私有信息。 */
    private static void checkStrategy(JSONArray list, String relation, String action) {
        check(list.size() == 1, "每种来源应只有一条策略");
        JSONObject row = list.getJSONObject(0);
        check(row.size() == 3 && "testcase".equals(row.getString("toAppType"))
                && relation.equals(row.getString("relType")) && action.equals(row.getString("action")), "策略不匹配：" + row);
    }

    /** 无效输入必须以模板业务异常提示。 */
    private static void reject(Runnable operation) {
        try {
            operation.run();
        } catch (RdmTemplateConfigException expected) {
            return;
        }
        throw new AssertionError("错误的关联策略未被拒绝");
    }

    /** 独立运行时无需开启 JVM 断言。 */
    private static void check(boolean ok, String message) {
        if (!ok) {
            throw new AssertionError(message);
        }
    }
}
