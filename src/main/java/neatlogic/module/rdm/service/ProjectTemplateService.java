package neatlogic.module.rdm.service;

import neatlogic.framework.rdm.dto.AppVo;
import neatlogic.framework.rdm.dto.ProjectTemplateVo;
import neatlogic.framework.rdm.dto.ProjectVo;

import java.util.List;

/** 统一模板草稿、模板持久化和项目应用配置之间的转换。 */
public interface ProjectTemplateService {
    /** 读取模板并补齐历史配置的编辑字段。 */
    ProjectTemplateVo getTemplate(Long id);

    /** 保存模板前校验原始标识和流转引用。 */
    Long saveTemplate(ProjectTemplateVo template, boolean isNew);

    /** 从项目提取可复用配置，不改变项目原来的模板。 */
    void saveFromProject(ProjectVo project, String name);

    /** 锁定来源模板，写入项目及其应用，供调用方继续创建业务表。 */
    List<AppVo> createProject(ProjectVo project);

    /** 删除没有项目引用的模板。 */
    void deleteTemplate(Long id);
}
