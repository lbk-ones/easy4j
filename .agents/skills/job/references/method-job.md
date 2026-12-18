# 方法级任务

方法加 `@Easy4jSchedule`，必填 `name`，只接收一个 `org.quartz.JobExecutionContext`。有依赖时由 Spring 管理所在类。扫描器优先识别类注解，类任务和方法任务应分开声明。

```java
import io.github.lbkones.schedule.Easy4jSchedule;
import org.quartz.JobExecutionContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 展示以 Spring 组件方法为执行入口的定时任务。
 */
@Component
public class ReportRefreshTasks {
    private static final Logger LOG = LoggerFactory.getLogger(ReportRefreshTasks.class);

    /**
     * 由 Quartz 以固定间隔触发，示例记录本次计划时间。
     *
     * @param context Quartz 提供的本次触发上下文
     */
    @Easy4jSchedule(name = "cache", group = "report", fixedRate = 30_000,
            printLog = false, allowConcurrent = false)
    public void refresh(JobExecutionContext context) {
        LOG.info("刷新报表缓存，计划时间 {}", context.getScheduledFireTime());
    }
}
```

- **任务名**在 `类简单名_方法名` 后直接追加注解的 `name`，本例用 `report.ReportRefreshTasks_refreshcache` 查询、触发和覆盖配置。`printLog=false` 只关闭框架执行日志。
- **失败**时异常传给 Quartz。普通任务可抛出 `JobExecutionException` 指示立即重试或取消触发。[多分片](sharding.md#分片调度与单片补跑)会抑制整批立即重试。共享 Bean 按并发策略保护可变状态和副作用。
- **取消**时控制台中断本次 Quartz 工作线程。长循环检查 `Thread.currentThread().isInterrupted()`，捕获 `InterruptedException` 后释放资源并退出。
