package neatlogic.module.rdm.notify.service;

import com.alibaba.fastjson.JSONObject;
import neatlogic.framework.notify.dao.mapper.NotifyMapper;
import neatlogic.framework.notify.dto.NotifyPolicyVo;
import neatlogic.framework.rdm.dto.AppAttrVo;
import neatlogic.framework.rdm.notify.core.IRdmNotifyPolicyHandler;
import neatlogic.module.rdm.exception.RdmTemplateConfigException;
import neatlogic.module.rdm.notify.core.RdmNotifyPolicyHandlerFactory;
import neatlogic.module.rdm.notify.handler.RdmProjectNotifyPolicyHandler;
import neatlogic.module.rdm.notify.handler.StoryNotifyPolicyHandler;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/** 独立验证通知设置在项目和模板间的双向复制，不连接数据库或发送通知。 */
public class TemplateNotifyMappingTest {
    /** 使用真实通知处理器和独立策略查询替身，执行后恢复原注册表。 */
    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        Field registry = RdmNotifyPolicyHandlerFactory.class.getDeclaredField("HANDLER_MAP");
        registry.setAccessible(true);
        Map<String, IRdmNotifyPolicyHandler> handlers = (Map<String, IRdmNotifyPolicyHandler>) registry.get(null);
        Map<String, IRdmNotifyPolicyHandler> saved = new HashMap<>(handlers);
        try {
            handlers.put("project", new RdmProjectNotifyPolicyHandler());
            handlers.put("story", new StoryNotifyPolicyHandler());
            RdmNotifyConfigServiceImpl service = new RdmNotifyConfigServiceImpl();
            NotifyPolicyVo policy = new NotifyPolicyVo();
            policy.setHandler(handlers.get("story").getClassName());
            policy.setId(81L);
            policy.setName("需求通知");
            Field field = RdmNotifyConfigServiceImpl.class.getDeclaredField("notifyMapper");
            field.setAccessible(true);
            field.set(service, Proxy.newProxyInstance(NotifyMapper.class.getClassLoader(), new Class[]{NotifyMapper.class},
                    (proxy, method, params) -> {
                        if (policy.getId().equals(params[0]) || policy.getHandler().equals(params[0])) {
                            return policy;
                        }
                        return null;
                    }));
            verifyProject(service);
            verifyApp(service);
            System.out.println("TemplateNotifyMappingTest PASSED");
        } finally {
            handlers.clear();
            handlers.putAll(saved);
        }
    }

    /** 默认策略不固化具体策略，常量与项目创建触发点开关保留，失效策略不能回退。 */
    private static void verifyProject(RdmNotifyConfigService service) {
        JSONObject old = new JSONObject();
        service.validateTemplate("project", old);
        check(old.isEmpty());
        reject(() -> service.validateTemplate("project", JSONObject.parseObject("{notifyPolicyConfig:[]}")));
        reject(() -> service.validateTemplate("project", JSONObject.parseObject("{notifyPolicyConfig:{isCustom:2}}")));
        reject(() -> service.validateTemplate("project", JSONObject.parseObject("{notifyPolicyConfig:{paramMappingList:{}}}")));
        JSONObject template = JSONObject.parseObject("{notifyPolicyConfig:{isCustom:0,policyId:81,excludeTriggerList:['created'],"
                + "paramMappingList:[{name:'region',type:'constant',value:'HK'}]}}");
        service.validateTemplate("project", template);
        JSONObject project = new JSONObject();
        service.copyFromTemplate("project", template, project, null);
        check("HK".equals(value(project)));
        JSONObject config = project.getJSONObject("notifyPolicyConfig");
        check(config.get("policyId") == null && config.getJSONArray("excludeTriggerList").contains("created"));
        config.put("isCustom", 1);
        config.put("policyId", 81);
        reject(() -> service.validateTemplate("project", project));
        config.put("policyId", 999);
        reject(() -> service.validateTemplate("project", project));
        config.put("isCustom", 0);
        config.getJSONArray("excludeTriggerList").add("unknown");
        reject(() -> service.validateTemplate("project", project));
    }

    /** 同一应用分配独立属性 UUID，复制不修改来源，不将其他应用配置带入模板。 */
    private static void verifyApp(RdmNotifyConfigService service) {
        JSONObject metadata = service.getTemplateMetadata("app", "story");
        check(metadata.getLong("defaultPolicyId") == 81L && metadata.get("policyId") == null);
        JSONObject template = JSONObject.parseObject("{attrList:[{name:'customer',isActive:1}],"
                + "notifyPolicyConfig:{isCustom:1,policyId:81,handler:'wrong',excludeTriggerList:['updated'],"
                + "paramMappingList:[{type:'attr',name:'client',value:'customer'}]}}");
        service.validateTemplate("story", template);
        for (long id : new long[]{11L, 22L}) {
            AppAttrVo attr = new AppAttrVo();
            attr.setName("customer");
            attr.setIsActive(1);
            attr.setIsPrivate(0);
            attr.setId(id);
            JSONObject app = JSONObject.parseObject("{relStrategyList:[]}");
            service.copyFromTemplate("story", template, app, Collections.singletonList(attr));
            check(attr.getUuid().equals(value(app)) && "customer".equals(value(template)));
            check(app.containsKey("relStrategyList"));
            JSONObject snapshot = new JSONObject();
            service.copyToTemplate("story", app, snapshot, Collections.singletonList(attr));
            check(snapshot.size() == 1 && "customer".equals(value(snapshot)) && attr.getUuid().equals(value(app)));
            JSONObject config = snapshot.getJSONObject("notifyPolicyConfig");
            check(config.getLong("policyId") == 81L && metadata.getString("handler").equals(config.getString("handler")));
            attr.setIsActive(0);
            reject(() -> service.copyToTemplate("story", app, snapshot, Collections.singletonList(attr)));
        }
        JSONObject attr = template.getJSONArray("attrList").getJSONObject(0);
        attr.put("isActive", 0);
        reject(() -> service.validateTemplate("story", template));
        attr.put("isActive", 1);
        attr.put("isPrivate", 1);
        reject(() -> service.validateTemplate("story", template));
        template.getJSONArray("attrList").clear();
        reject(() -> service.validateTemplate("story", template));
    }

    /** 取出唯一的测试参数映射值。 */
    private static String value(JSONObject container) {
        return container.getJSONObject("notifyPolicyConfig").getJSONArray("paramMappingList").getJSONObject(0).getString("value");
    }

    /** 无效策略和属性映射必须给出可修复的模板异常。 */
    private static void reject(Runnable action) {
        try {
            action.run();
        } catch (RdmTemplateConfigException expected) {
            return;
        }
        throw new AssertionError("未拦截失效的通知配置");
    }

    /** 不依赖 JVM 断言开关。 */
    private static void check(boolean valid) {
        if (!valid) {
            throw new AssertionError("通知配置转换错误");
        }
    }
}
