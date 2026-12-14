package neatlogic.module.rdm.service;

/** 任务执行调度，数据库是队列的唯一事实来源。 */
public interface ProjectTemplateSyncTaskService {
    /** 在提交成功后启动，提交失败不启动。 */
    void dispatch(Long taskId);

    /** 服务重启或线程池繁忙时接管积压任务。 */
    void recover();
}
