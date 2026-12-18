package io.github.lbkones.bootstarter.example.schedule;

import io.github.lbkones.schedule.Easy4jSchedule;
import org.quartz.JobExecutionContext;
import org.quartz.JobKey;
import org.springframework.stereotype.Component;

import java.util.concurrent.LinkedBlockingQueue;

/**
 * 收集当前容器中类任务和方法任务的回执，队列随容器销毁。
 */
@Component
public class Reports {
    final LinkedBlockingQueue<JobKey> completed = new LinkedBlockingQueue<>();

    /**
     * 首次执行后推迟下一次触发，避免在验证类任务时再次入队。
     *
     * @param context 调度器分配的本次执行上下文
     */
    @Easy4jSchedule(name = "Cache", group = QuartzStartupTest.GROUP, fixedRate = 3_600_000, delay = 100,
            printLog = false)
    public void refresh(JobExecutionContext context) {
        completed.add(context.getJobDetail().getKey());
    }
}
