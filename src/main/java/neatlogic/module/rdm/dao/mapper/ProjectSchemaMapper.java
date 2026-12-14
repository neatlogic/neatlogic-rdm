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

import neatlogic.framework.rdm.dto.AppAttrVo;
import org.apache.ibatis.annotations.Param;

public interface ProjectSchemaMapper {
    int checkTableIsExists(@Param("schemaName") String schemaName, @Param("tableName") String tableName);

    /** 将重试时已建的列与拟写入的属性类型核对。 */
    String getSyncColumnType(@Param("schemaName") String schemaName, @Param("appId") Long appId, @Param("attrId") Long attrId);

    int checkTableHasData(String tableName);

    int checkSchemaIsExists(String databaseName);

    void insertAppTableAttr(@Param("tableName") String tableName, @Param("appAttrVo") AppAttrVo appAttrVo);

    void insertAppTable(@Param("tableName") String tableName);

    void deleteAppTable(@Param("tableName") String tableName);

    /** 检查当前租户的应用表是否存在该属性对应的函数索引。 */
    boolean hasAppAttrIndex(@Param("schemaName") String schemaName, @Param("appId") Long appId, @Param("attrId") Long attrId);

    /** 删除属性列，有函数索引时在同一条语句中一并删除。 */
    void deleteAppTableAttr(@Param("tableName") String tableName, @Param("appAttrVo") AppAttrVo appAttrVo,
                            @Param("dropIndex") boolean dropIndex);
}
