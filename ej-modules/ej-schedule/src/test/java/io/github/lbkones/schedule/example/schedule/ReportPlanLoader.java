package io.github.lbkones.schedule.example.schedule;

import io.github.lbkones.schedule.Easy4jScheduler;
import io.github.lbkones.schedule.JobInfo;
import freemarker.template.utility.UnrecognizedTimeZoneException;
import io.github.lbkones.pure.text.StrUtil;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.quartz.CronTrigger;
import org.quartz.JobDataMap;
import org.quartz.JobKey;
import org.quartz.SchedulerException;
import org.quartz.TriggerKey;
import org.quartz.impl.matchers.GroupMatcher;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.HashSet;

/**
 * 单中心启动时逐页读取业务计划。ONCE 是否完成以业务事务为准，CRON 的任务键在重启时保持稳定。
 * Worker 不构建此组件，也不需要中心的调度 API。
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "easy4j.schedule.role", havingValue = "CENTER", matchIfMissing = true)
public class ReportPlanLoader {
    public static final String GROUP = "report-plan";
    private static final int PAGE_SIZE = 200;
    private final ReportPlanMapper plans;
    private final Easy4jScheduler scheduler;

    /**
     * 使用当前应用的业务计划表及中心调度 API。
     *
     * @param plans 业务计划表的 Mapper
     * @param scheduler 当前中心的调度器
     */
    public ReportPlanLoader(ReportPlanMapper plans, Easy4jScheduler scheduler) {
        this.plans = plans;
        this.scheduler = scheduler;
    }

    /**
     * 依赖就绪后，在中心的容器刷新事件启动 Quartz 前加载。此组件独占 report-plan 分组。
     * 仅缓存上次启动留下的键，业务数据逐页读取。整表读取成功后再清理撤销、无效或已完成的计划。
     * 数据库或调度存储故障直接中止启动，防止部分加载后触发旧任务。
     *
     * @throws SchedulerException 调度存储不可用
     * @throws UnrecognizedTimeZoneException 默认时区无效
     */
    @PostConstruct
    public void load() throws SchedulerException, UnrecognizedTimeZoneException {
        var engine = scheduler.getScheduler();
        if (engine.isStarted() && !engine.isInStandbyMode()) {
            throw new IllegalStateException("请在调度器启动前加载报表计划");
        }
        var previous = new HashSet<>(engine.getJobKeys(GroupMatcher.jobGroupEquals(GROUP)));
        Long cursor = null;
        while (true) {
            var rows = plans.nextBatch(cursor, PAGE_SIZE);
            for (ReportPlan row : rows) {
                cursor = row.getPlanId();
                JobKey key = JobKey.jobKey(cursor.toString(), GROUP);
                try {
                    register(row, key, previous.contains(key));
                    previous.remove(key);
                } catch (IllegalArgumentException invalid) {
                    log.warn("跳过不合法的报表计划，主键={}", cursor, invalid);
                }
            }
            if (rows.size() < PAGE_SIZE) {
                break;
            }
        }
        for (JobKey stale : previous) {
            scheduler.deleteJob(stale);
        }
    }

    /**
     * 一条有效行对应一个独立的任务键。只传业务字段，避免把实体及数据库连接交给 Quartz 序列化。
     *
     * @param row 数据库中的未完成计划，主键和区域不能为空
     * @param key 分组固定、名称取计划主键的任务键
     * @param existing 本键是否已在当前调度器中存在
     * @throws SchedulerException 调度器无法注册任务
     * @throws UnrecognizedTimeZoneException 默认时区无效
     * @throws IllegalArgumentException 类型、区域或 Cron 表达式非法
     */
    private void register(ReportPlan row, JobKey key, boolean existing)
            throws SchedulerException, UnrecognizedTimeZoneException {
        String mode = row.getRunMode();
        if (StrUtil.isBlank(row.getRegion())) {
            throw new IllegalArgumentException("区域不能为空");
        }
        boolean once = ReportPlan.ONCE.equals(mode);
        if (!once && (!ReportPlan.CRON.equals(mode) || !scheduler.isValidCronExpression(row.getCronExpression()))) {
            throw new IllegalArgumentException("计划类型或 Cron 表达式无效");
        }
        var data = new JobDataMap();
        data.put(ReportHandler.PLAN_ID, key.getName());
        data.put(ReportHandler.MODE, mode);
        data.put(ReportHandler.REGION, row.getRegion());
        if (StrUtil.isNotBlank(row.getBusinessDate())) {
            data.put(ReportHandler.DATE, row.getBusinessDate());
        }
        JobInfo job = new JobInfo()
                .setJobGroup(key.getGroup())
                .setJobName(key.getName())
                .setHandler(ReportHandler.NAME)
                .setDispatch(true)
                .setWorkerOnly(true)
                .setJobDataMap(data);
        /*
         * 重新提交未完成的 ONCE，使用本次读取的参数及新的等待期限。周期任务同键覆盖。
         * 从一次性切到 Cron 要先清除原触发器，避免 JDBC 存储跨触发器类型更新。
         */
        var triggerKey = TriggerKey.triggerKey(key.getName(), key.getGroup());
        if (existing && (once || !(scheduler.getScheduler().getTrigger(triggerKey) instanceof CronTrigger))) {
            scheduler.deleteJob(key);
        }
        if (once) {
            scheduler.scheduleTempJob(job);
        } else {
            scheduler.scheduleJob(job.setCronTab(row.getCronExpression()));
        }
    }
}
