/*
 *
 * Copyright (C) 2025  TechSure Co., Ltd.  All Rights Reserved.
 * This file is part of the NeatLogic software.
 * Licensed under the NeatLogic Sustainable Use License (NSUL), Version 4.x – 2025.
 * You may use this file only in compliance with the License.
 * See the LICENSE file distributed with this work for the full license text.
 * Unless required by applicable law or agreed to in writing, software distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *
 */

package neatlogic.module.rdm.api.template;

import com.alibaba.fastjson.JSONObject;
import neatlogic.framework.auth.core.AuthAction;
import neatlogic.framework.auth.core.AuthActionChecker;
import neatlogic.framework.common.constvalue.ApiParamType;
import neatlogic.framework.rdm.auth.label.PROJECT_TEMPLATE_MANAGE;
import neatlogic.framework.rdm.auth.label.RDM_BASE;
import neatlogic.framework.rdm.dto.ProjectTemplateAppTypeVo;
import neatlogic.framework.rdm.dto.ProjectTemplateVo;
import neatlogic.framework.restful.annotation.*;
import neatlogic.framework.restful.constvalue.OperationTypeEnum;
import neatlogic.framework.restful.core.privateapi.PrivateApiComponentBase;
import neatlogic.module.rdm.service.ProjectTemplateService;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;

@Service
@AuthAction(action = RDM_BASE.class)
@OperationType(type = OperationTypeEnum.SEARCH)
public class GetProjectTemplateApi extends PrivateApiComponentBase {

    @Resource
    private ProjectTemplateService projectTemplateService;

    @Override
    public String getName() {
        return "nmrat.getprojecttemplateapi.getname";
    }

    @Override
    public String getConfig() {
        return null;
    }

    @Input({@Param(name = "id", type = ApiParamType.LONG, isRequired = true, desc = "common.templateid")})
    @Output({@Param(explode = ProjectTemplateVo.class)})
    @Description(desc = "nmrat.getprojecttemplateapi.getname")
    @Override
    public Object myDoService(JSONObject paramObj) {
        ProjectTemplateVo template = projectTemplateService.getTemplate(paramObj.getLong("id"));
        // 保留普通用户查询模板基础信息的能力，事件、通知参数和策略仅对模板管理员展示。
        if (template != null && !AuthActionChecker.check(PROJECT_TEMPLATE_MANAGE.class)) {
            template.getConfig().remove("notifyPolicyConfig");
            for (ProjectTemplateAppTypeVo app : template.getAppTypeList()) {
                app.getConfig().remove("notifyPolicyConfig");
                app.getConfig().remove("eventList");
            }
        }
        return template;
    }

    @Override
    public String getToken() {
        return "/rdm/projecttemplate/get";
    }
}
