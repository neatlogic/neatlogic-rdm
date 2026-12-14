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

/** 查询项目同步变更。 */
@Service
@AuthAction(action = PROJECT_TEMPLATE_MANAGE.class)
@OperationType(type = OperationTypeEnum.SEARCH)
public class SearchProjectTemplateSyncDetailApi extends PrivateApiComponentBase {
    @Resource
    private ProjectTemplateSyncService syncService;

    @Override
    public String getName() {
        return "rdmsync.taskdetailsearch";
    }

    @Override
    public String getConfig() {
        return null;
    }

    @Override
    public String getToken() {
        return "/rdm/projecttemplate/sync/task/detail/search";
    }

    @Input({@Param(name = "taskId", type = ApiParamType.LONG, isRequired = true, desc = "rdmsync.taskid"),
            @Param(name = "projectId", type = ApiParamType.LONG, isRequired = true, desc = "rdmsync.projectid"),
            @Param(name = "currentPage", type = ApiParamType.INTEGER, defaultValue = "1", desc = "rdmsync.currentpage"),
            @Param(name = "pageSize", type = ApiParamType.INTEGER, defaultValue = "20", desc = "rdmsync.pagesize")})
    @Output({@Param(type = ApiParamType.JSONOBJECT, desc = "rdmsync.taskdetailsearch")})
    @Description(desc = "rdmsync.taskdetailsearch")
    @Override
    public Object myDoService(JSONObject paramObj) {
        return syncService.taskDetailSearch(paramObj);
    }
}
