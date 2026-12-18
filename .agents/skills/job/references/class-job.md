# 类任务

在具体类上加 `@Easy4jSchedule`，实现 `org.quartz.Job` 或继承 `AbstractEasy4jJob` 获取执行日志和指标。`name` 默认取类简单名。依赖注入由应用的 Spring Quartz 任务工厂负责，需在目标应用验证。

```java
import io.github.lbkones.schedule.AbstractEasy4jJob;
import io.github.lbkones.schedule.Easy4jSchedule;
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

手动验证 `report.daily-report` 用 `Easy4jScheduler.startJob("daily-report", "report")`。JDBC 集群修改持久化配置后，重启并检查触发器是否刷新。
