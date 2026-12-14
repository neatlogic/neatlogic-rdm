package neatlogic.module.rdm.api.template.sync;

import com.alibaba.fastjson.JSONObject;
import neatlogic.framework.auth.core.AuthAction;
import neatlogic.framework.common.constvalue.ApiParamType;
import neatlogic.framework.rdm.auth.label.PROJECT_TEMPLATE_MANAGE;
import neatlogic.framework.rdm.dto.ProjectTemplateVo;
import neatlogic.framework.restful.annotation.*;
import neatlogic.framework.restful.constvalue.OperationTypeEnum;
import neatlogic.framework.restful.core.privateapi.PrivateApiComponentBase;
import neatlogic.module.rdm.service.ProjectTemplateSyncService;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;

/** 提交项目模板同步。 */
@Service
@AuthAction(action = PROJECT_TEMPLATE_MANAGE.class)
@OperationType(type = OperationTypeEnum.UPDATE)
public class SubmitProjectTemplateSyncApi extends PrivateApiComponentBase {
    @Resource
    private ProjectTemplateSyncService syncService;

    @Override
    public String getName() {
        return "rdmsync.submit";
    }

    @Override
    public String getConfig() {
        return null;
    }

    @Override
    public String getToken() {
        return "/rdm/projecttemplate/sync/submit";
    }

    @Input({@Param(name = "templateId", type = ApiParamType.LONG, isRequired = true, desc = "rdmsync.templateid"),
            @Param(name = "template", type = ApiParamType.JSONOBJECT, explode = ProjectTemplateVo.class, desc = "rdmsync.template"),
            @Param(name = "projects", type = ApiParamType.JSONARRAY, isRequired = true, desc = "rdmsync.projects"),
            @Param(name = "confirmation", type = ApiParamType.STRING, isRequired = true, desc = "rdmsync.confirmation"),
            @Param(name = "retryTaskId", type = ApiParamType.LONG, desc = "rdmsync.retrytaskid")})
    @Output({@Param(type = ApiParamType.JSONOBJECT, desc = "rdmsync.submit")})
    @Description(desc = "rdmsync.submit")
    @Override
    public Object myDoService(JSONObject paramObj) {
        return syncService.submit(paramObj);
    }
}
