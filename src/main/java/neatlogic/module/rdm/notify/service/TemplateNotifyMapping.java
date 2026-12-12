/* Copyright (C) 2025 TechSure Co., Ltd. All Rights Reserved. */
package neatlogic.module.rdm.notify.service;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONException;
import com.alibaba.fastjson.JSONObject;
import neatlogic.framework.notify.dto.InvokeNotifyPolicyConfigVo;
import neatlogic.framework.notify.dto.ParamMappingVo;
import neatlogic.framework.rdm.dto.AppAttrVo;
import neatlogic.module.rdm.exception.RdmTemplateConfigException;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;

import java.util.*;

/** 只复制通知设置，模板引用属性唯一标识，项目引用本项目属性 UUID。 */
final class TemplateNotifyMapping {
    static final String KEY = "notifyPolicyConfig";

    private TemplateNotifyMapping() {
    }

    /** 读取独立副本，避免回写来源配置。旧模板未配置通知时沿用原有默认行为。 */
    static InvokeNotifyPolicyConfigVo read(String bizType, JSONObject source) {
        if (source == null || source.get(KEY) == null) {
            return null;
        }
        // 嵌套字段不经 API 参数注解处理，避免将异常数据当作未配置而回退默认策略。
        if (!(source.get(KEY) instanceof JSONObject) && !(source.get(KEY) instanceof InvokeNotifyPolicyConfigVo)) {
            throw new RdmTemplateConfigException(bizType, "notifyconfig");
        }
        InvokeNotifyPolicyConfigVo config;
        try {
            JSONObject data = source.getJSONObject(KEY);
            String custom = data.getString("isCustom");
            if ((custom != null && !"0".equals(custom) && !"1".equals(custom))
                    || (data.get("paramMappingList") != null && !(data.get("paramMappingList") instanceof JSONArray))
                    || (data.get("excludeTriggerList") != null && !(data.get("excludeTriggerList") instanceof JSONArray))) {
                throw new RdmTemplateConfigException(bizType, "notifyconfig");
            }
            config = data.toJavaObject(InvokeNotifyPolicyConfigVo.class);
        } catch (JSONException | ClassCastException | NumberFormatException ex) {
            throw new RdmTemplateConfigException(bizType, "notifyconfig");
        }
        // 默认策略运行时动态解析。策略名称与路径仅用于展示，不接受客户端快照。
        if (config.getIsCustom() == 0) {
            config.setPolicyId(null);
        }
        config.setPolicyName(null);
        config.setPolicyPath("");
        return config;
    }

    /** 校验模板中每个已绑定的通知参数。未设置 isPrivate 的自定义属性与建项目时一样按 0 处理。 */
    static void validateAttributes(String bizType, InvokeNotifyPolicyConfigVo config, JSONObject container) {
        if (CollectionUtils.isEmpty(config.getParamMappingList())) {
            return;
        }
        Map<String, String> names = new HashMap<>();
        JSONArray attrs = container.getJSONArray("attrList");
        if (attrs != null) {
            for (int i = 0; i < attrs.size(); i++) {
                JSONObject attr = attrs.getJSONObject(i);
                if ((attr.get("isPrivate") == null || "0".equals(attr.getString("isPrivate")))
                        && "1".equals(attr.getString("isActive"))) {
                    String name = attr.getString("name");
                    names.put(name, name);
                }
            }
        }
        bind(bizType, config, names);
    }

    /** 仅在当前应用的启用属性内转换引用，禁止从其他应用或显示名称推测。 */
    static void copy(String bizType, JSONObject source, JSONObject destination, List<AppAttrVo> attrs, boolean toTemplate) {
        InvokeNotifyPolicyConfigVo config = read(bizType, source);
        if (config == null) {
            return;
        }
        Map<String, String> mapping = new HashMap<>();
        if (CollectionUtils.isNotEmpty(attrs)) {
            for (AppAttrVo attr : attrs) {
                if (Integer.valueOf(0).equals(attr.getIsPrivate()) && Integer.valueOf(1).equals(attr.getIsActive())) {
                    if (toTemplate) {
                        mapping.put(attr.getUuid(), attr.getName());
                    } else {
                        mapping.put(attr.getName(), attr.getUuid());
                    }
                }
            }
        }
        bind(bizType, config, mapping);
        destination.put(KEY, JSONObject.toJSON(config));
    }

    /** 项目通知使用常量，应用通知只接受有效属性映射。异常保留参数名和失效引用供修复。 */
    private static void bind(String bizType, InvokeNotifyPolicyConfigVo config, Map<String, String> mapping) {
        if (CollectionUtils.isEmpty(config.getParamMappingList())) {
            return;
        }
        Set<String> params = new HashSet<>();
        for (ParamMappingVo param : config.getParamMappingList()) {
            if (param == null || StringUtils.isBlank(param.getName()) || !params.add(param.getName())) {
                throw new RdmTemplateConfigException(bizType + " / paramMappingList", "notifyconfig");
            }
            if ("project".equals(bizType)) {
                if (!"constant".equals(param.getType())) {
                    throw new RdmTemplateConfigException(bizType + " / " + param.getName(), "notifyconfig");
                }
            } else {
                String value = mapping.get(param.getValue());
                if (!"attr".equals(param.getType()) || StringUtils.isBlank(value)) {
                    throw new RdmTemplateConfigException(bizType + " / " + param.getName() + " / " + param.getValue(), "notifymapping");
                }
                param.setValue(value);
            }
        }
    }
}
