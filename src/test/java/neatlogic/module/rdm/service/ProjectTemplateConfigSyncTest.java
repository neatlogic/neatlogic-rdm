package neatlogic.module.rdm.service;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import neatlogic.framework.rdm.app.RdmAppCapability;
import neatlogic.framework.rdm.app.RdmAppCapabilityRegistry;
import neatlogic.framework.rdm.dto.AppAttrVo;
import neatlogic.framework.rdm.dto.AppStatusRelVo;
import neatlogic.framework.rdm.dto.AppStatusVo;
import neatlogic.framework.rdm.dto.AppVo;
import neatlogic.module.rdm.dao.mapper.AppMapper;
import neatlogic.module.rdm.dao.mapper.AttrMapper;

import java.lang.reflect.Proxy;
import java.util.*;
import java.util.stream.Collectors;

/** 离线验证同步配置合并，不连接数据库或修改业务数据。 */
public class ProjectTemplateConfigSyncTest {
    private static final Map<String, List<Object>> writes = new HashMap<>();

    /** 项目和模板使用独立的 ID，验证差异、依赖、写入和重复执行。 */
    public static void main(String[] args) {
        RdmAppCapabilityRegistry.register("story", EnumSet.of(RdmAppCapability.OBJECT_SCHEMA));
        AppVo app = JSONObject.parseObject("{id:17,projectId:9,type:'story',isActive:1,"
                + "attrList:[{id:1,name:'source',label:'来源',type:'select',sort:1,isPrivate:0,isActive:1,isRequired:0,"
                + "config:{members:['电话','现场']}},{id:2,name:'staff',label:'人员',type:'user',sort:2,isPrivate:0,isActive:1,isRequired:0},"
                + "{id:3,name:'obsolete',label:'旧字段',type:'text',sort:3,isActive:1,isPrivate:0}],"
                + "statusList:[{id:101,name:'custom',label:'项目独有',isEnd:1,isStart:1,sort:1},"
                + "{id:102,name:'doing',label:'处理中',isStart:0,isEnd:0,sort:2}]}", AppVo.class);
        JSONObject source = JSONObject.parseObject("{attrList:[{name:'source',label:'新来源',type:'select',isActive:1,"
                + "config:{members:['电话','微信']}},{name:'staff',label:'人员',type:'user',isActive:1}],"
                + "statusList:[{uuid:'xyz',name:'doing',label:'进行中',isStart:1,isEnd:0,scope:'all'}],"
                + "statusRelList:[{fromStatusUuid:0,toStatusUuid:'xyz',config:{requiredAttrList:["
                + "{attrName:'source',defaultValue:['微信']},{attrName:'staff'}]}}]}");
        AppStatusRelVo start = JSONObject.parseObject("{id:7,appId:17,fromStatusId:0,toStatusId:102,toStatusName:'doing',"
                + "config:{authList:['a'],userList:['b'],requiredAttrList:[{attrId:1,defaultValue:['现场']},"
                + "{attrId:2,defaultValue:['valid','missing']}]}}", AppStatusRelVo.class);
        AppStatusRelVo extra = JSONObject.parseObject("{id:8,appId:17,fromStatusId:101,toStatusId:102,"
                + "fromStatusName:'custom',toStatusName:'doing'}", AppStatusRelVo.class);
        List<AppStatusRelVo> edges = Arrays.asList(start, extra);
        JSONObject preview = process(app, source, edges, "check", "attr:story:source");
        check(writes.isEmpty(), "预览不得写入");
        check(preview.getJSONArray("warnings").getString(0).contains("35"), "统计失效选项引用数");
        check(preview.getJSONArray("required").contains("status:story"), "旧流转依赖失效选项");
        JSONObject reverse = process(app, source, edges, "check", "status:story");
        check(reverse.getJSONArray("required").contains("attr:story:source"), "新流转缺少下拉选项");
        JSONObject conflict = JSONObject.parseObject(source.toJSONString());
        conflict.getJSONArray("attrList").getJSONObject(0).put("type", "text");
        check(!process(app, conflict, edges, "check", "attr:story:source").getJSONArray("errors").isEmpty(), "不同类型禁止同步");
        process(app, source, edges, "apply", "attr:story:source", "status:story", "attr:story:obsolete");
        AppAttrVo saved = (AppAttrVo) writes.get("updateAppAttr").get(0);
        check(saved.getId() == 1 && saved.getConfig().getJSONArray("members").size() == 2, "原地更新下拉属性");
        check(((AppAttrVo) writes.get("updateAppAttrIsActive").get(0)).getIsActive() == 0, "停用多余字段");
        check(!writes.containsKey("deleteAppAttrById") && !writes.containsKey("deleteAppStatusById"), "不删除项目状态和属性");
        check(((AppStatusRelVo) writes.get("deleteAppStatusRel").get(0)).getId() == 8, "移除项目多余流转");
        AppStatusRelVo rel = (AppStatusRelVo) writes.get("updateAppStatusRelConfig").get(0);
        check(rel.getId() == 7 && rel.getFromStatusId() == 0 && rel.getToStatusId() == 102, "沿用项目流转主键、无状态来源及目标 ID");
        check(rel.getConfig().getJSONArray("authList").contains("a") && rel.getConfig().getJSONArray("userList").contains("b"), "保留项目授权和处理人");
        JSONArray required = rel.getConfig().getJSONArray("requiredAttrList");
        check(required.getJSONObject(0).getJSONArray("defaultValue").contains("微信"), "通用默认值覆盖");
        check(required.getJSONObject(1).getJSONArray("defaultValue").equals(Collections.singletonList("valid")), "仅保留有效项目资源");
        app.setStatusList(writes.get("updateAppStatusType").stream().map(AppStatusVo.class::cast).collect(Collectors.toList()));
        AppStatusVo retained = app.getStatusList().get(1);
        check(retained.getId() == 101 && retained.getIsStart() == 0 && retained.getIsEnd() == 1 && retained.getSort() == 2, "独有状态排序和起止标记");
        app.setAttrList(Arrays.asList(saved, app.getAttrList().get(1)));
        rel.setToStatusName("doing");
        JSONObject second = process(app, source, Collections.singletonList(rel), "preview");
        check(second.getJSONArray("items").isEmpty(), "项目专属配置不产生重复差异 " + second.getJSONArray("items"));
        System.out.println("ProjectTemplateConfigSyncTest PASSED");
    }

    /** 复用实际合并器，测试替身只处理持久化和资源校验。 */
    private static JSONObject process(AppVo app, JSONObject source, List<AppStatusRelVo> edges, String phase, String... selected) {
        JSONObject data = new JSONObject();
        data.put("selected", new JSONArray(new ArrayList<>(Arrays.asList(selected))));
        TemplateSyncPlan plan = new TemplateSyncPlan(data, phase);
        AppMapper apps = mapper(AppMapper.class);
        Map<String, AppAttrVo> attrs = new TemplateSyncAttrs(plan, app, false, apps, mapper(AttrMapper.class))
                .merge(source.getJSONArray("attrList"));
        new TemplateSyncStatuses(apps, app, plan, attrs).merge(source, edges, false);
        plan.finish();
        return data;
    }

    /** 记录写入调用，避免使用真实项目。 */
    private static <T> T mapper(Class<T> type) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class[]{type}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "hasSyncEvents": return false;
                case "hasSyncResource": return "valid".equals(args[2]);
                case "countSyncOptionIssues": return 35;
                case "countSyncStatusIssues": return 18;
                default:
                    writes.computeIfAbsent(method.getName(), k -> new ArrayList<>()).add(args[0]);
                    return null;
            }
        }));
    }

    /** 给出具体失败场景。 */
    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
