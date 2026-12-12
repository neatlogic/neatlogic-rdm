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

package neatlogic.module.rdm.api.status;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import neatlogic.framework.auth.core.AuthAction;
import neatlogic.framework.common.constvalue.ApiParamType;
import neatlogic.framework.rdm.auth.label.RDM_BASE;
import neatlogic.framework.rdm.dto.AppStatusRelVo;
import neatlogic.framework.rdm.dto.AppStatusVo;
import neatlogic.framework.rdm.dto.IssueConditionVo;
import neatlogic.framework.restful.annotation.*;
import neatlogic.framework.restful.constvalue.OperationTypeEnum;
import neatlogic.framework.restful.core.privateapi.PrivateApiComponentBase;
import neatlogic.framework.util.RegexUtils;
import neatlogic.module.rdm.dao.mapper.AppMapper;
import neatlogic.module.rdm.exception.RdmTemplateConfigException;
import neatlogic.module.rdm.service.StatusScopeUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.util.HashMap;
import java.util.Map;

@Service
@AuthAction(action = RDM_BASE.class)
@OperationType(type = OperationTypeEnum.UPDATE)
@Transactional
public class SaveStatusApi extends PrivateApiComponentBase {

    @Resource
    private AppMapper appMapper;

    @Override
    public String getName() {
        return "nmras.savestatusapi.getname";
    }

    @Override
    public String getConfig() {
        return null;
    }

    @Input({@Param(name = "id", type = ApiParamType.LONG, desc = "nmras.savestatusapi.input.param.desc.id"),
            @Param(name = "name", type = ApiParamType.REGEX, rule = RegexUtils.ENCHAR, isRequired = true, maxLength = 50, desc = "common.uniquename"),
            @Param(name = "label", type = ApiParamType.STRING, isRequired = true, maxLength = 50, desc = "common.name"),
            @Param(name = "appId", type = ApiParamType.LONG, isRequired = true, desc = "nmraa.getappapi.input.param.desc"),
            @Param(name = "description", type = ApiParamType.STRING, maxLength = 500, desc = "common.description"),
            @Param(name = "scope", type = ApiParamType.ENUM, rule = "original,copy,all", desc = "状态作用范围"),
            @Param(name = "color", type = ApiParamType.STRING, desc = "common.color")})
    @Output({@Param(explode = AppStatusVo.class)})
    @Description(desc = "nmras.savestatusapi.getname")
    @Override
    public Object myDoService(JSONObject paramObj) {
        Long id = paramObj.getLong("id");
        AppStatusVo appStatusVo = JSON.toJavaObject(paramObj, AppStatusVo.class);
        if (appMapper.lockAppById(appStatusVo.getAppId()) == null) {
            throw new RdmTemplateConfigException("appId", "invalid");
        }
        IssueConditionVo condition = new IssueConditionVo();
        condition.setAppId(appStatusVo.getAppId());
        Map<Long, AppStatusVo> statusMap = new HashMap<>();
        for (AppStatusVo status : appMapper.getStatusByAppId(condition)) {
            if (!status.getId().equals(id) && appStatusVo.getName().equalsIgnoreCase(status.getName())) {
                throw new RdmTemplateConfigException(appStatusVo.getName(), "duplicate");
            }
            statusMap.put(status.getId(), status);
        }
        if (id == null) {
            // 项目页面通过独立接口设置起止标记，禁止在新增时绕过单一起始状态约束。
            appStatusVo.setIsStart(0);
            appStatusVo.setIsEnd(0);
            appStatusVo.setSort(statusMap.size() + 1);
            appMapper.insertAppStatus(appStatusVo);
        } else {
            AppStatusVo oldStatus = statusMap.get(id);
            if (oldStatus == null) {
                throw new RdmTemplateConfigException("id", "invalid");
            }
            if (!appStatusVo.getName().equals(oldStatus.getName())) {
                throw new RdmTemplateConfigException(oldStatus.getName(), "locked");
            }
            if (!oldStatus.getScope().equals(appStatusVo.getScope())) {
                validateScopeChange(appStatusVo, statusMap);
            }
            appMapper.updateAppStatus(appStatusVo);
        }
        return null;
    }

    /** 只检查本次修改涉及的入边和出边，保留其他历史流转供用户自行处理。 */
    private void validateScopeChange(AppStatusVo status, Map<Long, AppStatusVo> statusMap) {
        for (AppStatusRelVo rel : appMapper.getStatusRelByAppId(status.getAppId())) {
            AppStatusVo other;
            if (status.getId().equals(rel.getFromStatusId())) {
                other = statusMap.get(rel.getToStatusId());
            } else if (status.getId().equals(rel.getToStatusId()) && !Long.valueOf(0L).equals(rel.getFromStatusId())) {
                other = statusMap.get(rel.getFromStatusId());
            } else {
                continue;
            }
            if (other == null || !StatusScopeUtils.isCompatible(status.getScope(), other.getScope())) {
                throw new RdmTemplateConfigException(status.getName(), "scope");
            }
        }
    }

    @Override
    public String getToken() {
        return "/rdm/status/save";
    }
}
