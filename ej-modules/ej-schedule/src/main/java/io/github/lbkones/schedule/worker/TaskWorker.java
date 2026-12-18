package io.github.lbkones.schedule.worker;

import io.github.lbkones.base.properties.ScheduleProperties;
import io.github.lbkones.schedule.ScheduleConstants;
import io.github.lbkones.schedule.handler.HandlerCatalog;
import io.github.lbkones.schedule.handler.TaskContext;
import io.github.lbkones.schedule.history.ExecutionTrace;
import io.github.lbkones.schedule.history.JobExecutionDetail;
import io.github.lbkones.schedule.history.JobHistory;
import io.github.lbkones.schedule.rpc.TaskRpc;
import io.github.lbkones.registry.Registry;
import io.github.lbkones.registry.RegistryNode;
import io.github.lbkones.rpc.utils.Host;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.time.SystemClock;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.SmartInitializingSingleton;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.LongAdder;

/**
 * 只负责接收和执行已分发的任务。每个容器独占工作池和心跳线程，
 * 注销后等待运行中的任务退出，再由容器关闭异步回传和 RPC 连接。
 */
@Slf4j
public final class TaskWorker implements SmartInitializingSingleton, AutoCloseable {
    /*
     * 执行线程按需创建，长时间空闲时允许全部回收。停机时只给已接收任务有限的收尾时间。
     */
    private static final int NO_CORE_THREADS = 0;
    private static final long IDLE_TIMEOUT_SECONDS = 60L;
    private static final long SHUTDOWN_TIMEOUT_SECONDS = 5L;
    private static final String WORKER_THREAD_PREFIX = "easy4j-task-worker-";
    private static final String HEARTBEAT_THREAD_PREFIX = "easy4j-task-heartbeat-";

    private final ScheduleProperties options;
    private final HandlerCatalog handlers;
    private final JobHistory history;
    private final TaskRpc rpc;
    private final Registry registry;
    private final ThreadPoolExecutor executor;
    private final ScheduledExecutorService heartbeat;
    private final Set<String> active = ConcurrentHashMap.newKeySet();
    private final LongAdder failed = new LongAdder();
    private final LongAdder completed = new LongAdder();
    private Host host;
    private volatile String nodeId;
    private volatile boolean closed;

    /**
     * 创建独立执行池。采用直接移交方式，超过节点容量时明确拒绝，不在 RPC 线程运行任务。
     *
     * @param options 当前工作节点的设置
     * @param handlers 当前容器的处理器目录
     * @param history 异步回传队列
     * @param rpc 调度专用通信端点
     * @param registry 当前进程独占的注册客户端
     */
    public TaskWorker(ScheduleProperties options, HandlerCatalog handlers, JobHistory history,
                      TaskRpc rpc, Registry registry) {
        this.options = options;
        this.handlers = handlers;
        this.history = history;
        this.rpc = rpc;
        this.registry = registry;
        executor = Easy4jThreads.newThreadPool(NO_CORE_THREADS, options.getWorkerThreads(),
                IDLE_TIMEOUT_SECONDS, TimeUnit.SECONDS,
                new SynchronousQueue<>(), Easy4jThreads.threadFactory(WORKER_THREAD_PREFIX, true),
                new ThreadPoolExecutor.AbortPolicy());
        heartbeat = Easy4jThreads.newSingleThreadScheduledExecutor(HEARTBEAT_THREAD_PREFIX, true);
    }

    /**
     * 容器就绪后先开放 RPC 端口，再公布所有处理器。首次注册失败时让应用启动失败，
     * 后续短暂故障只记录告警，避免一次异常终止定时心跳。
     *
     * @throws IllegalStateException 未发现处理器或注册中心不可用
     */
    @Override
    public void afterSingletonsInstantiated() {
        if (handlers.names().isEmpty()) {
            throw new IllegalStateException("调度 Worker 未扫描到 @Easy4jTaskHandler，请检查 @EnableEasy4jSchedule");
        }
        registry.start();
        host = rpc.bind(this::accept);
        nodeId = StrUtil.blankToDefault(options.getNodeId(), host.getAddress());
        publish();
        long period = options.getHeartbeatMillis();
        heartbeat.scheduleWithFixedDelay(() -> {
            try {
                publish();
            } catch (RuntimeException failure) {
                log.warn("调度 Worker {} 心跳失败，下个周期重试", nodeId, failure);
            }
        }, period, period, TimeUnit.MILLISECONDS);
        log.info("[Easy4j Schedule] WORKER 已启动，节点={} 地址={} 注册中心={} 命名空间={} 并发={} 处理器={}",
                nodeId, host, registry.getClass().getSimpleName(), options.getNamespace(),
                options.getWorkerThreads(), handlers.names());
    }

    /**
     * 用同一节点快照原子发布处理器名称、容量、累计完成量和当前执行量。
     */
    private void publish() {
        registry.heartbeat(new RegistryNode(nodeId, host.getIp(), host.getPort(), handlers.names(),
                Map.of(ScheduleConstants.META_CAPACITY, Integer.toString(options.getWorkerThreads()),
                        ScheduleConstants.META_ACTIVE, Integer.toString(active.size()),
                        ScheduleConstants.META_COMPLETED, Long.toString(completed.sum()),
                        ScheduleConstants.META_FAILED, Long.toString(failed.sum()),
                        ScheduleConstants.META_SHARDING, Boolean.TRUE.toString(),
                        ScheduleConstants.META_SESSION, rpc.session())));
    }

    /**
     * 校验节点会话和业务名。已在执行的同一流水只确认一次，不重复提交。
     *
     * @param session 从注册中心获得的节点会话
     * @param event 由中心生成的执行事件
     * @return 成功受理返回真，关闭、凭据不匹配、处理器缺失或满载时返回假
     */
    private boolean accept(String session, JobExecutionDetail event) {
        if (closed || nodeId == null || !rpc.session().equals(session) || event == null
                || !nodeId.equals(event.getWorkerId()) || StrUtil.isBlank(event.getExecutionId())
                || StrUtil.isBlank(event.getCenterAddress()) || handlers.find(event.getHandler()) == null) {
            return false;
        }
        if (!active.add(event.getExecutionId())) {
            return true;
        }
        event.setReceivedAt(SystemClock.now());
        try {
            executor.execute(() -> execute(event));
            return true;
        } catch (RejectedExecutionException busy) {
            active.remove(event.getExecutionId());
            return false;
        }
    }

    /**
     * 在工作池中执行一次处理器。接收和结束快照通过队列回传，分片终态遇到队列满载时
     * 由当前线程同步上报，避免因回传积压长期占用中心的等待额度。
     *
     * @param event 此工作线程独占的执行快照
     */
    private void execute(JobExecutionDetail event) {
        ExecutionTrace trace = new ExecutionTrace(event, history);
        Throwable failure = null;
        try {
            handlers.find(event.getHandler()).execute(new TaskContext(event));
        } catch (Throwable error) {
            failure = error;
            failed.increment();
            log.warn("调度 Worker 执行失败，流水={} 处理器={}", event.getExecutionId(), event.getHandler(), error);
            if (error instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            if (error instanceof Error fatal) {
                throw fatal;
            }
        } finally {
            active.remove(event.getExecutionId());
            completed.increment();
            trace.finish(failure);
        }
    }

    /**
     * 停止接受任务和续租，先下线节点，再给运行中的任务最多五秒完成回传入队。
     * 注册组件和 RPC 传输各自提供 JVM 停机钩子。
     */
    @Override
    public void close() {
        closed = true;
        heartbeat.shutdownNow();
        executor.shutdown();
        try {
            registry.close();
            if (!executor.awaitTermination(SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException interrupted) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
