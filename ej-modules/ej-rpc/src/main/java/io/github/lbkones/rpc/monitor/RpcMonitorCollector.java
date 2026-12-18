/**
 * Copyright (c) 2025, libokun(2100370548@qq.com). All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * <p>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.lbkones.rpc.monitor;

import io.github.lbkones.rpc.heart.NodeHeartbeatInfo;
import io.github.lbkones.base.properties.RpcCollectionProperties;
import io.github.lbkones.rpc.monitor.RpcMetricBatch.Counters;
import io.github.lbkones.rpc.monitor.RpcMetricBatch.Instance;
import io.github.lbkones.rpc.monitor.RpcMetricBatch.InstanceStatus;
import io.github.lbkones.rpc.monitor.RpcMetricBatch.Series;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.text.SP;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * 消费来自 RPC 调用线程的事件，由后台线程封窗并提交给配置的存储实现。
 * 窗口在短锁下切换，存储不可用期间限制待写窗口和每窗维度数。
 * Spring 容器负责关闭内置采集器，程序化部署由创建方关闭。
 */
public final class RpcMonitorCollector implements RpcObserver, AutoCloseable {
    /**
     * 应用名未配置时用于区分消费进程的默认名称。
     */
    static final String DEFAULT_APPLICATION = "rpc-client";
    /**
     * 应用名截断后需为上报者 UUID 和分隔符保留足够空间。
     */
    private static final int APPLICATION_LENGTH = 88;
    /**
     * 后台清理到期数据的间隔，单位为毫秒。
     */
    private static final long CLEANUP_INTERVAL_MILLIS = Duration.ofMinutes(15).toMillis();
    /**
     * 多进程首次清理按上报者散列错开，最多一分钟。
     */
    private static final int CLEANUP_JITTER_MILLIS = 60_000;
    /**
     * 单轮写入的随机错峰上限，单位为毫秒，并限制在采集周期的一半以内。
     */
    private static final int COLLECTION_JITTER_MILLIS = 1_000;
    /**
     * 连续未收到新样本后将实例标为过期的采集周期数。
     */
    private static final int STALE_INTERVALS = 3;

    private static final Logger LOG = LoggerFactory.getLogger(RpcMonitorCollector.class);
    private static final int BUFFER_SIZE = 16;
    private static final int SERIES_LIMIT = 2048;
    private static final String UNATTRIBUTED = "(未识别服务)";
    private static final String OVERFLOW = "(超出维度上限)";
    private final RpcMetricStore store;
    private final String environment;
    private final boolean cleanupEnabled;
    private final long interval;
    private final String reporter = UUID.randomUUID().toString();
    private final String clientInstance;
    private final Object lock = new Object();
    private final NavigableMap<Long, Map<Series, WindowCounters>> open = new TreeMap<>();
    private final Map<String, Supplier<Map<String, NodeHeartbeatInfo>>> providers = new ConcurrentHashMap<>();
    private final ArrayDeque<RpcMetricBatch> pending = new ArrayDeque<>();
    private final ScheduledExecutorService executor;
    private long lastSealed;
    private long nextCleanup;
    private long droppedWindows;
    private boolean writeFailed;
    private volatile boolean closed;

    /**
     * 使用程序化采集配置启动定时封窗。
     *
     * @param store 接收窗口批次的存储实现
     * @param properties 程序化采集使用的设置
     * @param application 消费方应用名
     */
    public RpcMonitorCollector(RpcMetricStore store, RpcMonitorProperties properties, String application) {
        this(store, (RpcCollectionProperties) properties, application);
    }

    /**
     * 启动与 UTC 窗口对齐的采集任务。每进程使用独立上报身份并错峰提交。
     *
     * @param store 接收不可变窗口批次的存储实现
     * @param properties 本应用的采集和保留设置
     * @param application 消费方应用名，供客户端实例筛选
     * @throws IllegalArgumentException 窗口或保留策略无效
     */
    public RpcMonitorCollector(RpcMetricStore store, RpcCollectionProperties properties, String application) {
        properties.validate();
        this.store = store;
        environment = properties.getEnvironment();
        cleanupEnabled = properties.isCleanup();
        interval = properties.getInterval().toMillis();
        clientInstance = limit(application, APPLICATION_LENGTH, DEFAULT_APPLICATION) + SP.SLASH + reporter;
        long now = System.currentTimeMillis();
        lastSealed = RpcMetricBatch.align(now, interval) - interval;
        nextCleanup = now + CLEANUP_INTERVAL_MILLIS + Math.floorMod(reporter.hashCode(), CLEANUP_JITTER_MILLIS);
        executor = Easy4jThreads.newSingleThreadScheduledExecutor("e4j-rpc-monitor-", true);
        long offset = Math.floorMod(reporter.hashCode(), Math.min(COLLECTION_JITTER_MILLIS, interval / 2));
        /*
         * 上一窗口起点加一个周期为当前窗口起点，首次采集安排在当前窗口结束之后。
         */
        long currentWindow = lastSealed + interval;
        long initialDelay = currentWindow + interval - now + offset;
        executor.scheduleAtFixedRate(this::collect, initialDelay, interval, TimeUnit.MILLISECONDS);
    }

    /**
     * 将完成事件归到当前时间窗。使用同一把短锁保护封窗与并发完成事件。
     *
     * @param service 请求的目标服务，未知时归到固定维度
     * @param instance 提供方实例身份，消费侧使用当前采集进程身份
     * @param kind 观测位置及事件类型
     * @param result 完成结果分类
     * @param nanos 耗时纳秒数，负数表示无样本
     */
    @Override
    public void record(String service, String instance, Kind kind, Result result, long nanos) {
        if (closed) {
            return;
        }
        String name = limit(service, RpcMonitorWindowRow.SERVICE_LENGTH, UNATTRIBUTED);
        String identity = limit(instance, RpcMonitorWindowRow.INSTANCE_LENGTH, clientInstance);
        synchronized (lock) {
            long start = Math.max(lastSealed + interval, RpcMetricBatch.align(System.currentTimeMillis(), interval));
            Map<Series, WindowCounters> series = open.computeIfAbsent(start, ignored -> new HashMap<>());
            if (open.size() > BUFFER_SIZE) {
                open.pollFirstEntry();
                droppedWindows++;
            }
            Series key = new Series(name, identity, kind);
            if (series.size() >= SERIES_LIMIT && !series.containsKey(key)) {
                key = new Series(OVERFLOW, clientInstance, kind);
            }
            series.computeIfAbsent(key, ignored -> new WindowCounters()).add(result, nanos);
        }
    }

    /**
     * 登记已监听的实例。注销后保留最近一次持久化快照，查询时根据采样时间显示失联。
     *
     * @param instance 本次监听的唯一身份
     * @param snapshot 由后台调用的服务快照读取函数
     * @return 撤销当前登记的动作
     */
    @Override
    public Runnable register(String instance, Supplier<Map<String, NodeHeartbeatInfo>> snapshot) {
        providers.put(instance, snapshot);
        return () -> providers.remove(instance, snapshot);
    }

    /**
     * 周期性封存已完成的窗口并按时间顺序提交；故障时原样保留待重试批次。
     */
    private void collect() {
        try {
            long now = System.currentTimeMillis();
            long current = RpcMetricBatch.align(now, interval);
            Map<Long, Map<Series, WindowCounters>> windows;
            long discarded;
            synchronized (lock) {
                var completed = open.headMap(current, false);
                windows = new TreeMap<>(completed);
                completed.clear();
                discarded = droppedWindows;
                droppedWindows = 0;
                if (current - interval > lastSealed) {
                    lastSealed = current - interval;
                    windows.computeIfAbsent(lastSealed, ignored -> new HashMap<>());
                }
            }
            if (discarded > 0) {
                LOG.warn("RPC 监控采集缓冲区丢弃 {} 个窗口", discarded);
            }
            if (!windows.isEmpty()) {
                List<Instance> snapshots = snapshots(windows, current - interval, now);
                /*
                 * 在释放调用线程的锁后再构建不可变批次，存储端看到的重试内容始终相同。
                 */
                Map<Long, Map<Series, Counters>> sealed = new TreeMap<>();
                windows.forEach((start, values) -> {
                    Map<Series, Counters> samples = new HashMap<>();
                    values.forEach((series, counters) -> samples.put(series, counters.freeze()));
                    sealed.put(start, samples);
                });
                if (pending.size() >= BUFFER_SIZE) {
                    pending.removeFirst();
                    LOG.warn("RPC 监控持久化队列已满，丢弃最早的待写批次");
                }
                pending.addLast(new RpcMetricBatch(environment, reporter, interval, sealed, snapshots));
            }
            while (!pending.isEmpty()) {
                store.write(pending.getFirst());
                pending.removeFirst();
            }
            if (writeFailed) {
                LOG.info("RPC 监控写入已恢复");
                writeFailed = false;
            }
            if (cleanupEnabled && now >= nextCleanup) {
                store.cleanup(environment, now);
                nextCleanup = now + CLEANUP_INTERVAL_MILLIS;
            }
        } catch (Exception e) {
            if (!writeFailed) {
                LOG.warn("RPC 监控存储操作失败，将在后续采集时重试", e);
                writeFailed = true;
            }
        }
    }

    /**
     * 读取实例心跳快照，并在最近一个已完成窗口补齐在线提供方的零调用数据。
     * 采样失败的实例不合成零值，让查询端保留缺口。
     *
     * @param windows 已从调用线程摘除的窗口
     * @param start 最近完成的窗口起点，单位纪元毫秒
     * @param now 快照采集时间，单位纪元毫秒
     * @return 可重复写入的实例快照集合
     */
    private List<Instance> snapshots(Map<Long, Map<Series, WindowCounters>> windows, long start, long now) {
        List<Instance> snapshots = new ArrayList<>();
        for (var provider : providers.entrySet()) {
            String identity = provider.getKey();
            try {
                for (var service : provider.getValue().get().entrySet()) {
                    NodeHeartbeatInfo node = service.getValue();
                    String name = limit(service.getKey(), RpcMonitorWindowRow.SERVICE_LENGTH, UNATTRIBUTED);
                    snapshots.add(new Instance(name, identity, node.getHost(), node.getPort(), node.getStartupTime(),
                            now, now + STALE_INTERVALS * interval, node.isDisabled() ? InstanceStatus.DISABLED
                                    : InstanceStatus.valueOf(node.getServerStatus().name()),
                            node.getWeight(), node.getConn(), node.getCpuUsage(), node.getJvmCpuUsage(),
                            node.getMemoryUsage(), node.getJvmMemoryUsage(), node.getDiskUsage(),
                            node.getProtocols() == null ? List.of() : node.getProtocols(),
                            node.getVersions() == null ? List.of() : List.copyOf(node.getVersions())));
                    if (node.getStartupTime() <= start && windows.containsKey(start)) {
                        windows.get(start).computeIfAbsent(new Series(name, identity, Kind.SERVER),
                                ignored -> new WindowCounters());
                    }
                }
            } catch (RuntimeException e) {
                LOG.warn("RPC 监控实例快照采集失败，实例 {}", identity, e);
            }
        }
        return snapshots;
    }

    /**
     * 约束监控字段的长度。截断时避免产生半个 UTF-16 代理字符。
     *
     * @param value 可空的原始值
     * @param max 数据库字段最大长度
     * @param fallback 固定缺省值
     * @return 非空的可持久化文本
     */
    private static String limit(String value, int max, String fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        if (value.length() <= max) {
            return value;
        }
        return value.substring(0, Character.isHighSurrogate(value.charAt(max - 1)) ? max - 1 : max);
    }

    /**
     * 容器关闭时停止后台采集及写库任务，未提交的内存窗口随进程退出释放。
     */
    @Override
    public void close() {
        closed = true;
        executor.shutdownNow();
    }

    /**
     * 活跃窗口内的可变计数，由外层锁保护。窗口移交后台线程后才封存为写入模型。
     */
    private static final class WindowCounters {
        private long calls;
        private long successes;
        private long durationSamples;
        private long durationNanos;
        private long timeouts;
        private long notSent;
        private long unknownResults;
        private long noProvider;
        private long rejected;
        private long decodeFailures;
        private long writeFailures;

        /**
         * 累加一次完成事件。通用失败只增加调用总数，保留原有失败口径。
         *
         * @param result 本次调用的完成状态
         * @param nanos 本次耗时，单位纳秒，负数表示无耗时样本
         */
        void add(Result result, long nanos) {
            calls++;
            if (nanos >= 0) {
                durationSamples++;
                durationNanos += nanos;
            }
            switch (result) {
                case SUCCESS -> successes++;
                case TIMEOUT -> timeouts++;
                case NOT_SENT -> notSent++;
                case UNKNOWN -> unknownResults++;
                case NO_PROVIDER -> noProvider++;
                case REJECTED -> rejected++;
                case DECODE -> decodeFailures++;
                case WRITE_FAILURE -> writeFailures++;
                case FAILURE -> {
                    /*
                     * 通用失败可由完成数减成功数和其他已分类失败数得到。
                     */
                }
            }
        }

        /**
         * 将已分离的窗口计数转换为存储侧可共享的不可变对象。
         *
         * @return 当前窗口中的调用数和耗时累计值
         */
        Counters freeze() {
            return new Counters(calls, successes, durationSamples, durationNanos, timeouts, notSent, unknownResults,
                    noProvider, rejected, decodeFailures, writeFailures);
        }
    }
}
