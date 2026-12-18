package io.github.lbkones.schedule.dispatch;

import io.github.lbkones.base.properties.ScheduleProperties;
import io.github.lbkones.schedule.ScheduleConstants;
import io.github.lbkones.schedule.ShardInfo;
import io.github.lbkones.schedule.RoutingJob;
import io.github.lbkones.rpc.exception.RpcNotSentException;
import io.github.lbkones.schedule.handler.HandlerCatalog;
import io.github.lbkones.schedule.handler.TaskContext;
import io.github.lbkones.schedule.history.ExecutionTrace;
import io.github.lbkones.schedule.history.JobExecutionDetail;
import io.github.lbkones.schedule.history.JobHistory;
import io.github.lbkones.schedule.rpc.TaskRpc;
import io.github.lbkones.registry.Registry;
import io.github.lbkones.registry.RegistryNode;
import io.github.lbkones.configapi.ConfigCenter;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.bean.Convert;
import io.github.lbkones.pure.math.RandomUtil;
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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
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
 * 在注册中心已启用的同名节点间分配任务。普通并发任务只等受理，串行任务和分片批次等到回调或超时。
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
    private static final int RECENT_BATCH_LIMIT = 100;
    private static final int MAX_BACKOFF_MILLIS = 5000;
    private static final long MAX_DISCOVERY_INTERVAL_MILLIS = 1000L;

    /*
     * 活动对象只保留运行所需的模板和计数，归档只保留最后一百个无参数快照。
     * 两个集合共用一把短锁，避免控制台在批次转移时重复展示或漏掉该行。
     */
    private final Map<String, ShardBatch> activeBatches = new LinkedHashMap<>();
    private final ArrayDeque<ShardBatchStatus> recentBatches = new ArrayDeque<>();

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
     * @param result 完成信号，串行调度和分片批次需要等待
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
     * 获取本中心运行中及最近完成的分片批次。当前状态由工作线程直接维护，
     * 无数据源或明细采样时仍可使用，随进程退出清空。
     *
     * @return 运行中批次在前、已完成批次按结束时间倒序的只读快照
     */
    public List<ShardBatchStatus> shardBatches() {
        synchronized (activeBatches) {
            var result = new ArrayList<ShardBatchStatus>(activeBatches.size() + recentBatches.size());
            activeBatches.values().forEach(batch -> result.add(batch.snapshot(false)));
            result.sort(Comparator.comparingLong(ShardBatchStatus::getStartedAt).reversed());
            result.addAll(recentBatches);
            return List.copyOf(result);
        }
    }

    /**
     * 停止本中心指定批次的新派发，已受理的片继续收尾，周期计划不受影响。
     *
     * @param batchId 任务触发时生成的批次号
     * @return 批次仍有待派发工作且本次首次请求停止时为真
     */
    public boolean stopShardBatch(String batchId) {
        synchronized (activeBatches) {
            var batch = activeBatches.get(batchId);
            return batch != null && batch.stop();
        }
    }

    /**
     * 固定本次触发的业务参数、路由和分片总数。单片补跑再次校验总数，
     * 防止排队期间修改取模基数后按错误范围执行。普通任务不分配分片游标和进度记录。
     *
     * @param context Quartz 提供的执行上下文
     * @param original 本地原任务入口，纯动态处理器任务可为空
     * @throws JobExecutionException 业务失败、分发拒绝、触发配置变化或串行等待超时
     */
    public void execute(JobExecutionContext context, Job original) throws JobExecutionException {
        if (closed) {
            throw new JobExecutionException("分发中心正在关闭");
        }
        JobDetail detail = context.getJobDetail();
        Route route = route(detail);
        var template = ExecutionTrace.event(context, route.handler(), route.dispatch() || original == null);
        int count = ShardInfo.count(detail);
        var data = context.getTrigger().getJobDataMap();
        Integer selected = null;
        if (data.containsKey(ScheduleConstants.SHARD_INDEX)) {
            Object input = data.get(ScheduleConstants.SHARD_INDEX);
            if (count == 1 || !Integer.valueOf(count).equals(data.get(ScheduleConstants.EXPECTED_SHARD_COUNT))
                    || !(input instanceof Integer index) || index < 0 || index >= count) {
                String message = "分片配置已变更或编号无效，取消本次补跑";
                finishUnstarted(template, JobExecutionDetail.REJECTED, message);
                throw new JobExecutionException(message);
            }
            selected = index;
        }
        if (count == 1) {
            executePlan(context, original, route, template, null);
            return;
        }
        var batch = new ShardBatch(template, count, selected, options);
        batch.capacity(route.dispatch(), 0, route.dispatch() ? 0 : 1);
        synchronized (activeBatches) {
            activeBatches.put(template.getExecutionId(), batch);
        }
        try {
            executePlan(context, original, route, template, batch);
        } finally {
            archive(template.getExecutionId(), batch);
        }
    }

    /**
     * 从活动表移除游标并发布汇总。仅跳过数需要等到批次结束才能确定，
     * 其余计数在各片执行过程中已经记录，不能再次累加。
     *
     * @param batchId 中心生成的批次号
     * @param batch 已结束派发并完成收尾的批次
     */
    private void archive(String batchId, ShardBatch batch) {
        ShardBatchStatus result;
        synchronized (activeBatches) {
            activeBatches.remove(batchId);
            result = batch.snapshot(true);
            recentBatches.addFirst(result);
            if (recentBatches.size() > RECENT_BATCH_LIMIT) {
                recentBatches.removeLast();
            }
        }
        log.info("分片批次结束，任务={} 批次={} 状态={} 成功={} 失败={} 拒绝={} 超时={} 跳过={} 重试={}",
                result.getJobId(), batchId, result.getStatus(), result.getSuccess(), result.getFailed(),
                result.getRejected(), result.getTimeout(), result.getSkipped(), result.getRetries());
        if (result.getSkipped() > 0) {
            ShardCounter.SKIPPED.add(result.getSkipped());
        }
    }

    /**
     * 每个已领取的分片仅在中心确认最终结果时结算一次。在进度锁外增量发布指标，
     * 长时间扫描期间即可观察吞吐和故障，且不受明细采样及重复回传影响。
     *
     * @param batch 当前触发独占的游标
     * @param event 当前片的中心流水
     * @param status 本机或中心最终确认的执行状态
     */
    private static void finishShard(ShardBatch batch, JobExecutionDetail event, String status) {
        batch.complete(event, status);
        ShardCounter counter = JobExecutionDetail.SUCCESS.equals(status) ? ShardCounter.SUCCESS : ShardCounter.ERROR;
        counter.add(1);
    }

    /**
     * 开始执行前决定本机或远程路径。选择远程后即使节点全部下线也不切换到本机。
     * 只有全部请求都明确未受理的一次性任务才允许交回 Quartz 延后触发。
     *
     * @param context 本次 Quartz 上下文
     * @param original 可空的本机委托
     * @param route 本次触发的路由
     * @param template 单次任务流水或分片模板
     * @param batch 分片游标，普通任务为空
     * @throws JobExecutionException 计划无效、分发异常、业务失败或等待超时
     */
    private void executePlan(JobExecutionContext context, Job original, Route route,
                             JobExecutionDetail template, ShardBatch batch) throws JobExecutionException {
        if (template.getParameters() == null) {
            failPlan(template, batch, JobExecutionDetail.FAILED, template.getExecutionLog());
            throw new JobExecutionException(template.getExecutionLog());
        }
        JobDetail detail = context.getJobDetail();
        if (route.dispatch()) {
            boolean workerOnly = Boolean.TRUE.equals(detail.getJobDataMap().get(ScheduleConstants.WORKER_ONLY));
            if (workerOnly && isOriginalOnce(context)) {
                var data = context.getTrigger().getJobDataMap();
                if (data.containsKey(ScheduleConstants.WAIT_SINCE)
                        && SystemClock.now() - data.getLong(ScheduleConstants.WAIT_SINCE) >= options.getTimeoutMillis()) {
                    String message = "等待可用 Worker 超时 " + route.handler();
                    failPlan(template, batch, JobExecutionDetail.REJECTED, message);
                    throw new JobExecutionException(message);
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
                failPlan(template, batch, JobExecutionDetail.FAILED, "无法读取可用工作节点");
                throw new JobExecutionException("无法读取可用工作节点", failure);
            }
            if (!candidates.isEmpty()) {
                if (batch != null) {
                    if (dispatchBatch(batch, route.handler(), candidates)) {
                        return;
                    }
                } else {
                    boolean serial = detail.isConcurrentExecutionDisallowed();
                    Pending call = dispatch(template, candidates, serial);
                    if (call != null) {
                        if (serial) {
                            await(call);
                        }
                        return;
                    }
                    finishUnstarted(template, JobExecutionDetail.REJECTED, template.getExecutionLog());
                }
                if (workerOnly && deferOnce(context)) {
                    if (batch != null) {
                        batch.defer();
                    }
                    return;
                }
                throw new JobExecutionException(batch == null ? template.getExecutionLog() : "分片未被任何节点受理");
            }
            if (workerOnly) {
                if (registry != null && (batch == null || !batch.stopped()) && deferOnce(context)) {
                    if (batch != null) {
                        batch.defer();
                    }
                    return;
                }
                String message = "没有可用 Worker，任务禁止在中心执行 " + route.handler();
                failPlan(template, batch, JobExecutionDetail.REJECTED, message);
                throw new JobExecutionException(message);
            }
            log.warn("调度任务 {} 没有可分发的 Worker，处理器={}，由中心本机执行", detail.getKey(), route.handler());
        }
        if (batch == null) {
            executeLocal(context, original, route, template);
        } else {
            executeLocalBatch(context, original, route, batch);
        }
    }

    /**
     * 处理批次开始前的失败。记录首片原因并把余下数量记为未派发，
     * 避免无节点或序列化错误时瞬间产生数百万条相同的明细。
     *
     * @param template 任务的原始事件
     * @param batch 分片批次，普通任务为空
     * @param status 失败或拒绝状态
     * @param message 安全的错误摘要
     */
    private void failPlan(JobExecutionDetail template, ShardBatch batch, String status, String message) {
        var event = batch == null ? template : batch.next();
        if (event != null) {
            finishUnstarted(event, status, message);
            if (batch != null) {
                finishShard(batch, event, status);
                batch.abort(message);
            }
        }
    }

    /**
     * 给已领取但没有进入业务的流水记录明确终态。
     *
     * @param event 已生成的流水
     * @param status 失败或拒绝状态
     * @param message 可供控制台显示的原因
     */
    private void finishUnstarted(JobExecutionDetail event, String status, String message) {
        event.setStatus(status);
        event.setExecutionLog(message);
        event.setFinishedAt(SystemClock.now());
        history.submit(event);
    }

    /**
     * 本机各片复用同一 Quartz 实例，按编号依次调用。业务失败计入连续故障保护，
     * 禁止单片的立即重试指令重放整批，原任务的取消调度请求仍交给 Quartz。
     *
     * @param context 本次触发上下文
     * @param original 原始委托，动态任务为空
     * @param route 当前路由
     * @param batch 当前工作线程独占的分片游标
     * @throws JobExecutionException 任一分片失败、中断或请求取消调度
     */
    private void executeLocalBatch(JobExecutionContext context, Job original, Route route, ShardBatch batch)
            throws JobExecutionException {
        batch.capacity(false, 0, 1);
        JobExecutionException failure = null;
        Object previous = context.get(ShardInfo.class);
        try {
            while (batch.hasNext()) {
                if (closed || Thread.currentThread().isInterrupted()
                        || context.getJobInstance() instanceof RoutingJob job && job.isInterrupted()) {
                    batch.abort("本机分片执行已中断");
                    throw new JobExecutionException("分片执行已中断");
                }
                var event = batch.next();
                if (event == null) {
                    break;
                }
                context.put(ShardInfo.class,
                        new ShardInfo(event.getBatchId(), event.getShardIndex(), event.getShardCount()));
                try {
                    executeLocal(context, original, route, event);
                } catch (JobExecutionException error) {
                    if (error.unscheduleAllTriggers() || error.unscheduleFiringTrigger()) {
                        error.setRefireImmediately(false);
                        throw error;
                    }
                    if (failure == null) {
                        failure = new JobExecutionException("本机分片执行失败，批次 " + event.getBatchId(), error);
                    }
                } finally {
                    finishShard(batch, event, event.getStatus());
                }
            }
        } finally {
            context.put(ShardInfo.class, previous);
        }
        if (failure != null) {
            throw failure;
        }
    }

    /**
     * 执行单个本机流水并独立收集日志，保留原始任务的 Quartz 异常指令。
     *
     * @param context 本次触发上下文
     * @param original 可空的原始类或方法委托
     * @param route 本次选择的分发开关和业务名称
     * @param event 当前流水，结束时提交终态快照
     * @throws JobExecutionException 处理器缺失或本机业务失败
     */
    private void executeLocal(JobExecutionContext context, Job original, Route route, JobExecutionDetail event)
            throws JobExecutionException {
        var handler = route.dispatch() || original == null ? handlers.find(route.handler()) : null;
        if (handler == null && original != null) {
            event.setHandler(context.getJobDetail().getKey().getName());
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
     * 结合心跳和本中心的未完成数量估算节点活动数，忽略旧节点缺失或无效的计数。
     *
     * @param node 可调度的节点
     * @return 不小于零的活动数
     */
    private int active(RegistryNode node) {
        int reported = Convert.toInt(node.getMetadata().get(ScheduleConstants.META_ACTIVE), 0);
        AtomicInteger known = loads.get(node.getNodeId());
        return Math.max(reported, known == null ? 0 : known.get());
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
            int capacity = Convert.toInt(metrics.get(ScheduleConstants.META_CAPACITY), 1);
            double pressure = (double) active(node) / Math.max(1, capacity);
            if (pressure < best) {
                selected = node;
                best = pressure;
            }
        }
        return selected;
    }

    /**
     * 单次远程批次的节点快照与自适应并发预算。仅由发起触发的 Quartz 工作线程读写。
     * 每轮刷新剔除停发和旧版本节点，注册中心异常时暂停派发，不改成本机执行。
     * 明确拒绝或超时后减半，连续完成一轮成功调用后逐步恢复。
     */
    private final class ShardWindow {
        private final ShardBatch batch;
        private final String handler;
        private final int maxInFlight = Math.min(options.getShardMaxInFlight(), options.getMaxPending());
        private List<RegistryNode> candidates;
        private int ceiling;
        private int limit;
        private int successes;
        private long refreshed;
        private String unavailable;

        /**
         * 本批最多保留配置上限或中心总额度对应的调用，初始并发不超过节点空闲容量。
         *
         * @param batch 当前批次
         * @param handler 本次触发固定的处理器名称
         * @param nodes 首次发现的节点列表
         */
        private ShardWindow(ShardBatch batch, String handler, List<RegistryNode> nodes) {
            this.batch = batch;
            this.handler = handler;
            update(nodes, 0);
        }

        /**
         * 将心跳与中心已知负载合并。被本批占用的并发槽仍属于本批预算，
         * 即使心跳显示满载也至少允许一次探测，实际受理仍由信号量及 Worker 决定。
         *
         * @param nodes 最新注册快照
         * @param outstanding 本批已有的在途调用数
         */
        private void update(List<RegistryNode> nodes, int outstanding) {
            candidates = nodes.stream()
                    .filter(node -> SP.TRUE.equals(node.getMetadata().get(ScheduleConstants.META_SHARDING)))
                    .toList();
            long available = outstanding;
            for (var node : candidates) {
                int capacity = Math.max(1, Convert.toInt(node.getMetadata().get(ScheduleConstants.META_CAPACITY), 1));
                available += Math.max(0, capacity - active(node));
            }
            /*
             * 回传先释放中心额度，再由批次线程领取完成通知。不能把这部分容量重复计入
             * 同一批次，否则刷新节点列表时可能超过完成队列的物理上限。
             */
            ceiling = (int) Math.min(maxInFlight,
                    Math.min(available, (long) slots.availablePermits() + outstanding));
            ceiling = Math.max(1, ceiling);
            limit = limit == 0 ? ceiling : Math.min(limit, ceiling);
            unavailable = nodes.isEmpty() ? "没有可用的 Worker" : "在线 Worker 不支持分片";
            refreshed = SystemClock.nanoTime();
            batch.capacity(true, candidates.size(), candidates.isEmpty() ? 0 : limit);
        }

        /**
         * 使用单调时间控制重新发现频率。仅明确未发出的重试绕过本地时间门槛，
         * 注册中心自身的发现缓存与停发策略仍然有效。
         *
         * @param outstanding 本批在途数量
         * @param force 当前片是否在退避后重新尝试
         */
        private void refresh(int outstanding, boolean force) {
            long interval = Math.min(options.getHeartbeatMillis(), MAX_DISCOVERY_INTERVAL_MILLIS);
            if (!force && SystemClock.nanoTime() - refreshed < TimeUnit.MILLISECONDS.toNanos(interval)) {
                return;
            }
            try {
                update(registry.discover(handler), outstanding);
            } catch (RuntimeException failure) {
                update(List.of(), outstanding);
                unavailable = "刷新分片节点列表失败";
                log.warn("分片批次重新发现处理器 {} 的节点失败", handler, failure);
            }
        }

        /**
         * 按反馈调整并发窗口。业务异常不重发，避免有副作用的任务被重复执行。
         *
         * @param success 当前片是否成功，拒绝或超时时同样传入假
         */
        private void feedback(boolean success) {
            if (!success) {
                limit = Math.max(1, limit / 2);
                successes = 0;
            } else if (++successes >= limit) {
                limit = Math.min(ceiling, limit + 1);
                successes = 0;
            }
            batch.capacity(true, candidates.size(), candidates.isEmpty() ? 0 : limit);
        }

        /**
         * 仅对确认未受理的分片做指数退避并加入随机抖动。同一片各次尝试共用原时限和流水号。
         * 一旦受理或结果不明就交给完成队列，绝不再投递这片业务。
         *
         * @param event 已领取的单片流水
         * @param outstanding 已经在途的片数
         * @return 等待回传的调用，彻底拒绝时为空
         * @throws JobExecutionException 中断或分发失败
         */
        private Pending send(JobExecutionDetail event, int outstanding) throws JobExecutionException {
            for (int attempt = 0; ; attempt++) {
                if (attempt > 0) {
                    int base = Math.min(MAX_BACKOFF_MILLIS, options.getShardRetryDelayMillis() << (attempt - 1));
                    int delay = RandomUtil.randomInt(Math.max(1, base / 2), base + 1);
                    if (SystemClock.now() - event.getStartedAt() + delay >= options.getTimeoutMillis()) {
                        break;
                    }
                    try {
                        if (!batch.backoff(delay)) {
                            break;
                        }
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        batch.abort("分片退避等待已中断");
                        break;
                    }
                    ShardCounter.RETRY.add(1);
                    refresh(outstanding, true);
                }
                if (closed || batch.stopped() || Thread.currentThread().isInterrupted()) {
                    break;
                }
                if (candidates.isEmpty()) {
                    event.setExecutionLog(unavailable);
                } else {
                    event.setExecutionLog(null);
                    Pending call = dispatch(event, candidates, true);
                    if (call != null) {
                        return call;
                    }
                }
                feedback(false);
                if (attempt >= options.getShardRetryLimit()) {
                    break;
                }
            }
            String reason = StrUtil.blankToDefault(event.getExecutionLog(), "分片派发已停止");
            finishUnstarted(event, JobExecutionDetail.REJECTED, reason);
            finishShard(batch, event, JobExecutionDetail.REJECTED);
            if (candidates.isEmpty() || closed || Thread.currentThread().isInterrupted()) {
                batch.abort(reason);
            }
            return null;
        }
    }

    /**
     * 按完成顺序补位，队列和有序在途表均只按并发上限占用空间。
     * 节点变化、发生错误或收到停止指令时，已受理的片继续等回传或超时，防止串行任务提前解锁。
     *
     * @param batch 逻辑编号游标及进度
     * @param handler 本批固定的处理器名称
     * @param candidates 首次按处理器发现的工作节点
     * @return 全部明确拒绝且未停止时为假，允许原始一次性任务延后
     * @throws JobExecutionException 部分失败、回传超时或等待中断
     */
    private boolean dispatchBatch(ShardBatch batch, String handler, List<RegistryNode> candidates)
            throws JobExecutionException {
        var window = new ShardWindow(batch, handler, candidates);
        var completed = new ArrayBlockingQueue<Pending>(window.maxInFlight);
        var calls = new LinkedHashMap<String, Pending>();
        boolean accepted = false;
        InterruptedException interruption = null;
        while (batch.hasNext() || !calls.isEmpty()) {
            while (batch.hasNext() && calls.size() < window.limit && completed.isEmpty()) {
                if (closed || Thread.currentThread().isInterrupted()) {
                    batch.abort("分片派发已中断");
                    break;
                }
                window.refresh(calls.size(), false);
                if (calls.size() >= window.limit) {
                    break;
                }
                var event = batch.next();
                if (event == null) {
                    break;
                }
                Pending call = window.send(event, calls.size());
                if (call != null) {
                    accepted = true;
                    calls.put(event.getExecutionId(), call);
                    call.result().thenRun(() -> completed.add(call));
                }
            }
            if (!calls.isEmpty()) {
                /*
                 * 首个在途调用最早到期。正常使用回传唤醒，丢失回调时主动领取超时终态，
                 * 与中心扫描线程共享同一个原子移除入口。
                 */
                Pending oldest = calls.values().iterator().next();
                long elapsed = SystemClock.now() - oldest.event().getStartedAt();
                try {
                    long remaining = Math.max(1, options.getTimeoutMillis() - elapsed);
                    Pending done = completed.poll(remaining, TimeUnit.MILLISECONDS);
                    if (done == null) {
                        timeout(oldest);
                        continue;
                    }
                    calls.remove(done.event().getExecutionId());
                    String status = done.result().join();
                    finishShard(batch, done.event(), status);
                    /*
                     * 业务失败由连续故障阈值控制，不能据此判定节点容量不足。
                     * 只有超时或明确拒绝才收缩并发，避免慢片独占唯一额度。
                     */
                    if (JobExecutionDetail.SUCCESS.equals(status)) {
                        window.feedback(true);
                    } else if (JobExecutionDetail.TIMEOUT.equals(status)) {
                        window.feedback(false);
                    }
                } catch (InterruptedException interrupted) {
                    /*
                     * 中断时不再发新片，但仍要等所有已受理的片收尾，避免提前释放 Quartz
                     * 同键串行约束。中心关闭会完成全部等待信号，正常运行时由回传时限兜底。
                     */
                    interruption = interrupted;
                    batch.abort("分片等待已中断");
                }
            }
        }
        if (interruption != null) {
            Thread.currentThread().interrupt();
            throw new JobExecutionException(interruption);
        }
        if (batch.successfulOrStopped()) {
            return true;
        }
        if (!accepted && !closed && !Thread.currentThread().isInterrupted()) {
            return false;
        }
        throw new JobExecutionException("分片未全部成功，批次 " + batch.snapshot(false).getBatchId());
    }

    /**
     * 使用本中心尚未完成的调用量和心跳活动数中的较大值估算压力，压力相同时轮转选择。
     * 仅明确拒绝才尝试其他节点，网络超时保留流水等待回调，避免重复执行业务。
     *
     * @param event 已生成流水号的执行快照
     * @param candidates 按处理器名称发现的在线节点
     * @param waitForResult 调用方是否会等待回传确认最终状态
     * @return 待确认的调用，确定没有发出或所有节点明确拒绝时为空
     * @throws JobExecutionException 普通异步任务受理结果不明
     */
    private Pending dispatch(JobExecutionDetail event, List<RegistryNode> candidates, boolean waitForResult)
            throws JobExecutionException {
        List<RegistryNode> available = candidates;
        event.setDispatched(true);
        event.setCenterAddress(address);
        String rejection = "全部候选节点均拒绝或无法连接";
        while (!available.isEmpty()) {
            if (closed || SystemClock.now() - event.getStartedAt() >= options.getTimeoutMillis()) {
                rejection = "中心已关闭或已超过本次分发时限";
                break;
            }
            RegistryNode selected = select(available);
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
                if (!waitForResult) {
                    throw new JobExecutionException("分发结果不明 " + event.getExecutionId(), failure);
                }
                return call;
            }
            if (!accepted) {
                if (!remove(call)) {
                    if (waitForResult) {
                        return call;
                    }
                    throw new JobExecutionException("分发已结束，停止尝试其他节点");
                }
                /*
                 * 正常一次受理时直接复用注册快照。只有明确被拒绝且还有其他候选时
                 * 才需要私有副本，避免大批次为每个分片反复复制整个节点数组。
                 */
                if (available.size() == 1) {
                    break;
                }
                if (available == candidates) {
                    available = new ArrayList<>(candidates);
                }
                available.remove(selected);
                continue;
            }
            return call;
        }
        /*
         * 分片可能退避后重新尝试，只有调用方知道是否已经用尽预算。
         * 在此提前写拒绝终态会阻止后续成功回调更新同一流水。
         */
        event.setExecutionLog(rejection);
        return null;
    }

    /**
     * 普通串行任务保留 Quartz 工作线程直至回调、关闭或到达时限。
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
        event.setSampledOut(call.event().isSampledOut());
        event.setBatchId(call.event().getBatchId());
        event.setShardIndex(call.event().getShardIndex());
        event.setShardCount(call.event().getShardCount());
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
