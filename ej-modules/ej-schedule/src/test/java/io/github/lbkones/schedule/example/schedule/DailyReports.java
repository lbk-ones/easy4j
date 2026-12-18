package io.github.lbkones.schedule.example.schedule;

import io.github.lbkones.schedule.Easy4jSchedule;
import io.github.lbkones.schedule.Easy4jScheduler;
import io.github.lbkones.schedule.JobInfo;
import io.github.lbkones.schedule.history.JobLog;
import io.github.lbkones.pure.text.StrUtil;
import org.quartz.JobDataMap;
import org.quartz.JobExecutionContext;
import org.quartz.SchedulerException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 中心每天生成一批分区报表。父任务只负责拆分和提交，子任务由分发中心独立选址。
 */
@Component
@ConditionalOnProperty(name = "easy4j.schedule.role", havingValue = "CENTER", matchIfMissing = true)
public class DailyReports {
    private static final List<String> REGIONS = List.of("east", "west");
    public static final String GROUP = "report-batch";
    public static final String CHILD_GROUP = "report-region";
    private final Easy4jScheduler scheduler;

    /**
     * 仅在中心注入调度 API。
     *
     * @param scheduler 已管理当前父任务的调度器
     */
    public DailyReports(Easy4jScheduler scheduler) {
        this.scheduler = scheduler;
    }

    /**
     * 使用本次触发的业务日期，未传参时采用计划触发当天。每个分区独立创建参数，
     * 避免把父任务的路由数据传给子任务，或让后一次循环污染前一个任务。
     *
     * @param context 中心本次触发的上下文，可通过控制台指定 date 补跑
     * @throws SchedulerException 调度存储无法创建子任务，已提交的任务继续执行
     */
    @Easy4jSchedule(name = "Daily", group = GROUP, cron = "0 0 8 * * ?",
            dispatch = false, allowConcurrent = false)
    public void split(JobExecutionContext context) throws SchedulerException {
        String batch = context.getFireInstanceId();
        String date = context.getMergedJobDataMap().getString(ReportHandler.DATE);
        if (StrUtil.isBlank(date)) {
            date = context.getScheduledFireTime().toInstant().atZone(ReportHandler.ZONE).toLocalDate().toString();
        }
        for (String region : REGIONS) {
            var params = new JobDataMap();
            params.put(ReportHandler.BATCH, batch);
            params.put(ReportHandler.DATE, date);
            params.put(ReportHandler.REGION, region);
            String name = batch + "-" + region;
            scheduler.scheduleTempJob(new JobInfo()
                    .setJobGroup(CHILD_GROUP)
                    .setJobName(name)
                    .setHandler(ReportHandler.NAME)
                    .setDispatch(true)
                    .setWorkerOnly(true)
                    .setJobDataMap(params));
            JobLog.log("已提交分区 " + name);
        }
    }
}
