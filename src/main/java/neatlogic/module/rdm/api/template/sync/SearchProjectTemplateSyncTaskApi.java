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

/** 查询模板同步任务。 */
@Service
@AuthAction(action = PROJECT_TEMPLATE_MANAGE.class)
@OperationType(type = OperationTypeEnum.SEARCH)
public class SearchProjectTemplateSyncTaskApi extends PrivateApiComponentBase {
    @Resource
    private ProjectTemplateSyncService syncService;

    @Override
    public String getName() {
        return "rdmsync.tasksearch";
    }

    @Override
    public String getConfig() {
        return null;
    }

    @Override
    public String getToken() {
        return "/rdm/projecttemplate/sync/task/search";
    }

    @Input({@Param(name = "templateId", type = ApiParamType.LONG, isRequired = true, desc = "rdmsync.templateid"),
            @Param(name = "currentPage", type = ApiParamType.INTEGER, defaultValue = "1", desc = "rdmsync.currentpage"),
            @Param(name = "pageSize", type = ApiParamType.INTEGER, defaultValue = "20", desc = "rdmsync.pagesize")})
    @Output({@Param(type = ApiParamType.JSONOBJECT, desc = "rdmsync.tasksearch")})
    @Description(desc = "rdmsync.tasksearch")
    @Override
    public Object myDoService(JSONObject paramObj) {
        return syncService.taskSearch(paramObj);
    }
}
