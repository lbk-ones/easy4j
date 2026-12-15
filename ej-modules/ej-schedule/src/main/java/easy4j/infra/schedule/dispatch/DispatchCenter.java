package easy4j.infra.schedule.dispatch;

import easy4j.infra.base.properties.ScheduleProperties;
import easy4j.infra.schedule.ScheduleConstants;
import easy4j.infra.schedule.RoutingJob;
import easy4j.infra.rpc.exception.RpcNotSentException;
import easy4j.infra.schedule.handler.HandlerCatalog;
import easy4j.infra.schedule.handler.TaskContext;
import easy4j.infra.schedule.history.ExecutionTrace;
import easy4j.infra.schedule.history.JobExecutionDetail;
import easy4j.infra.schedule.history.JobHistory;
import easy4j.infra.schedule.rpc.TaskRpc;
import easy4j.infra.registry.Registry;
import easy4j.infra.registry.RegistryNode;
import io.github.lbkones.config.api.ConfigCenter;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.time.SystemClock;
import lombok.extern.slf4j.Slf4j;
import org.quartz.Job;
import org.quartz.JobDetail;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.quartz.JobKey;
import org.quartz.SchedulerException;
import org.quartz.Trigger;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 调度中心与执行端之间的唯一分发入口。每次触发读取一次路由快照，
 * 在注册中心已启用的同名节点间分配任务。并发任务只等受理，串行任务等到回调或超时。
 * 容器关闭时停止超时检查并释放本节点等待者，历史队列和传输由各自的 Bean 关闭。
 */
@Slf4j
public final class DispatchCenter implements AutoCloseable {
    private static final String DISPATCH_SUFFIX = ".dispatch";
    private static final String HANDLER_SUFFIX = ".handler";
    private static final String TIMEOUT_THREAD_PREFIX = "easy4j-dispatch-timeout-";
    /*
     * 超时扫描频率跟随任务时限，并限制极短或极长时限下的扫描开销和回收延迟。
     */
    private static final long MIN_TIMEOUT_SCAN_MILLIS = 100L;
    private static final long MAX_TIMEOUT_SCAN_MILLIS = 10_000L;

    private final ScheduleProperties options;
    private final HandlerCatalog handlers;
    private final JobHistory history;
    private final TaskRpc rpc;
    private final Registry registry;
    private final ConfigCenter config;
    private final Map<JobKey, Route> routes = new ConcurrentHashMap<>();
    private final Map<String, Pending> pending = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> loads = new ConcurrentHashMap<>();
    private final Semaphore slots;
    private final AtomicInteger rotation = new AtomicInteger();
    private final ScheduledExecutorService maintenance =
            Easy4jThreads.newSingleThreadScheduledExecutor(TIMEOUT_THREAD_PREFIX, true);
    private volatile String address;
    private volatile boolean registryReady;
    private volatile boolean closed;

    /**
     * 保存分发策略的原子快照，配置更新只影响后续触发。
     *
     * @param dispatch 是否分发
     * @param handler 最终处理器名
     */
    private record Route(boolean dispatch, String handler) {
    }

    /**
     * 跟踪已发出的调用，用节点会话和流水匹配回传，避免重复终态释放别的任务。
     *
     * @param event 中心持有的开始快照
     * @param session 选定节点的会话
     * @param result 完成信号，仅串行调度需要等待
     */
    private record Pending(JobExecutionDetail event, String session, CompletableFuture<String> result) {
    }

    /**
     * 构造中心。没有注册数据源时仍可在本机运行，不开启网络监听。
     *
     * @param options 调度配置
     * @param handlers 本机处理器
     * @param history 中心异步历史写入器
     * @param rpc 独占的调度通信端点
     * @param registry 共享注册中心客户端，单机无库时可为空
     * @param config 本应用所属的配置订阅中心
     */
    public DispatchCenter(ScheduleProperties options, HandlerCatalog handlers, JobHistory history,
                          TaskRpc rpc, Registry registry, ConfigCenter config) {
        this.options = options;
        this.handlers = handlers;
        this.history = history;
        this.rpc = rpc;
        this.registry = registry;
        this.config = config;
        slots = new Semaphore(options.getMaxPending());
    }

    /**
     * 为声明任务订阅配置，并按需提前打开回传端口。未分发的应用不监听网络。
     *
     * @param definitions 当前容器登记的任务定义
     */
    public void start(Iterable<JobDetail> definitions) {
        definitions.forEach(detail -> {
            if (detail.getJobDataMap().containsKey(RoutingJob.DELEGATE_CLASS)) {
                route(detail);
            }
        });
        if (registry != null && routes.values().stream().anyMatch(Route::dispatch)) {
            connect();
        }
        long delay = Math.max(MIN_TIMEOUT_SCAN_MILLIS,
                Math.min(MAX_TIMEOUT_SCAN_MILLIS, options.getTimeoutMillis()));
        maintenance.scheduleWithFixedDelay(this::expire, delay, delay, TimeUnit.MILLISECONDS);
        log.info("[Easy4j Schedule] CENTER 已启动，调度任务={} 分发任务={} 本机处理器={} 命名空间={} 注册中心={} 回传地址={} 明细保留天数={}",
                routes.size(), routes.values().stream().filter(Route::dispatch).count(), handlers.names(),
                options.getNamespace(), registry == null ? "单机" : registry.getClass().getSimpleName(),
                address == null ? "按需监听" : address, options.getRetentionDays());
    }

    /**
     * 订阅实际任务键的两个属性。删除配置时恢复声明值，无效布尔值忽略。
     * 回调按键原子替换，避免并发刷新时丢失另一项配置。
     *
     * @param detail Quartz 持久定义，手工触发传入的参数不能改写路由
     * @return 本次触发的路由快照
     */
    private Route route(JobDetail detail) {
        /*
         * 动态任务可随时替换或删除。按本次持久定义取值，不为海量一次性任务保留订阅和缓存。
         */
        if (!detail.getJobDataMap().containsKey(RoutingJob.DELEGATE_CLASS)) {
            var data = detail.getJobDataMap();
            return new Route(Boolean.TRUE.equals(data.get(ScheduleConstants.DISPATCH)), data.getString(ScheduleConstants.HANDLER));
        }
        return routes.computeIfAbsent(detail.getKey(), key -> {
            var data = detail.getJobDataMap();
            boolean enabled = Boolean.TRUE.equals(data.get(ScheduleConstants.DISPATCH));
            String name = StrUtil.blankToDefault(data.getString(ScheduleConstants.HANDLER), key.getName()).trim();
            String dispatch = config.subscribe(key + DISPATCH_SUFFIX, (property, value, type) -> {
                if (StrUtil.isNotBlank(value)
                        && !SP.TRUE.equalsIgnoreCase(value) && !SP.FALSE.equalsIgnoreCase(value)) {
                    log.warn("调度中心忽略无效的分发开关 {}", property);
                    return;
                }
                routes.computeIfPresent(key, (ignored, old) ->
                        new Route(StrUtil.isBlank(value) ? enabled : Boolean.parseBoolean(value), old.handler()));
                log.info("调度任务 {} 分发开关已更新为 {}", key, isDispatch(key));
            });
            String handler = config.subscribe(key + HANDLER_SUFFIX, (property, value, type) -> {
                if (value != null && value.trim().length() > ScheduleConstants.MAX_HANDLER_LENGTH) {
                    log.warn("任务处理器名称超过 {} 个字符，忽略配置 {}", ScheduleConstants.MAX_HANDLER_LENGTH, property);
                    return;
                }
                routes.computeIfPresent(key, (ignored, old) ->
                        new Route(old.dispatch(), StrUtil.blankToDefault(value, name).trim()));
                log.info("调度任务 {} 处理器已更新为 {}", key, handler(key));
            });
            if (handler != null && handler.trim().length() > ScheduleConstants.MAX_HANDLER_LENGTH) {
                throw new IllegalArgumentException("任务处理器名称超过 " + ScheduleConstants.MAX_HANDLER_LENGTH + " 个字符 " + key);
            }
            boolean active = SP.TRUE.equalsIgnoreCase(dispatch) || (enabled && !SP.FALSE.equalsIgnoreCase(dispatch));
            return new Route(active, StrUtil.blankToDefault(handler, name).trim());
        });
    }

    /**
     * 读取当前分发设置，供控制台显示。
     *
     * @param key 实际任务键
     * @return 未登记或本地执行时返回假
     */
    public boolean isDispatch(JobKey key) {
        Route route = routes.get(key);
        return route != null && route.dispatch();
    }

    /**
     * 读取当前生效的处理器名称。
     *
     * @param key 实际任务键
     * @return 未登记时返回空字符串
     */
    public String handler(JobKey key) {
        Route route = routes.get(key);
        return route == null ? SP.EMPTY : route.handler();
    }

    /**
     * 按首次分发或控制台访问初始化注册库，普通本机任务无需探测注册表。
     *
     * @return 可查询的注册客户端
     */
    private synchronized Registry registry() {
        if (closed || registry == null) {
            throw new IllegalStateException("调度节点注册中心不可用");
        }
        if (!registryReady) {
            registry.start();
            registryReady = true;
        }
        return registry;
    }

    /**
     * 在首次开启分发时开放回传端口，支持启动后通过配置开启。
     */
    private synchronized void connect() {
        registry();
        if (address == null) {
            address = rpc.bind(this::report).getAddress();
            log.info("[Easy4j Schedule] 分发中心已监听执行回传 {}", address);
        }
    }

    /**
     * 展示所有在线节点，包含已手工停发的节点。
     *
     * @return 当前节点和压力快照，无注册库时返回空列表
     */
    public List<WorkerStatus> workers() {
        return registry == null ? List.of() : registry().nodes().stream().map(WorkerStatus::new).toList();
    }

    /**
     * 变更指定在线节点的分发策略，不打断正在执行的任务。
     *
     * @param nodeId 在线节点编号
     * @param enabled 是否允许新的分发
     * @throws IllegalArgumentException 节点编号为空
     * @throws IllegalStateException 节点已下线或注册中心不可用
     */
    public void setEnabled(String nodeId, boolean enabled) {
        if (StrUtil.isBlank(nodeId)) {
            throw new IllegalArgumentException("节点编号不能为空");
        }
        if (registry().nodes().stream().noneMatch(node -> node.getNodeId().equals(nodeId))) {
            throw new IllegalStateException("节点已下线，请刷新列表");
        }
        registry.setEnabled(nodeId, enabled);
        log.info("调度节点 {} 分发状态更新为 {}", nodeId, enabled);
    }

    /**
     * 接收一次触发。关闭分发时执行原任务，开启但无节点时依次查找本机同名处理器及原任务。
     *
     * @param context Quartz 提供的执行上下文
     * @param original 本地原任务入口，纯动态处理器任务可为空
     * @throws JobExecutionException 业务失败、分发拒绝或串行等待超时
     */
    public void execute(JobExecutionContext context, Job original) throws JobExecutionException {
        JobDetail detail = context.getJobDetail();
        Route route = route(detail);
        if (closed) {
            throw new JobExecutionException("分发中心正在关闭");
        }
        JobExecutionDetail event = ExecutionTrace.event(context, route.handler(), route.dispatch() || original == null);
        if (event.getParameters() == null) {
            event.setFinishedAt(SystemClock.now());
            event.setStatus(JobExecutionDetail.FAILED);
            history.submit(event);
            throw new JobExecutionException(event.getExecutionLog());
        }
        if (route.dispatch()) {
            boolean workerOnly = Boolean.TRUE.equals(detail.getJobDataMap().get(ScheduleConstants.WORKER_ONLY));
            /*
             * 触发器可能持久化到下一次启动。先检查原等待期限，避免已超时的请求因节点
             * 恰好上线而被补发。只有调度器创建的原始一次性触发器可以携带等待起点。
             */
            if (workerOnly && isOriginalOnce(context)) {
                var data = context.getTrigger().getJobDataMap();
                if (data.containsKey(ScheduleConstants.WAIT_SINCE)
                        && SystemClock.now() - data.getLong(ScheduleConstants.WAIT_SINCE) >= options.getTimeoutMillis()) {
                    event.setStatus(JobExecutionDetail.REJECTED);
                    event.setFinishedAt(SystemClock.now());
                    event.setExecutionLog("等待可用 Worker 超时 " + route.handler());
                    history.submit(event);
                    throw new JobExecutionException(event.getExecutionLog());
                }
            }
            List<RegistryNode> candidates = List.of();
            try {
                if (registry != null) {
                    if (address == null) {
                        connect();
                    }
                    candidates = registry.discover(route.handler());
                }
            } catch (RuntimeException failure) {
                /*
                 * 注册库查询失败不能证明没有节点，避免在中心误执行业务。
                 */
                event.setStatus(JobExecutionDetail.FAILED);
                event.setExecutionLog("无法读取可用工作节点");
                event.setFinishedAt(SystemClock.now());
                history.submit(event);
                throw new JobExecutionException(event.getExecutionLog(), failure);
            }
            if (!candidates.isEmpty()) {
                if (dispatch(event, candidates, detail.isConcurrentExecutionDisallowed())) {
                    return;
                }
                /*
                 * 所有节点都明确拒绝或请求未发出，可以安全延后。受理结果不明的异常
                 * 从 dispatch 直接抛出，禁止将可能已开始执行的任务再次发送。
                 */
                if (workerOnly && deferOnce(context)) {
                    return;
                }
                throw new JobExecutionException(event.getExecutionLog());
            }
            if (workerOnly) {
                if (registry != null && deferOnce(context)) {
                    return;
                }
                event.setStatus(JobExecutionDetail.REJECTED);
                event.setFinishedAt(SystemClock.now());
                event.setExecutionLog("没有可用 Worker，任务禁止在中心执行 " + route.handler());
                history.submit(event);
                throw new JobExecutionException(event.getExecutionLog());
            }
            log.warn("调度任务 {} 没有已注册且可分发的 Worker，处理器={}，由中心本机执行",
                    detail.getKey(), route.handler());
        }

        var handler = route.dispatch() || original == null ? handlers.find(route.handler()) : null;
        if (handler == null && original != null) {
            event.setHandler(detail.getKey().getName());
        }
        event.setWorkerId(StrUtil.blankToDefault(options.getNodeId(), ScheduleConstants.CENTER_ROLE));
        ExecutionTrace trace = new ExecutionTrace(event, history);
        Throwable failure = null;
        try {
            if (handler != null) {
                handler.execute(new TaskContext(event));
            } else if (original != null) {
                original.execute(context);
            } else {
                throw new JobExecutionException("中心没有可用的处理器 " + route.handler());
            }
        } catch (Throwable error) {
            failure = error;
            if (error instanceof JobExecutionException jobFailure) {
                throw jobFailure;
            }
            if (error instanceof Error fatal) {
                throw fatal;
            }
            throw new JobExecutionException("中心本机执行失败 " + event.getJobId(), error);
        } finally {
            trace.finish(failure);
        }
    }

    /**
     * 区分临时任务自己的触发器和控制台额外创建的手工触发器。
     *
     * @param context 本次触发的上下文
     * @return 仅当定义为非持久任务且触发器与任务同组同名时为真
     */
    private static boolean isOriginalOnce(JobExecutionContext context) {
        var detail = context.getJobDetail();
        var key = context.getTrigger().getKey();
        return !detail.isDurable() && key.getName().equals(detail.getKey().getName())
                && key.getGroup().equals(detail.getKey().getGroup());
    }

    /**
     * 只移动 scheduleTempJob 创建的原始一次性触发器。周期任务等待下一次 Cron，
     * 手动触发也不能改动原计划。等待期间由 Quartz 存储触发时间，工作线程立即返回。
     *
     * @param context 当前尚未被任何 Worker 受理的触发
     * @return 已安排下一次尝试时为真，任务被删除、中心关闭或等待期耗尽时为假
     * @throws JobExecutionException 调度器无法更新触发时间
     */
    private boolean deferOnce(JobExecutionContext context) throws JobExecutionException {
        JobDetail detail = context.getJobDetail();
        Trigger trigger = context.getTrigger();
        if (closed || !isOriginalOnce(context)) {
            return false;
        }
        long now = SystemClock.now();
        var data = trigger.getJobDataMap();
        boolean firstWait = !data.containsKey(ScheduleConstants.WAIT_SINCE);
        long since = firstWait ? now : data.getLong(ScheduleConstants.WAIT_SINCE);
        long remaining = options.getTimeoutMillis() - (now - since);
        if (remaining <= 0) {
            return false;
        }
        /*
         * 只在触发器保存等待起点，不能相信手动传入的合并参数。使用原键替换，
         * 删除任务与重新安排竞争时，Quartz 会返回空值，不重新创建已删除任务。
         */
        Date next = new Date(now + Math.min(options.getHeartbeatMillis(), remaining));
        Trigger retry = trigger.getTriggerBuilder()
                .usingJobData(ScheduleConstants.WAIT_SINCE, since)
                .startAt(next)
                .build();
        try {
            if (firstWait) {
                log.warn("一次性任务 {} 等待可用 Worker，下一次尝试时间 {}", detail.getKey(), next);
            }
            return context.getScheduler().rescheduleJob(trigger.getKey(), retry) != null;
        } catch (SchedulerException failure) {
            throw new JobExecutionException("无法延后一次性任务 " + detail.getKey(), failure);
        }
    }

    /**
     * 综合当前中心尚未完成的调用量和节点心跳，按压力比例选择目标，压力相同时轮转。
     *
     * @param available 本次尚未尝试的候选节点，不能为空
     * @return 最空闲的候选节点
     */
    private RegistryNode select(List<RegistryNode> available) {
        int start = Math.floorMod(rotation.getAndIncrement(), available.size());
        RegistryNode selected = available.get(start);
        double best = Double.MAX_VALUE;
        for (int offset = 0; offset < available.size(); offset++) {
            RegistryNode node = available.get((start + offset) % available.size());
            var metrics = node.getMetadata();
            int active = Integer.parseInt(metrics.getOrDefault(ScheduleConstants.META_ACTIVE, SP.ZERO));
            int capacity = Integer.parseInt(metrics.getOrDefault(ScheduleConstants.META_CAPACITY, SP.ONE));
            AtomicInteger known = loads.get(node.getNodeId());
            double pressure = (double) Math.max(active, known == null ? 0 : known.get()) / Math.max(1, capacity);
            if (pressure < best) {
                selected = node;
                best = pressure;
            }
        }
        return selected;
    }

    /**
     * 使用本中心尚未完成的调用量和心跳活动数中的较大值估算压力，压力相同时轮转选择。
     * 仅明确拒绝才尝试其他节点，网络超时保留流水等待回调，避免重复执行业务。
     *
     * @param event 已生成流水号的执行快照
     * @param candidates 按处理器名称发现的在线节点
     * @param serial 是否需要维持 Quartz 同键互斥
     * @return 已受理时为真，确定没有发出或所有节点明确拒绝时为假
     * @throws JobExecutionException 受理结果不明或串行等待失败
     */
    private boolean dispatch(JobExecutionDetail event, List<RegistryNode> candidates, boolean serial)
            throws JobExecutionException {
        List<RegistryNode> available = new ArrayList<>(candidates);
        event.setDispatched(true);
        event.setCenterAddress(address);
        String rejection = "全部候选节点均拒绝或无法连接";
        while (!available.isEmpty()) {
            if (closed || SystemClock.now() - event.getStartedAt() >= options.getTimeoutMillis()) {
                rejection = "中心已关闭或已超过本次分发时限";
                break;
            }
            RegistryNode selected = select(available);
            available.remove(selected);
            if (!slots.tryAcquire()) {
                rejection = "中心等待回传的任务数量已达上限";
                break;
            }
            event.setWorkerId(selected.getNodeId());
            /*
             * 等待表只持有路由和流水信息。参数已交给写入队列，不为长时间失联的任务保留大对象。
             */
            var snapshot = event.toBuilder().parameters(null).build();
            Pending call = new Pending(snapshot, selected.getMetadata().get(ScheduleConstants.META_SESSION),
                    new CompletableFuture<>());
            loads.compute(event.getWorkerId(), (id, active) -> {
                AtomicInteger current = active == null ? new AtomicInteger() : active;
                current.incrementAndGet();
                return current;
            });
            pending.put(event.getExecutionId(), call);
            if (closed) {
                remove(call);
                rejection = "中心已关闭";
                break;
            }
            history.submit(event);
            boolean accepted;
            try {
                accepted = rpc.dispatch(selected, event);
            } catch (RpcNotSentException failure) {
                accepted = false;
                log.warn("调度请求未发出，节点={} 流水={}", selected.getNodeId(), event.getExecutionId());
            } catch (RuntimeException failure) {
                log.warn("调度流水 {} 的 RPC 受理结果不明，等待回传且不重复派发", event.getExecutionId(), failure);
                if (!serial) {
                    throw new JobExecutionException("分发结果不明 " + event.getExecutionId(), failure);
                }
                await(call);
                return true;
            }
            if (!accepted) {
                if (!remove(call)) {
                    throw new JobExecutionException("分发已结束，停止尝试其他节点");
                }
                continue;
            }
            if (serial) {
                await(call);
            }
            return true;
        }
        event.setStatus(JobExecutionDetail.REJECTED);
        event.setExecutionLog(rejection);
        event.setFinishedAt(SystemClock.now());
        history.submit(event);
        return false;
    }

    /**
     * 串行任务保留 Quartz 工作线程直至回调、关闭或到达时限。
     *
     * @param call 待确认的分发
     * @throws JobExecutionException 远端失败或等待被中断、超时
     */
    private void await(Pending call) throws JobExecutionException {
        try {
            long elapsed = SystemClock.now() - call.event().getStartedAt();
            String status = call.result().get(Math.max(1, options.getTimeoutMillis() - elapsed), TimeUnit.MILLISECONDS);
            if (!JobExecutionDetail.SUCCESS.equals(status)) {
                throw new JobExecutionException("远程任务未成功 " + status);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new JobExecutionException(interrupted);
        } catch (TimeoutException timeout) {
            timeout(call);
            throw new JobExecutionException("远程任务已超时", timeout);
        } catch (ExecutionException failure) {
            throw new JobExecutionException(failure);
        }
    }

    /**
     * 只接受本中心尚在等待且来自原工作会话的快照，成功终态只消费一次。
     *
     * @param session 工作节点会话
     * @param event 工作节点的接收或结束事件
     * @return 是否匹配到仍有效的执行
     */
    private boolean report(String session, JobExecutionDetail event) {
        if (event == null || event.getExecutionId() == null || session == null) {
            return false;
        }
        Pending call = pending.get(event.getExecutionId());
        if (call == null || !session.equals(call.session())
                || !call.event().getWorkerId().equals(event.getWorkerId())) {
            return false;
        }
        if (event.getFinishedAt() == null && JobExecutionDetail.RUNNING.equals(event.getStatus())) {
            history.submit(event);
            return true;
        }
        if (event.getFinishedAt() == null || (!JobExecutionDetail.SUCCESS.equals(event.getStatus())
                && !JobExecutionDetail.FAILED.equals(event.getStatus())) || !remove(call)) {
            return false;
        }
        history.submit(event);
        call.result().complete(event.getStatus());
        return true;
    }

    /**
     * 按对象身份释放一次并发预留，避免超时扫描和完成回调双重扣减。
     *
     * @param call 本次分发
     * @return 当前线程赢得终态处理权时为真
     */
    private boolean remove(Pending call) {
        if (!pending.remove(call.event().getExecutionId(), call)) {
            return false;
        }
        loads.computeIfPresent(call.event().getWorkerId(),
                (id, active) -> active.decrementAndGet() == 0 ? null : active);
        slots.release();
        return true;
    }

    /**
     * 批量扫描未回传的执行，避免每个任务单独创建定时器。
     */
    private void expire() {
        long cutoff = SystemClock.now() - options.getTimeoutMillis();
        pending.values().forEach(call -> {
            if (call.event().getStartedAt() <= cutoff) {
                timeout(call);
            }
        });
    }

    /**
     * 原子领取超时终态并释放等待者，不尝试远程中断。
     *
     * @param call 已到达时限的待确认调用
     */
    private void timeout(Pending call) {
        if (remove(call)) {
            history.submit(call.event().toBuilder().status(JobExecutionDetail.TIMEOUT)
                    .finishedAt(SystemClock.now()).executionLog("等待 Worker 执行回传超时").build());
            call.result().complete(JobExecutionDetail.TIMEOUT);
        }
    }

    /**
     * 停止维护线程和等待者。已受理但未回传的历史由后续数据库超时维护收尾。
     */
    @Override
    public synchronized void close() {
        closed = true;
        maintenance.shutdownNow();
        pending.values().forEach(call -> {
            if (remove(call)) {
                call.result().complete(JobExecutionDetail.TIMEOUT);
            }
        });
        if (registry != null) {
            registry.close();
        }
    }
}
