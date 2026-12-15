# 类任务

把 `@Easy4jSchedule` 放在具体任务类上。任务类实现 `org.quartz.Job`，或继承 `AbstractEasy4jJob` 使用 Easy4j 的执行日志和指标。省略 `name` 时使用类的简单名称。依赖由应用的 Spring Quartz 任务工厂注入，按目标应用的任务工厂验证实际注入行为。

```java
import easy4j.infra.schedule.AbstractEasy4jJob;
import easy4j.infra.schedule.Easy4jSchedule;
import org.quartz.JobExecutionContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 展示一个有独立任务键和时区的日报任务，业务入口由 Quartz 调度。
 */
@Easy4jSchedule(name = "daily-report", group = "report", cron = "0 0 8 * * ?",
        timeZone = "Asia/Shanghai", allowConcurrent = false)
public class DailyReportJob extends AbstractEasy4jJob {
    private static final Logger LOG = LoggerFactory.getLogger(DailyReportJob.class);

    /**
     * 执行一次日报任务。示例记录计划触发时间供启动验证。
     *
     * @param context Quartz 提供的本次触发上下文
     */
    @Override
    public void executeJob(JobExecutionContext context) {
        LOG.info("执行日报任务，计划时间 {}", context.getScheduledFireTime());
    }
}
```

该任务的 `JobKey` 是 `report.daily-report`。应用可用 `Easy4jScheduler.startJob("daily-report", "report")` 验证手动执行。JDBC 集群中，修改持久化配置后用默认的启动刷新检查触发器规则是否更新。
