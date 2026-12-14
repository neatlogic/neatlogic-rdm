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

/** 检查项目配置同步依赖。 */
@Service
@AuthAction(action = PROJECT_TEMPLATE_MANAGE.class)
@OperationType(type = OperationTypeEnum.SEARCH)
public class CheckProjectTemplateSyncApi extends PrivateApiComponentBase {
    @Resource
    private ProjectTemplateSyncService syncService;

    @Override
    public String getName() {
        return "rdmsync.check";
    }

    @Override
    public String getConfig() {
        return null;
    }

    @Override
    public String getToken() {
        return "/rdm/projecttemplate/sync/check";
    }

    @Input({@Param(name = "templateId", type = ApiParamType.LONG, isRequired = true, desc = "rdmsync.templateid"),
            @Param(name = "template", type = ApiParamType.JSONOBJECT, explode = ProjectTemplateVo.class, desc = "rdmsync.template"),
            @Param(name = "projects", type = ApiParamType.JSONARRAY, isRequired = true, desc = "rdmsync.projects")})
    @Output({@Param(type = ApiParamType.JSONOBJECT, desc = "rdmsync.check")})
    @Description(desc = "rdmsync.check")
    @Override
    public Object myDoService(JSONObject paramObj) {
        return syncService.check(paramObj);
    }
}
