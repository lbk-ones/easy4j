package {{package}}.job;

import easy4j.infra.schedule.Easy4jSchedule;
import easy4j.infra.schedule.Easy4jTaskHandler;
import easy4j.infra.schedule.history.JobLog;
import lombok.extern.slf4j.Slf4j;
import org.quartz.JobExecutionContext;
import org.springframework.stereotype.Component;

/**
 * 演示中心本机调度和可按名称注册的工作节点处理器。
 * 组件无共享可变状态，处理器可以同时服务多个独立的触发实例。
 */
@Slf4j
@Component
public class HeartbeatJob {

    /**
     * 启动后延时五秒首次执行，之后每分钟执行一次。
     * 默认在中心调用下方业务方法，开启分发后由 Worker 按名称调用该处理器。
     *
     * @param context Quartz 为当前触发提供的执行上下文
     */
    @Easy4jSchedule(name = "heartbeat", fixedRate = 60_000, delay = 5_000, handler = "sample.heartbeat")
    public void schedule(JobExecutionContext context) {
        log.debug("本机触发任务 {}", context.getJobDetail().getKey());
        heartbeat();
    }

    /**
     * 记录心跳。启用执行历史后，可从控制台的本次任务详情中查阅绑定的业务日志。
     */
    @Easy4jTaskHandler("sample.heartbeat")
    public void heartbeat() {
        log.info("定时任务心跳已执行");
        JobLog.log("定时任务心跳已执行");
    }
}
