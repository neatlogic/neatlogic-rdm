package neatlogic.module.rdm.service;

import com.alibaba.fastjson.JSONObject;
import neatlogic.framework.rdm.dto.ProjectTemplateVo;

/** 在预览、提交及后台执行时均以项目现状生成计划。 */
public interface ProjectTemplateSyncPlanService {
    /** 校验关联及开关，锁定模式仅用于单项目事务。 */
    JSONObject inspect(ProjectTemplateVo template, JSONObject input, JSONObject ids, String phase, boolean lock);

    /** 只准备选中配置需要的业务表及字段。 */
    void prepare(ProjectTemplateVo template, JSONObject plan);

    /** 在锁定的项目中提交最终配置。 */
    void apply(ProjectTemplateVo template, JSONObject plan);
}
