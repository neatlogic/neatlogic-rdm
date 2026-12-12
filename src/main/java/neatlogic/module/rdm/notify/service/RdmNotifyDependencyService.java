package neatlogic.module.rdm.notify.service;

import neatlogic.framework.rdm.dto.AppVo;
import neatlogic.framework.rdm.dto.ProjectTemplateVo;
import neatlogic.framework.rdm.dto.ProjectVo;

import java.util.List;

/** 维护模板及其新建项目对自定义通知策略的引用。 */
public interface RdmNotifyDependencyService {
    /** 整体保存时重建模板两层通知引用，移除不再使用的策略。 */
    void saveTemplate(ProjectTemplateVo template);

    /** 删除模板时解除其全部通知引用。 */
    void deleteTemplate(ProjectTemplateVo template);

    /** 新建项目后使用项目和应用各自的 ID 登记独立引用。 */
    void createProject(ProjectVo project, List<AppVo> apps);
}
