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

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import neatlogic.framework.auth.core.AuthAction;
import neatlogic.framework.common.constvalue.ApiParamType;
import neatlogic.framework.rdm.auth.label.PROJECT_TEMPLATE_MANAGE;
import neatlogic.framework.rdm.dto.ProjectTemplateVo;
import neatlogic.framework.restful.annotation.*;
import neatlogic.framework.restful.constvalue.OperationTypeEnum;
import neatlogic.framework.restful.core.privateapi.PrivateApiComponentBase;
import neatlogic.module.rdm.service.ProjectTemplateService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;

@Service
@AuthAction(action = PROJECT_TEMPLATE_MANAGE.class)
@OperationType(type = OperationTypeEnum.UPDATE)
@Transactional
public class SaveProjectTemplateApi extends PrivateApiComponentBase {

    @Resource
    private ProjectTemplateService projectTemplateService;

    @Override
    public String getName() {
        return "nmrat.saveprojecttemplateapi.getname";
    }

    @Override
    public String getConfig() {
        return null;
    }

    @Input({@Param(name = "id", desc = "common.templateid", type = ApiParamType.LONG),
            @Param(name = "name", desc = "common.name", isRequired = true, maxLength = 50, xss = true, type = ApiParamType.STRING),
            @Param(name = "isActive", desc = "common.isactive", defaultValue = "0", rule = "0,1", type = ApiParamType.INTEGER),
            @Param(name = "config", desc = "common.config", type = ApiParamType.JSONOBJECT),
            @Param(name = "appTypeList", desc = "nfrd.projecttemplatevo.entityfield.name.apptypelist", isRequired = true, type = ApiParamType.JSONARRAY)})
    @Output({@Param(name = "id", desc = "common.templateid", type = ApiParamType.LONG)})
    @Description(desc = "nmrat.saveprojecttemplateapi.getname")
    @Override
    public Object myDoService(JSONObject paramObj) {
        Long id = paramObj.getLong("id");
        ProjectTemplateVo projectTemplateVo = JSON.toJavaObject(paramObj, ProjectTemplateVo.class);
        return projectTemplateService.saveTemplate(projectTemplateVo, id == null);
    }

    @Override
    public String getToken() {
        return "/rdm/projecttemplate/save";
    }
}
