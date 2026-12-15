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

package neatlogic.module.rdm.auth;

import neatlogic.framework.auth.core.AuthActionChecker;
import neatlogic.framework.rdm.auth.label.PROJECT_MANAGE;
import neatlogic.framework.rdm.dto.ProjectVo;
import neatlogic.framework.rdm.enums.ProjectUserType;
import neatlogic.framework.rdm.exception.ProjectNotFoundException;
import neatlogic.module.rdm.dao.mapper.ProjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** 分别校验项目配置权限和业务操作所需的实际项目角色。 */
@Component
public class ProjectAuthManager {
    private static ProjectMapper projectMapper;

    @Autowired
    public ProjectAuthManager(ProjectMapper _projectMapper) {
        projectMapper = _projectMapper;
    }

    /** 判断已有项目的配置权限，项目不存在时抛出异常。 */
    public static boolean canManageSettings(ProjectVo project) {
        return canManageSettings(project, null);
    }

    /** 按已加载的项目判断配置权限，查询 ID 仅用于提示项目不存在。 */
    public static boolean canManageSettings(ProjectVo project, Long projectId) {
        checkProjectExists(project, projectId);
        return project.getIsOwner() || project.getIsLeader() || AuthActionChecker.check(PROJECT_MANAGE.class);
    }

    /** 项目不存在时抛出异常，仅项目所有人或项目管理员可删除已有项目。 */
    public static boolean canDeleteProject(ProjectVo project) {
        return canDeleteProject(project, null);
    }

    /** 按已加载的项目判断删除权限，查询 ID 仅用于提示项目不存在。 */
    public static boolean canDeleteProject(ProjectVo project, Long projectId) {
        checkProjectExists(project, projectId);
        return project.getIsOwner() || AuthActionChecker.check(PROJECT_MANAGE.class);
    }

    /** 先区分项目不存在和权限不足，保留调用方已有的项目 ID。 */
    private static void checkProjectExists(ProjectVo project, Long projectId) {
        if (project == null) {
            throw projectId == null ? new ProjectNotFoundException() : new ProjectNotFoundException(projectId);
        }
    }

    /** 只匹配调用方明确传入的角色，当前角色不匹配时继续检查下一个指定角色。 */
    private static boolean checkAuth(ProjectVo projectVo, ProjectUserType... userTypes) {
        for (ProjectUserType userType : userTypes) {
            switch (userType) {
                case LEADER:
                    if (projectVo.getIsLeader()) {
                        return true;
                    }
                    break;
                case MEMBER:
                    if (projectVo.getIsMember()) {
                        return true;
                    }
                    break;
                case OWNER:
                    if (projectVo.getIsOwner()) {
                        return true;
                    }
                    break;
            }
        }
        return false;
    }

    public static boolean checkAppAuth(Long appId, ProjectUserType... userTypes) {
        ProjectVo projectVo = projectMapper.getProjectByAppId(appId);
        if (projectVo == null) {
            throw new ProjectNotFoundException();
        }
        if (userTypes != null) {
            return checkAuth(projectVo, userTypes);
        }
        return true;
    }

    public static boolean checkProjectAuth(Long projectId, ProjectUserType... userTypes) {
        ProjectVo projectVo = projectMapper.getProjectById(projectId);
        if (projectVo == null) {
            throw new ProjectNotFoundException();
        }
        if (userTypes != null) {
            return checkAuth(projectVo, userTypes);
        }
        return true;
    }

    public static boolean checkIssueAuth(Long issueId, ProjectUserType... userTypes) {
        ProjectVo projectVo = projectMapper.getProjectByIssueId(issueId);
        if (projectVo == null) {
            throw new ProjectNotFoundException();
        }
        if (userTypes != null) {
            return checkAuth(projectVo, userTypes);
        }
        return true;
    }
}
