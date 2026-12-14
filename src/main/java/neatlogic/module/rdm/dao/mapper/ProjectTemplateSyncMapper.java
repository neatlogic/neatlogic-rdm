package neatlogic.module.rdm.dao.mapper;

import com.alibaba.fastjson.JSONObject;
import org.apache.ibatis.annotations.Param;
import java.util.List;

/** 租户库任务队列。业务写入和成功标记共用项目事务。 */
public interface ProjectTemplateSyncMapper {
    int countProjects(JSONObject query);
    List<JSONObject> projects(JSONObject query);
    JSONObject project(@Param("templateId") Long templateId, @Param("projectId") Long projectId, @Param("lock") boolean lock);
    List<Long> lockApps(Long projectId);
    Long active(Long templateId);
    void addTask(JSONObject task);
    void addProject(JSONObject project);
    int countTasks(Long templateId);
    List<JSONObject> tasks(JSONObject query);
    JSONObject task(Long taskId);
    List<JSONObject> progress(Long taskId);
    List<JSONObject> failures(Long taskId);
    void addDetail(JSONObject item);
    int countDetails(JSONObject query);
    List<JSONObject> details(JSONObject query);
    List<Long> pending();
    int claim(JSONObject lease);
    JSONObject owned(JSONObject lease);
    JSONObject next(JSONObject lease);
    int startProject(JSONObject lease);
    int finishProject(JSONObject result);
    int finishStep(JSONObject result);
}
