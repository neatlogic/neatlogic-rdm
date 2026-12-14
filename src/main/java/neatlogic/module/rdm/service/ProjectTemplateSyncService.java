package neatlogic.module.rdm.service;

import com.alibaba.fastjson.JSONObject;

/** 模板同步管理入口，任务内部数据不直接返回页面。 */
public interface ProjectTemplateSyncService {
    /** 查询模板关联项目。 */
    JSONObject projectSearch(JSONObject input);

    /** 预览项目配置差异。 */
    JSONObject preview(JSONObject input);

    /** 检查项目配置同步依赖。 */
    JSONObject check(JSONObject input);

    /** 提交项目模板同步。 */
    JSONObject submit(JSONObject input);

    /** 查询模板同步任务。 */
    JSONObject taskSearch(JSONObject input);

    /** 查询模板同步进度。 */
    JSONObject taskGet(JSONObject input);

    /** 查询项目同步变更。 */
    JSONObject taskDetailSearch(JSONObject input);

    /** 预览失败项目重试。 */
    JSONObject retryPreview(JSONObject input);
}
