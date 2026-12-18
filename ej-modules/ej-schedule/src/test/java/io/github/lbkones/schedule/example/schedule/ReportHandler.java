package io.github.lbkones.schedule.example.schedule;

import io.github.lbkones.schedule.Easy4jTaskHandler;
import io.github.lbkones.schedule.handler.TaskContext;
import io.github.lbkones.schedule.history.JobLog;
import io.github.lbkones.pure.text.StrUtil;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * 三类来源共用具名处理器。由调度扫描器注册为 Spring 单例，所有业务参数均为调用局部变量。
 * Worker 与中心访问同一业务库，注册中心可以独立部署。
 */
public class ReportHandler {
    public static final String NAME = "report.generate";
    public static final String PLAN_ID = "planId";
    public static final String MODE = "runMode";
    public static final String DATE = "date";
    public static final String REGION = "region";
    public static final String BATCH = "batchId";
    static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private final ReportPlanMapper plans;
    private final ReportOutputMapper output;

    /**
     * 使用应用提供的同库 Mapper，调度端不持有业务连接。
     *
     * @param plans 业务计划
     * @param output 报表产物
     */
    public ReportHandler(ReportPlanMapper plans, ReportOutputMapper output) {
        this.plans = plans;
        this.output = output;
    }

    /**
     * 生成区域报表。先条件更新锁定 ONCE 行，再写产物，任一步失败都回滚。
     * 即使中心没有收到回调，下次启动也能使用业务库里的提交结果判断是否跳过。
     *
     * @param task 本次任务的 JSON 参数快照和执行流水
     * @throws RuntimeException 日期格式不正确或业务写入失败
     */
    @Easy4jTaskHandler(NAME)
    @Transactional(rollbackFor = Exception.class)
    public void generate(TaskContext task) {
        var params = task.getParameters();
        Object rawId = params.get(PLAN_ID);
        Long id = rawId == null ? null : Long.valueOf(rawId.toString());
        if (ReportPlan.ONCE.equals(params.get(MODE)) && !plans.claimOnce(id, task.getExecutionId())) {
            JobLog.log("跳过已完成或已撤销的计划 " + id);
            return;
        }
        String date = (String) params.get(DATE);
        LocalDate day = StrUtil.isBlank(date)
                ? Instant.ofEpochMilli(task.getStartedAt()).atZone(ZONE).toLocalDate()
                : LocalDate.parse(date);
        var report = ReportOutput.builder()
                .executionId(task.getExecutionId())
                .planId(id)
                .batchId((String) params.get(BATCH))
                .region((String) params.get(REGION))
                .businessDate(day.toString()).build();
        output.save(report);
        JobLog.log("已生成报表 " + report.getRegion() + " " + day);
    }
}
