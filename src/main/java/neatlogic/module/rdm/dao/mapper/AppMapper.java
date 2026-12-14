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

package neatlogic.module.rdm.dao.mapper;

import neatlogic.framework.rdm.dto.*;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface AppMapper {
    /** 锁定应用行，串行化同一应用内的状态、属性标识和流转关系校验与写入。 */
    Long lockAppById(Long appId);

    AppVo getAppByProjectIdAndType(@Param("projectId") Long projectId, @Param("type") String type);

    AppStatusRelVo getAppStatusRel(AppStatusRelVo appStatusRelVo);


    List<AppStatusRelVo> getStatusRelByAppId(Long appId);

    List<AppVo> listAllAppAttr();

    AppVo getAppById(Long id);

    AppUserSettingVo getAppUserSetting(@Param("userId") String userId, @Param("appId") Long appId);

    List<AppVo> getIterationAppType(Long iterationId);

    List<AppVo> getAppDetailByProjectId(@Param("projectId") Long projectId, @Param("isActive") Integer isActive);

    AppStatusVo getStatusById(Long id);

    AppStatusVo getStatusByAppIdAndName(@Param("appId") Long appId, @Param("name") String name);

    List<AppStatusVo> getStatusByAppId(IssueVo issueVo);

    /**
     * 查询指定App类型使用过的状态标签并去重。
     */
    List<String> getStatusLabelListByAppType(String appType);

    void updateAppStatus(AppStatusVo appStatusVo);

    void updateAppSort(AppVo appVo);

    void updateAppStatusSort(AppStatusVo appStatusVo);

    void saveAppConfig(AppVo appVo);

    void updateAppStatusRelConfig(AppStatusRelVo appStatusRelVo);

    void resetAppStatusIsStart(Long appId);

    void updateAppStatusType(AppStatusVo appStatusVo);

    void updateAppIsActive(@Param("appId") Long appId, @Param("isActive") Integer isActive);

    void insertAppStatusRel(AppStatusRelVo appStatusRelVo);

    void insertApp(AppVo appVo);

    void insertAppStatus(AppStatusVo appStatusVo);

    void insertAppUserSetting(AppUserSettingVo appUserSettingVo);


    void deleteAppById(Long id);

    void deleteAppStatusRel(AppStatusRelVo appStatusRelVo);


    void deleteAppStatusById(Long id);


    /** 仅装载项目同步所需的应用信息，包括已停用应用。 */
    List<AppVo> listSyncApps(Long projectId);

    /** 统计模板外状态上的工作项，不修改其状态。 */
    int countSyncStatusIssues(@Param("appId") Long appId, @Param("statuses") List<Long> statuses);

    /** 每个受影响工作项只计一次，包含多选改为单选的情形。 */
    int countSyncOptionIssues(@Param("attr") AppAttrVo attr, @Param("removed") List<String> removed,
                              @Param("single") boolean single);

    /** 商业功能不可用时只检查是否有历史规则，不读取插件配置。 */
    boolean hasSyncEvents(Long appId);

    /** 只保留当前项目中仍然有效的资源默认值。 */
    boolean hasSyncResource(@Param("app") AppVo app, @Param("type") String type, @Param("value") String value);
}
