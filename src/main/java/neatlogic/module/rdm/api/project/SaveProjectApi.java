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

package neatlogic.module.rdm.api.project;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import neatlogic.framework.asynchronization.threadlocal.UserContext;
import neatlogic.framework.auth.core.AuthAction;
import neatlogic.framework.common.constvalue.ApiParamType;
import neatlogic.framework.common.constvalue.GroupSearch;
import neatlogic.framework.rdm.app.RdmAppCapability;
import neatlogic.framework.rdm.app.RdmAppCapabilityRegistry;
import neatlogic.framework.rdm.auth.label.RDM_BASE;
import neatlogic.framework.rdm.dto.*;
import neatlogic.framework.rdm.enums.ProjectUserType;
import neatlogic.framework.rdm.exception.CreateObjectSchemaException;
import neatlogic.framework.rdm.exception.ProjectNameIsExistsException;
import neatlogic.framework.rdm.exception.ProjectNotAuthException;
import neatlogic.framework.rdm.notify.constvalue.RdmProjectNotifyTriggerType;
import neatlogic.framework.rdm.notify.dto.RdmNotifyContextVo;
import neatlogic.framework.restful.annotation.*;
import neatlogic.framework.restful.constvalue.OperationTypeEnum;
import neatlogic.framework.restful.core.privateapi.PrivateApiComponentBase;
import neatlogic.framework.restful.dto.ApiExampleVo;
import neatlogic.framework.transaction.core.EscapeTransactionJob;
import neatlogic.module.rdm.auth.ProjectAuthManager;
import neatlogic.module.rdm.dao.mapper.ProjectMapper;
import neatlogic.module.rdm.notify.service.RdmNotifyService;
import neatlogic.module.rdm.service.ProjectService;
import neatlogic.module.rdm.service.ProjectTemplateService;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.util.*;

/** 创建项目或保存已有项目的基本信息与成员。 */
@Service
@AuthAction(action = RDM_BASE.class)
@OperationType(type = OperationTypeEnum.UPDATE)
@Transactional
public class SaveProjectApi extends PrivateApiComponentBase {
    @Resource
    private ProjectMapper projectMapper;

    @Resource
    private ProjectTemplateService projectTemplateService;

    @Resource
    private ProjectService projectService;

    @Resource
    private RdmNotifyService rdmNotifyService;

    @Override
    public String getName() {
        return "nmrap.saveprojectapi.getname";
    }

    @Override
    public String getConfig() {
        return null;
    }

    /** 通过代码组装请求示例，返回带标题和说明的场景列表。 */
    @Override
    public java.util.List<ApiExampleVo> example() {
        JSONObject resultObj = new JSONObject();
        resultObj.put("id", 1436317711867905L);
        resultObj.put("name", "项目名称");
        resultObj.put("templateId", 1L);
        resultObj.put("description", "<p>test</p>");
        resultObj.put("color", "#F9E31C");
        JSONArray dateRange = new JSONArray();
        dateRange.add("2025-06-04");
        dateRange.add("2025-07-03");
        resultObj.put("dateRange", dateRange);
        JSONArray userList = new JSONArray();
        {
            JSONObject userObj = new JSONObject();
            userObj.put("isNew", true);
            userObj.put("userId", "user#fccf704231734072a1bf80d90b2d1de2");
            JSONArray userTypeList = new JSONArray();
            JSONObject userTypeObj = new JSONObject();
            userTypeObj.put("userType", "owner");
            userTypeObj.put("userTypeName", "项目所有人");
            userTypeList.add(userTypeObj);
            userObj.put("userTypeList", userTypeList);
            userList.add(userObj);
        }
        {
            JSONObject userObj = new JSONObject();
            userObj.put("isNew", true);
            userObj.put("userId", "fccf704231734072a1bf80d90b2d1de2");
            JSONArray userTypeList = new JSONArray();
            JSONObject userTypeObj = new JSONObject();
            userTypeObj.put("userType", "leader");
            userTypeObj.put("userTypeName", "项目负责人");
            userTypeList.add(userTypeObj);
            userObj.put("userTypeList", userTypeList);
            userList.add(userObj);
        }

        {
            JSONObject userObj = new JSONObject();
            userObj.put("isNew", true);
            userObj.put("userId", "fccf704231734072a1bf80d90b2d1de2");
            JSONArray userTypeList = new JSONArray();
            JSONObject userTypeObj = new JSONObject();
            userTypeObj.put("userType", "member");
            userTypeObj.put("userTypeName", "项目成员");
            userTypeList.add(userTypeObj);
            userObj.put("userTypeList", userTypeList);
            userList.add(userObj);
        }
        resultObj.put("userList", userList);
        return java.util.Collections.singletonList(new ApiExampleVo("common.example", "nf.api.example.replacevalues", resultObj));
    }

    /** 编辑时按已保存的项目角色或项目管理权限授权。 */
    @Input({@Param(name = "includeEventResult", type = ApiParamType.INTEGER, rule = "0,1", desc = "是否返回事件复制结果"),
            @Param(name = "id", type = ApiParamType.LONG, desc = "nmrap.saveprojectapi.input.param.desc.id"),
            @Param(name = "name", type = ApiParamType.STRING, xss = true, isRequired = true, maxLength = 50, desc = "term.rdm.projectname"),
            @Param(name = "templateId", type = ApiParamType.LONG, isRequired = true, desc = "term.rdm.projecttype"),
            @Param(name = "description", type = ApiParamType.STRING, desc = "common.description", maxLength = 5000),
            @Param(name = "dateRange", type = ApiParamType.JSONARRAY, desc = "term.rdm.startenddate"),
            @Param(name = "userList", type = ApiParamType.JSONARRAY, desc = "common.userlist"),
            @Param(name = "color", type = ApiParamType.STRING, desc = "common.color")})
    @Output({@Param(name = "id", type = ApiParamType.STRING, desc = "term.cmdb.ciid")})
    @Description(desc = "nmrap.saveprojectapi.getname")
    @Override
    public Object myDoService(JSONObject paramObj) {
        Long id = paramObj.getLong("id");
        ProjectVo oldProjectVo = null;
        ProjectTemplateResultVo result = null;
        if (id != null) {
            oldProjectVo = projectMapper.getProjectById(id);
        }
        ProjectVo projectVo = JSON.toJavaObject(paramObj, ProjectVo.class);
        projectVo.setIsClose(0);
        if (projectMapper.checkProjectNameIsExists(projectVo) > 0) {
            throw new ProjectNameIsExistsException(projectVo.getName());
        }
        if (id == null) {
            // 所有应用的流转和属性校验完成后，再执行独立事务中的建表操作。
            result = projectTemplateService.createProject(projectVo);
            List<AppVo> appList = result.getApps();
            for (AppVo appVo : appList) {
                if (RdmAppCapabilityRegistry.has(appVo.getType(), RdmAppCapability.OBJECT_SCHEMA)) {
                    EscapeTransactionJob.State s = projectService.buildObjectSchema(appVo);
                    if (!s.isSucceed()) {
                        throw new CreateObjectSchemaException(appVo.getName());
                    }
                }
            }

            ProjectUserVo projectUserVo = new ProjectUserVo();
            projectUserVo.setUserId(UserContext.get().getUserUuid(true));
            projectUserVo.setUserType(ProjectUserType.OWNER.getValue());
            projectUserVo.setProjectId(projectVo.getId());
            projectMapper.insertProjectUser(projectUserVo);
        } else {
            // 以保存前的项目成员关系授权，提交的成员列表不参与本次判断。
            if (!ProjectAuthManager.canManageSettings(oldProjectVo, id)) {
                throw new ProjectNotAuthException(projectVo.getName());
            }
            projectMapper.updateProject(projectVo);
            //清除用户数据
            projectMapper.deleteProjectUserByProjectId(projectVo.getId(), new ArrayList<String>() {{
                this.add(ProjectUserType.OWNER.getValue());
                this.add(ProjectUserType.MEMBER.getValue());
                this.add(ProjectUserType.LEADER.getValue());
            }});
        }
        if (CollectionUtils.isNotEmpty(projectVo.getUserList())) {
            for (ProjectUserVo userVo : projectVo.getUserList()) {
                for (ProjectUserTypeVo userTypeVo : userVo.getUserTypeList()) {
                    ProjectUserVo projectUserVo = new ProjectUserVo();
                    projectUserVo.setUserId(userVo.getUserId().replace(GroupSearch.USER.getValuePlugin(), ""));
                    projectUserVo.setUserType(userTypeVo.getUserType());
                    projectUserVo.setProjectId(projectVo.getId());
                    projectMapper.insertProjectUser(projectUserVo);
                }
            }
        }

        ProjectVo currentProjectVo = projectMapper.getProjectById(projectVo.getId());
        RdmNotifyContextVo notifyContextVo = new RdmNotifyContextVo();
        notifyContextVo.setBizType("project");
        notifyContextVo.setProjectVo(currentProjectVo);
        notifyContextVo.setOldProjectVo(oldProjectVo);
        if (oldProjectVo == null) {
            rdmNotifyService.notify(notifyContextVo, RdmProjectNotifyTriggerType.CREATED);
        } else {
            if (isBasicInfoChanged(oldProjectVo, currentProjectVo)) {
                rdmNotifyService.notify(notifyContextVo, RdmProjectNotifyTriggerType.UPDATED);
            }
            if (!buildUserSnapshot(oldProjectVo).equals(buildUserSnapshot(currentProjectVo))) {
                rdmNotifyService.notify(notifyContextVo, RdmProjectNotifyTriggerType.MEMBER_CHANGED);
            }
        }
        // 兼容旧客户端默认只读取项目主键的约定。
        if (Integer.valueOf(1).equals(paramObj.getInteger("includeEventResult"))) {
            if (result == null) {
                return new ProjectTemplateResultVo(projectVo.getId(), false, null);
            }
            return result;
        }
        return projectVo.getId();
    }

    /**
     * 成员比较只关心用户与项目角色组合，忽略查询顺序和显示字段。
     */
    private Set<String> buildUserSnapshot(ProjectVo projectVo) {
        Set<String> resultSet = new TreeSet<>();
        if (projectVo == null || CollectionUtils.isEmpty(projectVo.getUserList())) {
            return resultSet;
        }
        for (ProjectUserVo userVo : projectVo.getUserList()) {
            if (CollectionUtils.isEmpty(userVo.getUserTypeList())) {
                continue;
            }
            for (ProjectUserTypeVo userTypeVo : userVo.getUserTypeList()) {
                resultSet.add(userVo.getUserId() + "#" + userTypeVo.getUserType());
            }
        }
        return resultSet;
    }

    /**
     * 状态和成员变化由独立触发点处理，此处只判断项目基础信息。
     */
    private boolean isBasicInfoChanged(ProjectVo oldProjectVo, ProjectVo currentProjectVo) {
        return !Objects.equals(oldProjectVo.getName(), currentProjectVo.getName())
                || !Objects.equals(oldProjectVo.getDescription(), currentProjectVo.getDescription())
                || !Objects.equals(oldProjectVo.getStartDate(), currentProjectVo.getStartDate())
                || !Objects.equals(oldProjectVo.getEndDate(), currentProjectVo.getEndDate())
                || !Objects.equals(oldProjectVo.getColor(), currentProjectVo.getColor());
    }

    @Override
    public String getToken() {
        return "/rdm/project/save";
    }

}
