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

import com.alibaba.fastjson.JSONObject;
import neatlogic.framework.auth.core.AuthAction;
import neatlogic.framework.common.constvalue.ApiParamType;
import neatlogic.framework.rdm.auth.label.RDM_BASE;
import neatlogic.framework.rdm.dto.AppStatusRelVo;
import neatlogic.framework.rdm.dto.AppStatusVo;
import neatlogic.framework.restful.annotation.*;
import neatlogic.framework.restful.constvalue.OperationTypeEnum;
import neatlogic.framework.restful.core.privateapi.PrivateApiComponentBase;
import neatlogic.module.rdm.dao.mapper.AppMapper;
import neatlogic.module.rdm.exception.RdmTemplateConfigException;
import neatlogic.module.rdm.service.StatusScopeUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;

@Service
@AuthAction(action = RDM_BASE.class)
@OperationType(type = OperationTypeEnum.UPDATE)
@Transactional
public class ToggleStatusRelApi extends PrivateApiComponentBase {

    @Resource
    private AppMapper appMapper;

    @Override
    public String getName() {
        return "添加或删除应用状态流转关系";
    }

    @Override
    public String getConfig() {
        return null;
    }

    @Input({@Param(name = "fromStatusId", type = ApiParamType.LONG, isRequired = true, desc = "来源状态id"),
            @Param(name = "toStatusId", type = ApiParamType.LONG, isRequired = true, desc = "目标状态id"),
            @Param(name = "appId", type = ApiParamType.LONG, isRequired = true, desc = "应用id"),
            @Param(name = "action", type = ApiParamType.ENUM, isRequired = true, rule = "add,delete", desc = "动作")})
    @Output({@Param(type = ApiParamType.LONG, desc = "关系id")})
    @Description(desc = "添加或删除应用状态流转关系")
    @Override
    public Object myDoService(JSONObject paramObj) {
        String action = paramObj.getString("action");
        // 勾选关系只接收应用和两端状态，配置及关系主键不能从请求附加字段带入。
        AppStatusRelVo appStatusRelVo = new AppStatusRelVo();
        appStatusRelVo.setAppId(paramObj.getLong("appId"));
        appStatusRelVo.setFromStatusId(paramObj.getLong("fromStatusId"));
        appStatusRelVo.setToStatusId(paramObj.getLong("toStatusId"));
        if (appMapper.lockAppById(appStatusRelVo.getAppId()) == null) {
            throw new RdmTemplateConfigException("appId", "invalid");
        }
        AppStatusRelVo oldVo = appMapper.getAppStatusRel(appStatusRelVo);
        if (action.equals("add")) {
            validateScope(appStatusRelVo);
            if (oldVo != null) {
                return oldVo.getId();
            }
            appMapper.insertAppStatusRel(appStatusRelVo);
            return appStatusRelVo.getId();
        } else if (action.equals("delete") && oldVo != null) {
            appMapper.deleteAppStatusRel(appStatusRelVo);
            return oldVo.getId();
        }
        return null;
    }

    /** 两端必须属于当前应用，无状态只能作为来源且不限制目标范围。 */
    private void validateScope(AppStatusRelVo appStatusRelVo) {
        AppStatusVo toStatus = appMapper.getStatusById(appStatusRelVo.getToStatusId());
        if (toStatus == null || !appStatusRelVo.getAppId().equals(toStatus.getAppId())
                || appStatusRelVo.getFromStatusId().equals(appStatusRelVo.getToStatusId())) {
            throw new RdmTemplateConfigException("toStatusId", "invalid");
        }
        if (appStatusRelVo.getFromStatusId().equals(0L)) {
            return;
        }
        AppStatusVo fromStatus = appMapper.getStatusById(appStatusRelVo.getFromStatusId());
        if (fromStatus == null || !appStatusRelVo.getAppId().equals(fromStatus.getAppId())) {
            throw new RdmTemplateConfigException("fromStatusId", "invalid");
        }
        if (!StatusScopeUtils.isCompatible(fromStatus.getScope(), toStatus.getScope())) {
            throw new RdmTemplateConfigException(toStatus.getName(), "scope");
        }
    }

    @Override
    public String getToken() {
        return "/rdm/statusrel/toggle";
    }
}
