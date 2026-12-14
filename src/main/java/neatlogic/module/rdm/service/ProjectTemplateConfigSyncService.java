package neatlogic.module.rdm.service;

import com.alibaba.fastjson.JSONObject;
import neatlogic.framework.rdm.dto.AppVo;
import neatlogic.framework.rdm.dto.ProjectTemplateVo;

import java.util.List;

/** 模板同步的项目级、应用级配置处理。调用方在执行阶段负责项目锁和事务。 */
public interface ProjectTemplateConfigSyncService {
    /** 按项目一次加载应用、属性与状态，供商业事件按同一组引用进行重绑。 */
    List<AppVo> listApps(Long projectId);

    /** 预览、依赖检查、业务表准备和配置写入共用同一套合并规则。 */
    void process(ProjectTemplateVo template, Long projectId, JSONObject plan, String phase);
}
