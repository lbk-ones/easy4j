package io.github.lbkones.schedule.history;

import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.schedule.ScheduleJobProcessor;
import io.github.lbkones.schedule.ScheduleConstants;
import io.github.lbkones.schedule.RoutingJob;
import io.github.lbkones.pure.time.SystemClock;
import lombok.extern.slf4j.Slf4j;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.quartz.listeners.JobListenerSupport;

import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * 绑定本次触发的日志和单调时钟。中心、Worker 与直接注册的普通 Quartz 任务共用同一套结束规则。
 * 每个实例只在所属执行线程中使用，结束后释放线程本地日志。
 */
@Slf4j
public final class ExecutionTrace {
    private static final String EMPTY_PARAMETERS = "{}";

    private final JobExecutionDetail detail;
    private final JobHistory history;
    private final JobLog.Scope scope;
    private final long started;

    /**
     * 在业务调用前投递开始快照。远端需要保留在 RPC 入口记录的实际接收时间。
     *
     * @param detail 当前执行线程独占的流水
     * @param history 所属角色的异步写入器
     */
    public ExecutionTrace(JobExecutionDetail detail, JobHistory history) {
        this.detail = detail;
        this.history = history;
        if (detail.getReceivedAt() == null) {
            detail.setReceivedAt(SystemClock.now());
        }
        history.submit(detail);
        scope = JobLog.open();
        started = SystemClock.nanoTime();
    }

    /**
     * 生成新的执行流水，手工触发参数取自合并后的数据，排除框架内部路由键。
     *
     * @param context 由 Quartz 分配的本次触发上下文
     * @param handler 本次实际使用的业务名称
     * @param remote 是否要求参数可序列化以交给处理器执行
     * @return 准备投递的开始事件，处理器参数不可序列化时携带错误说明和空参数
     */
    public static JobExecutionDetail event(JobExecutionContext context, String handler, boolean remote) {
        long now = SystemClock.now();
        var parameters = new LinkedHashMap<>(context.getMergedJobDataMap());
        ScheduleJobProcessor.MANAGED_JOB_DATA_KEYS.forEach(parameters::remove);
        parameters.remove(ScheduleConstants.DELAY);
        String json;
        try {
            json = JacksonUtil.toJsonContainNull(parameters);
        } catch (RuntimeException failure) {
            log.warn("任务 {} 的参数无法序列化", context.getJobDetail().getKey());
            json = remote ? null : EMPTY_PARAMETERS;
        }
        return JobExecutionDetail.builder()
                .executionId(UUID.randomUUID().toString())
                .jobId(context.getJobDetail().getKey().toString())
                .handler(handler)
                .startedAt(now)
                .status(JobExecutionDetail.RUNNING)
                .executionLog(json == null ? "无法序列化任务分发参数" : null)
                .parameters(json)
                .build();
    }

    /**
     * 在业务线程退出前捕获日志和实际耗时。明细写入失败不改变业务异常及 Quartz 重试指令。
     *
     * @param failure 执行失败的异常，成功时为空
     */
    public void finish(Throwable failure) {
        try (scope) {
            detail.setFinishedAt(SystemClock.now());
            detail.setDurationMs(TimeUnit.NANOSECONDS.toMillis(SystemClock.nanoTime() - started));
            detail.setStatus(failure == null ? JobExecutionDetail.SUCCESS : JobExecutionDetail.FAILED);
            if (failure != null) {
                JobLog.log(failure.toString());
            }
            detail.setExecutionLog(scope.content());
            history.submit(detail);
        }
    }

    /**
     * 记录通过原生 API 注册的本机任务，已由分发中心管理的任务自行创建流水。
     * 重试每次建立新流水，执行状态保存在本次上下文，不写回持久任务参数。
     */
    public static final class LocalListener extends JobListenerSupport {
        private final JobHistory history;

        /**
         * 绑定所属中心的历史写入器。
         *
         * @param history 中心写入器
         */
        public LocalListener(JobHistory history) {
            this.history = history;
        }

        /**
         * 使用稳定标识避免重复装配。
         *
         * @return Quartz 监听器名称
         */
        @Override
        public String getName() {
            return ExecutionTrace.class.getName();
        }

        /**
         * 仅为普通本机任务创建日志作用域和开始记录。
         *
         * @param context 即将执行的触发上下文
         */
        @Override
        public void jobToBeExecuted(JobExecutionContext context) {
            if (!(context.getJobInstance() instanceof RoutingJob)) {
                String name = context.getJobDetail().getKey().getName();
                context.put(getName(), new ExecutionTrace(event(context, name, false), history));
            }
        }

        /**
         * 本地调用结束后释放日志作用域并记录异常结果。
         *
         * @param context 已结束的触发上下文
         * @param failure 任务执行失败，成功时为空
         */
        @Override
        public void jobWasExecuted(JobExecutionContext context, JobExecutionException failure) {
            if (context.get(getName()) instanceof ExecutionTrace trace) {
                trace.finish(failure);
            }
        }
    }
}
