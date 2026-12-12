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

package neatlogic.module.rdm.api.app;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import neatlogic.framework.auth.core.AuthAction;
import neatlogic.framework.common.constvalue.ApiParamType;
import neatlogic.framework.exception.type.ParamIrregularException;
import neatlogic.framework.rdm.auth.label.RDM_BASE;
import neatlogic.framework.rdm.dto.AppVo;
import neatlogic.framework.rdm.enums.IssueRelType;
import neatlogic.framework.restful.annotation.Description;
import neatlogic.framework.restful.annotation.Input;
import neatlogic.framework.restful.annotation.OperationType;
import neatlogic.framework.restful.annotation.Param;
import neatlogic.framework.restful.constvalue.OperationTypeEnum;
import neatlogic.framework.restful.core.privateapi.PrivateApiComponentBase;
import neatlogic.module.rdm.dao.mapper.AppMapper;
import neatlogic.module.rdm.service.IssueRelStrategyService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.util.Set;
import java.util.TreeSet;

@Service
@AuthAction(action = RDM_BASE.class)
@OperationType(type = OperationTypeEnum.UPDATE)
@Transactional
public class SaveAppConfigApi extends PrivateApiComponentBase {
    @Resource
    private AppMapper appMapper;


    @Override
    public String getName() {
        return "nmraa.saveappconfigapi.getname";
    }

    @Override
    public String getConfig() {
        return null;
    }

    @Input({@Param(name = "id", type = ApiParamType.LONG, isRequired = true, desc = "nmraa.getappapi.input.param.desc"),
            @Param(name = "config", type = ApiParamType.JSONOBJECT, isRequired = true, desc = "common.config")})
    @Description(desc = "nmraa.saveappconfigapi.getname")
    @Override
    public Object myDoService(JSONObject paramObj) {
        AppVo appVo = JSON.toJavaObject(paramObj, AppVo.class);
        // 关联页签可能持有旧快照，通知配置只能由通知接口校验并写入。
        appMapper.lockAppById(appVo.getId());
        AppVo oldApp = appMapper.getAppById(appVo.getId());
        appVo.getConfig().remove("notifyPolicyConfig");
        if (oldApp != null && oldApp.getConfig().containsKey("notifyPolicyConfig")) {
            appVo.getConfig().put("notifyPolicyConfig", oldApp.getConfig().get("notifyPolicyConfig"));
        }
        validateRelStrategy(appVo, oldApp);
        appMapper.saveAppConfig(appVo);
        return null;
    }

    /** 保存其他设置时保留尚未启用的目标策略，只校验本次有变化的关联。 */
    private void validateRelStrategy(AppVo appVo, AppVo oldApp) {
        if (oldApp == null) {
            return;
        }
        JSONArray previous = oldApp.getConfig().getJSONArray("relStrategyList");
        Object value = appVo.getConfig().get("relStrategyList");
        if (value == null) {
            if (previous != null) {
                appVo.getConfig().put("relStrategyList", previous);
            }
            return;
        }
        if (!(value instanceof JSONArray)) {
            throw new ParamIrregularException("relStrategyList");
        }
        JSONArray relStrategyList = (JSONArray) value;
        if (relStrategyList.equals(previous)) {
            return;
        }
        Set<String> keys = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        Set<String> changedTargets = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (int i = 0; i < relStrategyList.size(); i++) {
            if (!(relStrategyList.get(i) instanceof JSONObject)) {
                throw new ParamIrregularException("relStrategyList");
            }
            JSONObject strategy = relStrategyList.getJSONObject(i);
            String type = targetType(oldApp.getProjectId(), strategy);
            String relType = strategy.getString("relType");
            // 新旧两种引用可能指向同一应用，先按实际类型去重，再跳过未变项。
            if (!keys.add(type + ":" + relType)) {
                throw new ParamIrregularException("relStrategyList");
            }
            if (previous != null && previous.contains(strategy)) {
                continue;
            }
            changedTargets.add(type);
            String action = strategy.getString("action");
            if (IssueRelType.getValue(relType) == null) {
                throw new ParamIrregularException("relType");
            }
            if (!IssueRelStrategyService.ACTION_ORIGINAL.equals(action) && !IssueRelStrategyService.ACTION_COPY.equals(action)) {
                throw new ParamIrregularException("action");
            }
        }
        // 旧版项目界面把切回原件表示为移除策略，也要检查目标是否处于启用状态。
        if (previous != null) {
            for (int i = 0; i < previous.size(); i++) {
                JSONObject old = previous.getJSONObject(i);
                if (old != null && !relStrategyList.contains(old)) {
                    changedTargets.add(targetType(oldApp.getProjectId(), old));
                }
            }
        }
        for (String type : changedTargets) {
            AppVo target = appMapper.getAppByProjectIdAndType(oldApp.getProjectId(), type);
            if (target == null || !Integer.valueOf(1).equals(target.getIsActive())) {
                throw new ParamIrregularException("toAppType");
            }
        }
    }

    /** 历史应用 ID 只能在来源项目内解析，混用两种定位字段时必须指向同一应用。 */
    private String targetType(Long projectId, JSONObject strategy) {
        String type = strategy.getString("toAppType");
        if (strategy.get("toAppId") != null) {
            Long targetId;
            try {
                targetId = Long.valueOf(strategy.getString("toAppId"));
            } catch (NumberFormatException ex) {
                throw new ParamIrregularException("toAppId");
            }
            AppVo target = appMapper.getAppById(targetId);
            if (target == null || !projectId.equals(target.getProjectId())
                    || (type != null && !type.equalsIgnoreCase(target.getType()))) {
                throw new ParamIrregularException("toAppId");
            }
            type = target.getType();
        }
        if (type == null) {
            throw new ParamIrregularException("toAppType");
        }
        return type;
    }

    @Override
    public String getToken() {
        return "/rdm/app/config/save";
    }
}
