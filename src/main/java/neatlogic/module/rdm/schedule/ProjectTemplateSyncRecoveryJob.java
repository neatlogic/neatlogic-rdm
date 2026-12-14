package neatlogic.module.rdm.schedule;

import neatlogic.framework.asynchronization.threadlocal.TenantContext;
import neatlogic.framework.scheduler.core.JobBase;
import neatlogic.framework.scheduler.dto.JobObject;
import neatlogic.framework.scheduler.enums.JobLoadTriggerType;
import neatlogic.framework.util.$;
import neatlogic.module.rdm.service.ProjectTemplateSyncTaskService;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.JobExecutionContext;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;

/** 每分钟仅扫描已提交但未领取或失去心跳的任务，不发起新的模板同步。 */
@Component
@DisallowConcurrentExecution
public class ProjectTemplateSyncRecoveryJob extends JobBase {
    @Resource
    private ProjectTemplateSyncTaskService tasks;

    @Override
    public String getName() {
        return $.t("rdmsync.job");
    }

    @Override
    public String getGroupName() {
        return TenantContext.get().getTenantUuid() + "-RDM-TEMPLATE-SYNC";
    }

    @Override
    public Boolean isMyHealthy(JobObject jobObject) {
        return true;
    }

    @Override
    public void reloadJob(JobObject job, JobLoadTriggerType trigger) {
        TenantContext.get().switchTenant(job.getTenantUuid());
        schedulerManager.loadJob(new JobObject.Builder(getGroupName(), getGroupName(), getClassName(), job.getTenantUuid())
                .withCron("0 * * * * ?").withCronMisfireDoNothing().build(), trigger);
    }

    @Override
    public void initJob(String tenantUuid) {
        TenantContext.get().switchTenant(tenantUuid);
        reloadJob(new JobObject.Builder(getGroupName(), getGroupName(), getClassName(), tenantUuid).build(),
                JobLoadTriggerType.SERVER_RESTART);
    }

    @Override
    public void executeInternal(JobExecutionContext context, JobObject job) {
        TenantContext.get().switchTenant(job.getTenantUuid());
        tasks.recover();
    }
}
