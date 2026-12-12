/* Copyright (C) 2025 TechSure Co., Ltd. All Rights Reserved. */
package neatlogic.module.rdm.notify.service;

import com.alibaba.fastjson.JSONObject;
import neatlogic.framework.notify.dto.InvokeNotifyPolicyConfigVo;
import neatlogic.framework.rdm.dto.AppAttrVo;

import java.util.List;

/**
 * RDM项目和应用通知策略覆盖配置服务。
 */
public interface RdmNotifyConfigService {

    /** 模板没有目标项目 ID，仅按业务分类获取处理器和默认策略。 */
    JSONObject getTemplateMetadata(String targetType, String appType);

    /** 保存模板或建项前按模板属性标识校验通知配置，并清理仅供展示的字段。 */
    void validateTemplate(String bizType, JSONObject container);

    /** 项目另存为模板时，将该应用的属性 UUID 转换为唯一标识。 */
    void copyToTemplate(String bizType, JSONObject source, JSONObject destination, List<AppAttrVo> attrs);

    /** 新建项目时，按新应用的属性重新绑定通知参数。 */
    void copyFromTemplate(String bizType, JSONObject source, JSONObject destination, List<AppAttrVo> attrs);

    JSONObject getConfig(String targetType, Long targetId);

    void saveConfig(String targetType, Long targetId, InvokeNotifyPolicyConfigVo configVo);
}
