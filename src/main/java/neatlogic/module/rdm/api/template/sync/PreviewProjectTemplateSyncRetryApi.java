package neatlogic.module.rdm.api.template.sync;

import com.alibaba.fastjson.JSONObject;
import neatlogic.framework.auth.core.AuthAction;
import neatlogic.framework.common.constvalue.ApiParamType;
import neatlogic.framework.rdm.auth.label.PROJECT_TEMPLATE_MANAGE;
import neatlogic.framework.restful.annotation.*;
import neatlogic.framework.restful.constvalue.OperationTypeEnum;
import neatlogic.framework.restful.core.privateapi.PrivateApiComponentBase;
import neatlogic.module.rdm.service.ProjectTemplateSyncService;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;

/** 预览失败项目重试。 */
@Service
@AuthAction(action = PROJECT_TEMPLATE_MANAGE.class)
@OperationType(type = OperationTypeEnum.SEARCH)
public class PreviewProjectTemplateSyncRetryApi extends PrivateApiComponentBase {
    @Resource
    private ProjectTemplateSyncService syncService;

    @Override
    public String getName() {
        return "rdmsync.retrypreview";
    }

    @Override
    public String getConfig() {
        return null;
    }

    @Override
    public String getToken() {
        return "/rdm/projecttemplate/sync/retry/preview";
    }

    @Input({@Param(name = "taskId", type = ApiParamType.LONG, isRequired = true, desc = "rdmsync.taskid")})
    @Output({@Param(type = ApiParamType.JSONOBJECT, desc = "rdmsync.retrypreview")})
    @Description(desc = "rdmsync.retrypreview")
    @Override
    public Object myDoService(JSONObject paramObj) {
        return syncService.retryPreview(paramObj);
    }
}
