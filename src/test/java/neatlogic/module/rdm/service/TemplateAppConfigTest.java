package neatlogic.module.rdm.service;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import neatlogic.framework.rdm.dto.ProjectTemplateAppTypeVo;
import neatlogic.module.rdm.exception.RdmTemplateConfigException;

import java.util.function.Consumer;

/** 独立运行的模板配置回归，覆盖历史引用、跨项目配置和整体保存的校验。 */
public class TemplateAppConfigTest {
    /** 验证旧模板可编辑、保存后标识稳定，且项目专属配置不会随模板传播。 */
    public static void main(String[] args) {
        ProjectTemplateAppTypeVo app = example();
        TemplateAppConfig previous = TemplateAppConfig.normalize(app);
        previous.validate(null);
        JSONObject config = app.getConfig();
        JSONArray statuses = config.getJSONArray("statusList");
        JSONArray relations = config.getJSONArray("statusRelList");
        check(statuses.getJSONObject(0).getIntValue("sort") == 1, "缺少排序时按数组顺序");
        check("all".equals(statuses.getJSONObject(0).getString("scope")), "历史状态默认全部可用");
        check(statuses.getJSONObject(1).getInteger("isStart") == 0, "缺少起始标记时默认关闭");
        check(relations.getJSONObject(0).getInteger("fromStatusUuid") == 0, "字符串零转换成无状态");
        check(relations.getJSONObject(1).getString("fromStatusUuid").equals(statuses.getJSONObject(0).getString("uuid")),
                "通过原项目 ID 还原状态 UUID");
        JSONObject settings = relations.getJSONObject(1).getJSONObject("config");
        check(!settings.containsKey("authList") && !settings.containsKey("userList"), "移除项目授权和处理人");
        JSONArray required = settings.getJSONArray("requiredAttrList");
        check("note".equals(required.getJSONObject(0).getString("attrName")), "原属性 ID 精确还原唯一标识");
        check(!required.getJSONObject(0).containsKey("attrId"), "模板不携带原项目属性 ID");
        check("原值".equals(required.getJSONObject(0).getJSONArray("defaultValue").getString(0)), "通用默认值保留");
        check(!required.getJSONObject(1).containsKey("defaultValue"), "项目专属属性可必填但不携带默认值");

        ProjectTemplateAppTypeVo edited = example();
        edited.getConfig().getJSONArray("statusList").getJSONObject(0).put("label", "新的名称");
        edited.getConfig().getJSONArray("attrList").getJSONObject(0).put("label", "新的说明");
        TemplateAppConfig.normalize(edited).validate(previous);
        TemplateAppConfig.normalize(edited).validate(previous);
        check("新的名称".equals(edited.getConfig().getJSONArray("statusRelList").getJSONObject(0).getString("toStatusLabel")),
                "显示名称可修改，重复读取不丢失关系");

        reject(previous, c -> c.getJSONArray("statusList").getJSONObject(0).put("name", "newKey"));
        reject(previous, c -> c.getJSONArray("attrList").getJSONObject(0).put("name", "newKey"));
        reject(previous, c -> c.getJSONArray("statusList").add(JSONObject.parseObject("{uuid:'new',name:'DONE',label:'重复'}")));
        reject(previous, c -> c.getJSONArray("attrList").add(JSONObject.parseObject("{uuid:'new',name:'NOTE',type:'text'}")));
        reject(previous, c -> c.getJSONArray("statusList").getJSONObject(1).put("isStart", 1));
        reject(previous, c -> c.getJSONArray("statusList").getJSONObject(0).put("scope", "copy"));
        reject(previous, c -> c.getJSONArray("statusRelList").getJSONObject(0).put("toStatusUuid", "missing"));
        reject(previous, c -> c.getJSONArray("attrList").getJSONObject(0).put("isActive", 0));
        reject(previous, c -> c.getJSONArray("attrList").remove(0));
        reject(previous, c -> c.getJSONArray("statusRelList").add(JSONObject.parseObject("{fromStatusUuid:0,toStatusUuid:'s1'}")));
        System.out.println("TemplateAppConfigTest PASSED");
    }

    /** 同时覆盖早期模板的 UUID 引用和项目另存为模板遗留的数字 ID。 */
    private static ProjectTemplateAppTypeVo example() {
        ProjectTemplateAppTypeVo app = new ProjectTemplateAppTypeVo();
        app.setAppType("story");
        app.setConfig(JSONObject.parseObject("{attrList:["
                + "{id:11,uuid:'a1',name:'note',label:'说明',type:'text',isActive:1},"
                + "{id:12,uuid:'a2',name:'iteration',type:'iteration',isActive:1,isPrivate:1}],"
                + "statusList:[{id:1,uuid:'s1',name:'open',label:'打开',isStart:1},"
                + "{id:2,name:'done',label:'完成',isEnd:1,scope:'original'}],"
                + "statusRelList:[{fromStatusUuid:'0',toStatusUuid:'s1'},"
                + "{fromStatusId:1,toStatusId:2,config:{authList:[1],userList:[2],requiredAttrList:["
                + "{attrId:11,defaultValue:['原值']},{attrName:'iteration',defaultValue:[777]}]}}]}"));
        return app;
    }

    /** 每次只变更一个条件，确保错误由业务校验抛出。 */
    private static void reject(TemplateAppConfig previous, Consumer<JSONObject> change) {
        ProjectTemplateAppTypeVo app = example();
        change.accept(app.getConfig());
        try {
            TemplateAppConfig.normalize(app).validate(previous);
        } catch (RdmTemplateConfigException expected) {
            return;
        }
        throw new AssertionError("应拒绝无效配置：" + app.getConfig());
    }

    /** 独立运行时不依赖 JVM 开启断言。 */
    private static void check(boolean passed, String message) {
        if (!passed) {
            throw new AssertionError(message);
        }
    }
}
