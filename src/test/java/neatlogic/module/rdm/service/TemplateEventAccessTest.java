package neatlogic.module.rdm.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import neatlogic.framework.rdm.dto.ProjectTemplateAppTypeVo;
import neatlogic.framework.rdm.dto.ProjectTemplateVo;
import neatlogic.framework.rdm.dto.ProjectVo;
import neatlogic.framework.rdm.event.RdmEventRuntimeCapabilityFactory;
import neatlogic.framework.rdm.exception.event.RdmEventCapabilityUnavailableException;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

/** 仅加载公共模块，验证旧模板在无商业能力时仍能安全读写及建项。 */
public class TemplateEventAccessTest {
    /** 同时覆盖未安装、授权失效、从未配置事件三种情况。 */
    public static void main(String[] args) throws Exception {
        List<ProjectTemplateAppTypeVo> writes = new ArrayList<>();
        ProjectTemplateServiceImpl service = new ProjectTemplateServiceImpl();
        for (Field field : ProjectTemplateServiceImpl.class.getDeclaredFields()) {
            if (!field.isAnnotationPresent(javax.annotation.Resource.class)) { continue; }
            Class<?> type = field.getType();
            field.setAccessible(true);
            field.set(service, Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, params) -> {
                switch (method.getName()) {
                    case "getProjectTemplateById":
                    case "getProjectTemplateForUpdate":
                        return template((Long) params[0]);
                    case "insertProjectTemplateAppType":
                        writes.add((ProjectTemplateAppTypeVo) params[0]);
                        break;
                }
                return null;
            }));
        }
        ProjectTemplateVo draft = service.getTemplate(1L);
        if (JSON.toJSONString(draft).contains("eventList")) {
            throw new AssertionError("未安装商业模块时禁止返回事件");
        }
        RdmEventRuntimeCapabilityFactory.register(() -> false);
        draft.setName("普通修改");
        service.saveTemplate(draft, false);
        if (writes.size() != 2 || writes.stream().anyMatch(app -> !app.getConfig().containsKey("eventList"))) {
            throw new AssertionError("普通保存不能清空事件或丢失隐藏应用");
        }
        draft.getAppTypeList().get(0).getConfig().put("eventList", new JSONArray());
        try {
            service.saveTemplate(draft, false);
            throw new AssertionError("无权时不能直接提交空数组删除事件");
        } catch (RdmEventCapabilityUnavailableException expected) {
            if (writes.size() != 2) { throw new AssertionError("拒绝前不应写入模板"); }
        }
        ProjectVo project = new ProjectVo();
        project.setTemplateId(1L);
        if (!service.createProject(project).isEventsSkipped()) { throw new AssertionError("应提示跳过事件"); }
        project = new ProjectVo();
        project.setTemplateId(2L);
        if (service.createProject(project).isEventsSkipped()) { throw new AssertionError("无规则时不应提示"); }
        System.out.println("TemplateEventAccessTest PASSED");
    }

    /** 用不同的数据库快照区分查询时的脱敏与保存时的原值。 */
    private static ProjectTemplateVo template(Long id) {
        ProjectTemplateVo template = JSON.parseObject("{isActive:1,appTypeList:[{appType:'story',sort:1,"
                + "config:{attrList:[{uuid:'a',name:'client',type:'text',label:'客户',isActive:1}]}}]}", ProjectTemplateVo.class);
        template.setId(id);
        if (id == 1L) {
            template.getStoredApps().get(0).getConfig().put("eventList", JSON.parseArray("[{uuid:'source'}]"));
            template.getStoredApps().add(JSON.parseObject("{appType:'uninstalled',config:{eventList:[{uuid:'other'}]}}",
                    ProjectTemplateAppTypeVo.class));
        }
        return template;
    }
}
