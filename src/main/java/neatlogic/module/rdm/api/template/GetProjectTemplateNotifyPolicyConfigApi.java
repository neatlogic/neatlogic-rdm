/* Copyright (C) 2025 TechSure Co., Ltd. All Rights Reserved. */
package neatlogic.module.rdm.api.template;

import com.alibaba.fastjson.JSONObject;
import neatlogic.framework.auth.core.AuthAction;
import neatlogic.framework.common.constvalue.ApiParamType;
import neatlogic.framework.rdm.auth.label.PROJECT_TEMPLATE_MANAGE;
import neatlogic.framework.restful.annotation.*;
import neatlogic.framework.restful.constvalue.OperationTypeEnum;
import neatlogic.framework.restful.core.privateapi.PrivateApiComponentBase;
import neatlogic.module.rdm.notify.service.RdmNotifyConfigService;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;

/**
 * 按模板管理权限读取通知元数据，模板草稿由前端统一维护。
 */
@Service
@AuthAction(action = PROJECT_TEMPLATE_MANAGE.class)
@OperationType(type = OperationTypeEnum.SEARCH)
public class GetProjectTemplateNotifyPolicyConfigApi extends PrivateApiComponentBase {

    @Resource
    private RdmNotifyConfigService rdmNotifyConfigService;

    @Override
    public String getName() { return "rdmtemplate.notifymetadata"; }

    @Override
    public String getConfig() { return null; }

    @Override
    public String getToken() { return "/rdm/projecttemplate/notify/policy/config/get"; }

    @Input({
            @Param(name = "targetType", type = ApiParamType.ENUM, rule = "project,app", isRequired = true, desc = "配置目标类型"),
            @Param(name = "appType", type = ApiParamType.STRING, desc = "term.rdm.apptype")
    })
    @Output({@Param(name = "handler", type = ApiParamType.STRING, desc = "服务端生成的通知处理器")})
    @Description(desc = "rdmtemplate.notifymetadata")
    @Override
    public Object myDoService(JSONObject paramObj) {
        return rdmNotifyConfigService.getTemplateMetadata(paramObj.getString("targetType"), paramObj.getString("appType"));
    }
}
