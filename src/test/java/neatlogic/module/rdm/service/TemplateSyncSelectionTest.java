package neatlogic.module.rdm.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import neatlogic.framework.rdm.dto.ProjectTemplateVo;

import java.util.Collections;

/** 同步预览、重试及任务快照的边界检查。 */
public class TemplateSyncSelectionTest {
    /** 验证未授权客户端字段不被采纳，重试不会扩大范围或改变停用意图。 */
    public static void main(String[] args) {
        JSONObject request = JSON.parseObject("{projectId:9,selected:['attr:story:client','event:story:CREATE:a','status:story'],"
                + "bindings:{'event:story:CREATE:a':'old'},ids:{'app:story':3},items:[{key:'fake'}]}");
        JSONObject plan = TemplateSyncSelection.init(request, new JSONObject());
        assert plan.getJSONObject("ids").isEmpty();
        assert plan.getJSONArray("items").isEmpty();
        plan.put("items", JSON.parseArray("[{key:'attr:story:client',action:'update'},"
                + "{key:'event:story:CREATE:a',action:'bind',candidates:[{uuid:'old'}]},"
                + "{key:'status:story',action:'update'}]"));
        TemplateSyncSelection.validate(plan, null);
        assert plan.getJSONArray("errors").isEmpty();
        ProjectTemplateVo template = JSON.parseObject("{id:6,name:'v1',appTypeList:[]}", ProjectTemplateVo.class);
        String hash = TemplateSyncSelection.confirmation(template, Collections.singletonList(plan), "operator");
        template.setName("v2");
        assert !hash.equals(TemplateSyncSelection.confirmation(template, Collections.singletonList(plan), "operator"));
        JSONObject next = JSON.parseObject(TemplateSyncSelection.json(plan));
        next.getJSONArray("items").getJSONObject(0).put("action", "disable");
        next.getJSONArray("items").getJSONObject(1).remove("candidates");
        JSONObject retry = TemplateSyncSelection.retry(plan, next, true);
        assert retry.getJSONArray("selected").equals(Collections.singletonList("status:story"));
        assert retry.getJSONObject("bindings").isEmpty();
        TemplateSyncSelection.validate(next, plan.getJSONObject("actions"));
        assert !next.getJSONArray("errors").isEmpty();
        assert !TemplateSyncSelection.retry(plan, plan, false).getJSONArray("selected").contains("event:story:CREATE:a");
        JSONObject sensitive = JSON.parseObject("{items:[{password:'p',api_key:'x',accessToken:'t',name:'keep'}]}");
        TemplateSyncSelection.redact(sensitive);
        assert sensitive.getJSONArray("items").getJSONObject(0).size() == 1;
        assert TemplateSyncSelection.visible(plan).get("ids") == null;
    }
}
