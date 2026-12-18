package io.github.lbkones.schedule;

import io.github.lbkones.schedule.dispatch.DispatchCenter;
import io.github.lbkones.schedule.handler.HandlerCatalog;
import io.github.lbkones.schedule.handler.TaskContext;
import io.github.lbkones.schedule.handler.TaskHandler;
import io.github.lbkones.pure.time.SystemClock;
import org.junit.jupiter.api.Test;
import org.quartz.JobBuilder;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.quartz.Scheduler;
import org.quartz.SchedulerContext;
import org.quartz.SimpleTrigger;
import org.quartz.Trigger;
import org.springframework.context.support.GenericApplicationContext;

import java.util.List;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 覆盖固定间隔初始化延时的调度约束、类处理器的唯一性及 Quartz 异常契约。
 */
class DispatchScheduleTest {

    /**
     * 单独延时缺少周期规则，应拒绝注册。
     */
    @Easy4jSchedule(delay = 50)
    static class OnlyDelay {
    }

    /**
     * Cron 触发器不得携带固定间隔任务的初始化延时。
     */
    @Easy4jSchedule(delay = 10, fixedRate = 30, cron = "0 0 0 * * ?")
    static class CronDelay {
    }

    /**
     * 初始化延时只影响第一次，其余触发间隔始终相同。
     */
    @Easy4jSchedule(delay = 150, fixedRate = 500)
    static class Repeated {
    }

    /**
     * 类级处理器使用稳定名称，测试时不访问任何共享资源。
     */
    @Easy4jTaskHandler("sync")
    static class Sync implements TaskHandler {
        /**
         * 仅验证实例和签名的注册。
         *
         * @param context 当前触发上下文
         */
        @Override
        public void execute(TaskContext context) {
        }
    }

    /**
     * 重复使用上面的名称，必须在启动时拒绝。
     */
    static class Duplicate {
        /**
         * 模拟同一名称的无参方法处理器。
         */
        @Easy4jTaskHandler("sync")
        public void sync() {
        }
    }

    /**
     * 构建与扫描器使用相同的触发器并计算两次后续触发时间，避免依赖线程休眠。
     */
    @Test
    void delaysOnlyTheFirstFixedRateFire() {
        long before = SystemClock.now();
        SimpleTrigger trigger = (SimpleTrigger) trigger(Repeated.class);
        long first = trigger.getStartTime().getTime();
        assertThat(first).isBetween(before + 150, SystemClock.now() + 150);
        var second = trigger.getFireTimeAfter(trigger.getStartTime());
        assertThat(second.getTime()).isEqualTo(first + 500);
        assertThat(trigger.getFireTimeAfter(second).getTime()).isEqualTo(first + 1000);
        assertThatIllegalArgumentException().isThrownBy(() -> trigger(OnlyDelay.class));
        assertThatIllegalArgumentException().isThrownBy(() -> trigger(CronDelay.class));
    }

    /**
     * 使用声明上的时间策略构造触发器。
     *
     * @param type 持有测试注解的类型
     * @return 按注解创建的触发器
     */
    private Trigger trigger(Class<?> type) {
        Easy4jSchedule schedule = type.getAnnotation(Easy4jSchedule.class);
        return ScheduleJobProcessor.getTrigger(type, "test", schedule,
                schedule.cron(), Function.identity(), null, type);
    }

    /**
     * 注册完成后只能按名称找到容器中的那个处理器，重复名称使整个目录构造失败。
     */
    @Test
    void rejectsDuplicateHandlerNames() {
        try (var context = new GenericApplicationContext()) {
            context.registerBean(Sync.class);
            context.registerBean(Duplicate.class);
            context.refresh();
            var handlers = new HandlerCatalog(context, List.of(Sync.class));
            assertThat(handlers.find("sync")).isSameAs(context.getBean(Sync.class));
            assertThatIllegalArgumentException().isThrownBy(() ->
                    new HandlerCatalog(context, List.of(Sync.class, Duplicate.class)));
        }
    }

    /**
     * 分发入口不应把带有立即重试指令的执行异常包装成普通调度器异常。
     *
     * @throws Exception 模拟 任务执行入口失败
     */
    @Test
    void keepsQuartzRefireInstructions() throws Exception {
        DispatchCenter center = mock(DispatchCenter.class);
        SchedulerContext values = new SchedulerContext();
        values.put(DispatchCenter.class.getName(), center);
        Scheduler scheduler = mock(Scheduler.class);
        when(scheduler.getContext()).thenReturn(values);
        var context = mock(JobExecutionContext.class);
        when(context.getScheduler()).thenReturn(scheduler);
        when(context.getJobDetail()).thenReturn(JobBuilder.newJob(RoutingJob.class).build());
        var refire = new JobExecutionException("重试", true);
        doThrow(refire).when(center).execute(any(), any());
        assertThatThrownBy(() -> new RoutingJob().execute(context)).isSameAs(refire);
    }
}
