# 方法级任务

在普通应用类型的方法上声明 `@Easy4jSchedule`。方法任务需要填写 `name`，方法必须接收唯一一个 `org.quartz.JobExecutionContext` 参数。需要业务依赖时，将所在类纳入 Spring 容器。将类任务和方法任务分别声明在不同类型上，扫描器会优先识别类注解。

```java
import easy4j.infra.schedule.Easy4jSchedule;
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

实际任务名按 `类简单名_方法名` 直接拼接注解 `name`，本例为 `ReportRefreshTasks_refreshcache`，分组为 `report`。查任务、手动触发和配置中心覆盖都使用实际名称。`printLog = false` 控制框架执行日志，应用直接写出的日志由自己的日志配置控制。

方法抛出的异常会传给 Quartz。普通任务需要 Quartz 立即重试或取消触发时，可抛出带相应指令的 `JobExecutionException`。配置多分片时，立即重试会被抑制，以免重放已成功的分片，参见[分片调度与单片补跑](../SKILL.md#分片调度与单片补跑)。共享 Spring Bean 的方法可能被多次执行，按任务的并发策略管理可变状态和副作用。

控制台取消运行中的方法任务时，框架向该次调用的 Quartz 工作线程发送中断。长时间运行的循环应检查 `Thread.currentThread().isInterrupted()`。阻塞调用抛出 `InterruptedException` 时，按业务要求释放资源并结束本次执行。
