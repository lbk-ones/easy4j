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
package io.github.lbkones.redis;

import io.github.lbkones.base.properties.EjSysProperties;
import io.github.lbkones.context.api.cache.RedisMonitorQuery;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.time.SystemClock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.connection.RedisConnectionFactory;

import java.lang.ref.WeakReference;
import java.math.BigInteger;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

import static io.github.lbkones.redis.RedisCacheObservation.Metric.*;

/**
 * 为当前应用保留有界的 Redis 和业务缓存历史。
 * 两条采样任务分别执行，连接异常或缓慢时业务计数仍可采样。由 Spring 关闭执行器。
 */
final class RedisMonitorService implements RedisMonitorQuery, AutoCloseable {
    private static final int MAX_CACHES = 128;
    private static final int MAX_SAMPLES = 361;
    private static final List<String> INFO_FIELDS = List.of(
            "redis_version", "redis_mode", "uptime_in_seconds", "role", "used_memory", "used_memory_peak",
            "used_memory_rss", "maxmemory", "maxmemory_policy", "mem_fragmentation_ratio",
            "keyspace_hits", "keyspace_misses", "instantaneous_ops_per_sec", "connected_clients",
            "blocked_clients", "maxclients", "evicted_keys", "expired_keys", "total_connections_received",
            "total_net_input_bytes", "total_net_output_bytes", "total_error_replies", "rejected_connections"
    );
    private static final Map<String, String> RATE_FIELDS = Map.of(
            "evictedPerSecond", "evicted_keys", "expiredPerSecond", "expired_keys",
            "inputBytesPerSecond", "total_net_input_bytes", "outputBytesPerSecond", "total_net_output_bytes",
            "errorsPerSecond", "total_error_replies", "rejectedPerSecond", "rejected_connections",
            "connectionsPerSecond", "total_connections_received"
    );
    private static final RedisCacheObservation.Metric[] METRICS = RedisCacheObservation.Metric.values();

    private final ObjectProvider<RedisConnectionFactory> factories;
    private final EjSysProperties settings;
    private final boolean enabled;
    private final long intervalMillis;
    private final long retentionMillis;
    private final LongSupplier clock;
    private final ScheduledExecutorService nativeSampler;
    private final ScheduledExecutorService cacheSampler;
    private final Map<String, WeakReference<RedisCacheObservation>> registry = new ConcurrentHashMap<>();
    private final ArrayDeque<NativeSample> nativeHistory = new ArrayDeque<>();
    private final ArrayDeque<CacheSample> cacheHistory = new ArrayDeque<>();
    private long sequence;

    /**
     * 根据本应用配置创建采样器。各采样器独占执行线程和历史队列。
     *
     * @param factories 所属应用提供的 Redis 连接工厂，允许缺失
     * @param settings Easy4j 统一绑定的配置
     */
    RedisMonitorService(ObjectProvider<RedisConnectionFactory> factories, EjSysProperties settings) {
        this(factories, settings, SystemClock::now);
    }

    /**
     * 创建使用指定时间源的采样器，供固定时间窗口及重启场景验证。
     *
     * @param factories 所属应用提供的连接工厂
     * @param settings 统一绑定的 Redis 监控配置
     * @param clock 返回纪元毫秒的时间源
     */
    RedisMonitorService(ObjectProvider<RedisConnectionFactory> factories, EjSysProperties settings, LongSupplier clock) {
        this.factories = factories;
        this.settings = settings;
        this.clock = clock;
        var properties = settings.getRedisMonitor();
        enabled = properties.getEnabled() == null ? settings.getConsole().isEnabled() : properties.getEnabled();
        intervalMillis = interval(properties.getInterval());
        retentionMillis = Math.max(intervalMillis, Math.min(Duration.ofHours(1).toMillis(),
                properties.getRetention().toMillis()));
        nativeSampler = enabled ? Easy4jThreads.newSingleThreadScheduledExecutor("easy4j-redis-node-", true) : null;
        cacheSampler = enabled ? Easy4jThreads.newSingleThreadScheduledExecutor("easy4j-redis-cache-", true) : null;
    }

    /**
     * 约束采样周期，以确定采集开销和历史点数。
     *
     * @param interval 配置读取的采样周期
     * @return 一秒至五分钟之间的实际周期，单位为毫秒
     */
    private static long interval(Duration interval) {
        return Math.max(1_000L, Math.min(Duration.ofMinutes(5).toMillis(), interval.toMillis()));
    }

    /**
     * 启动相互独立的串行采样循环。控制台仅查询快照。
     */
    void start() {
        if (enabled) {
            nativeSampler.scheduleWithFixedDelay(this::sampleNative, 0, intervalMillis, TimeUnit.MILLISECONDS);
            cacheSampler.scheduleWithFixedDelay(this::sampleCaches, 0, intervalMillis, TimeUnit.MILLISECONDS);
        }
    }

    /**
     * 登记缓存，弱引用让短生命周期实例可以回收。登记表限制最大维度。
     *
     * @param observation 缓存持有的本地统计
     * @return 成功登记时返回 true
     */
    synchronized boolean register(RedisCacheObservation observation) {
        if (!enabled) {
            return false;
        }
        registry.values().removeIf(reference -> reference.get() == null);
        if (registry.size() >= MAX_CACHES) {
            return false;
        }
        registry.put(Long.toString(++sequence), new WeakReference<>(observation));
        return true;
    }

    /**
     * 保存本次 Redis 探测结果，包含连接或权限异常。
     */
    void sampleNative() {
        NativeSample sample = readNative();
        append(nativeHistory, sample, sample.node().sampledAt());
    }

    /**
     * 读取当前应用已启用的 Redis 连接和白名单字段，连接由本次调用关闭。
     *
     * @return 单次节点快照及用于区分重启的身份
     */
    private NativeSample readNative() {
        if (!settings.isRedisEnable()) {
            return nativeSample("disabled", null, null);
        }
        try {
            RedisConnectionFactory factory = factories.getIfUnique();
            if (factory == null) {
                return nativeSample("unconfigured", null, null);
            }
            try (var connection = factory.getConnection()) {
                long start = SystemClock.nanoTime();
                if (!"PONG".equals(connection.ping())) {
                    return nativeSample("offline", null, null);
                }
                double pingMillis = (SystemClock.nanoTime() - start) / 1_000_000.0;
                try {
                    Properties info = connection.serverCommands().info();
                    return nativeSample(info == null || info.isEmpty() ? "infoUnavailable" : "ready", pingMillis, info);
                } catch (RuntimeException error) {
                    return nativeSample("infoUnavailable", pingMillis, null);
                }
            }
        } catch (RuntimeException error) {
            return nativeSample("offline", null, null);
        }
    }

    /**
     * 生成白名单快照。数据库分布只返回原生 keyspace 摘要。
     *
     * @param status 当前采集状态
     * @param latency PING 往返时间，可为空
     * @param info Redis 原生统计，可为空
     * @return 不含连接凭据的节点快照
     */
    private NativeSample nativeSample(String status, Double latency, Properties info) {
        Map<String, String> fields = new LinkedHashMap<>();
        if (info != null) {
            INFO_FIELDS.forEach(field -> {
                String value = info.getProperty(field);
                if (value != null) {
                    fields.put(field, value);
                }
            });
            for (int db = 0; db < 64; db++) {
                String name = "db" + db;
                String value = info.getProperty(name);
                if (value != null) {
                    fields.put(name, value);
                }
            }
        }
        return new NativeSample(new Node(status, clock.getAsLong(), latency, Map.copyOf(fields)),
                info == null ? null : info.getProperty("run_id"));
    }

    /**
     * 采样已登记的普通缓存和降级缓存，独立于 Redis 可达性。
     */
    void sampleCaches() {
        Map<String, RedisCacheObservation.Snapshot> values = new LinkedHashMap<>();
        registry.forEach((id, reference) -> {
            RedisCacheObservation observation = reference.get();
            if (observation != null) {
                values.put(id, observation.snapshot());
            }
        });
        long now = clock.getAsLong();
        append(cacheHistory, new CacheSample(now, Map.copyOf(values)), now);
    }

    /**
     * 保存历史点并限制两次采样间可访问的内容。
     *
     * @param <T> 快照类型
     * @param history 当前采样线程拥有的队列
     * @param sample 新样本
     * @param now 样本时间，单位为纪元毫秒
     */
    private <T extends Sample> void append(ArrayDeque<T> history, T sample, long now) {
        synchronized (history) {
            history.addLast(sample);
            while (history.size() > MAX_SAMPLES || now - history.getFirst().time() > retentionMillis) {
                history.removeFirst();
            }
        }
    }

    /**
     * 读取当前应用的窗口。节点和缓存历史可以具有不同的采样时间。
     *
     * @param minutes 时间范围，可为空，限一至六十分钟
     * @param cacheId 缓存标识，为空时显示全部应用缓存趋势
     * @return 包含区间统计、缓存列表和趋势的视图
     */
    @Override
    public Report report(Integer minutes, String cacheId) {
        long now = clock.getAsLong();
        if (!enabled) {
            return new Report(false, "Redis 监控采样未启用", intervalMillis, now, null,
                    Map.of(), Map.of(), 0, List.of(), List.of(), List.of());
        }
        long from = now - TimeUnit.MINUTES.toMillis(minutes == null ? 15 : Math.max(1, Math.min(60, minutes)));
        List<NativeSample> nativeSamples = window(nativeHistory, from, now);
        List<CacheSample> cacheSamples = window(cacheHistory, from, now);
        Node node = nativeSamples.isEmpty() ? null : nativeSamples.get(nativeSamples.size() - 1).node();
        if (node != null && now - node.sampledAt() > intervalMillis * 3) {
            node = new Node("stale", node.sampledAt(), node.latencyMillis(), node.info());
        }

        List<Point> instanceTrend = new ArrayList<>();
        NativeWindow instance = new NativeWindow();
        NativeSample previous = null;
        for (NativeSample sample : nativeSamples) {
            var point = new NativeWindow();
            point.sample(previous, sample, intervalMillis);
            instance.merge(point);
            instanceTrend.add(new Point(sample.time(), sample.node().status(), point.metrics()));
            previous = sample;
        }

        var cacheWindow = new CacheWindow();
        List<Point> cacheTrend = cacheWindow.collect(cacheSamples, cacheId, intervalMillis);
        List<Cache> caches = cacheWindow.caches(cacheSamples);
        int open = (int) caches.stream().filter(cache -> "open".equals(cache.circuit())
                || "probing".equals(cache.circuit())).count();
        return new Report(true, null, intervalMillis, now, node, instance.metrics(), cacheWindow.metrics(),
                open, caches, List.copyOf(instanceTrend), cacheTrend);
    }

    /**
     * 从有界历史中读取查询区间的快照。
     *
     * @param <T> 样本类型
     * @param history 采样队列
     * @param from 区间开始纪元毫秒
     * @param now 区间结束纪元毫秒
     * @return 按采样顺序排列的快照副本
     */
    private static <T extends Sample> List<T> window(ArrayDeque<T> history, long from, long now) {
        synchronized (history) {
            return history.stream().filter(sample -> sample.time() >= from && sample.time() <= now).toList();
        }
    }

    /**
     * 随应用关闭两个采样器，释放占用的资源。
     */
    @Override
    public void close() {
        if (enabled) {
            nativeSampler.shutdownNow();
            cacheSampler.shutdownNow();
        }
    }

    /**
     * 有界历史共同使用的采样时间。
     */
    private interface Sample {
        /**
         * 读取采样时间。
         *
         * @return 纪元毫秒
         */
        long time();
    }

    /**
     * Redis 节点内部样本，保留进程身份以检查重启。
     *
     * @param node 可查询的节点状态
     * @param runId Redis 进程身份
     */
    private record NativeSample(Node node, String runId) implements Sample {
        /**
         * 返回节点采样时间。
         *
         * @return 纪元毫秒
         */
        @Override
        public long time() {
            return node.sampledAt();
        }
    }

    /**
     * 应用内缓存的累计样本。
     *
     * @param time 纪元毫秒
     * @param snapshots 以缓存登记标识索引的统计
     */
    private record CacheSample(long time, Map<String, RedisCacheObservation.Snapshot> snapshots) implements Sample {
    }

    /**
     * 聚合 Redis 样本中同一进程的连续增量，指示器保留区间结束点。
     */
    private static final class NativeWindow {
        private final Map<String, Double> gauges = new LinkedHashMap<>();
        private final Map<String, BigInteger> deltas = new LinkedHashMap<>();
        private final Map<String, Long> millis = new LinkedHashMap<>();
        private BigInteger hits = BigInteger.ZERO;
        private BigInteger reads = BigInteger.ZERO;

        /**
         * 采集当前瞬时值以及相邻样本间可比较的累计增量。
         *
         * @param before 上一个节点样本，可为空
         * @param current 当前节点样本
         * @param intervalMillis 预期采样周期
         */
        void sample(NativeSample before, NativeSample current, long intervalMillis) {
            Node node = current.node();
            if (node.latencyMillis() != null) {
                gauges.put("pingMillis", node.latencyMillis());
            }
            BigInteger memory = count(node, "used_memory");
            BigInteger limit = count(node, "maxmemory");
            if (memory != null) {
                gauges.put("memoryBytes", memory.doubleValue());
                if (limit != null && limit.signum() > 0) {
                    gauges.put("memoryRatio", memory.doubleValue() / limit.doubleValue());
                }
            }
            BigInteger qps = count(node, "instantaneous_ops_per_sec");
            if (qps != null) {
                gauges.put("qps", qps.doubleValue());
            }
            if (before == null || !"ready".equals(before.node().status()) || !"ready".equals(node.status())
                    || !Objects.equals(before.runId(), current.runId())) {
                return;
            }
            long period = current.time() - before.time();
            if (period <= 0 || period > intervalMillis * 3 || delta(before.node(), node, "uptime_in_seconds") == null) {
                return;
            }
            BigInteger hitDelta = delta(before.node(), node, "keyspace_hits");
            BigInteger missDelta = delta(before.node(), node, "keyspace_misses");
            if (hitDelta != null && missDelta != null) {
                hits = hitDelta;
                reads = hitDelta.add(missDelta);
            }
            RATE_FIELDS.forEach((metric, field) -> {
                BigInteger delta = delta(before.node(), node, field);
                if (delta != null) {
                    deltas.put(metric, delta);
                    millis.put(metric, period);
                }
            });
        }

        /**
         * 将当前区间的统计合并到查询窗口。
         *
         * @param sample 一个采样间隔的分子、分母和瞬时值
         */
        void merge(NativeWindow sample) {
            gauges.clear();
            gauges.putAll(sample.gauges);
            hits = hits.add(sample.hits);
            reads = reads.add(sample.reads);
            sample.deltas.forEach((key, value) -> deltas.merge(key, value, BigInteger::add));
            sample.millis.forEach((key, value) -> millis.merge(key, value, Long::sum));
        }

        /**
         * 换算各指标及单位，零分母时省略比例。
         *
         * @return 原生窗口速率和最新瞬时值
         */
        Map<String, Double> metrics() {
            Map<String, Double> result = new LinkedHashMap<>(gauges);
            if (reads.signum() > 0) {
                result.put("hitRatio", hits.doubleValue() / reads.doubleValue());
            }
            deltas.forEach((key, value) -> result.put(key, value.doubleValue() * 1_000 / millis.get(key)));
            return Map.copyOf(result);
        }

        /**
         * 读取 Redis 报告的非负整数。
         *
         * @param node 节点样本
         * @param name 白名单中的字段名
         * @return 数值，缺少字段或格式不受支持时为空
         */
        private static BigInteger count(Node node, String name) {
            String raw = node.info().get(name);
            if (raw == null || raw.length() > 20) {
                return null;
            }
            try {
                var value = new BigInteger(raw);
                return value.signum() < 0 ? null : value;
            } catch (NumberFormatException error) {
                return null;
            }
        }

        /**
         * 计算两个可比较样本间的增量。
         *
         * @param before 基线节点样本
         * @param after 结束节点样本
         * @param name 白名单中的计数字段
         * @return 非负增量，字段缺失或计数倒退时为空
         */
        private static BigInteger delta(Node before, Node after, String name) {
            BigInteger first = count(before, name);
            BigInteger last = count(after, name);
            return first != null && last != null && last.compareTo(first) >= 0 ? last.subtract(first) : null;
        }
    }

    /**
     * 业务缓存按同一实例的相邻样本计算窗口统计。
     */
    private static final class CacheWindow {
        private final Map<String, long[]> totals = new LinkedHashMap<>();
        private final Map<String, Long> periods = new LinkedHashMap<>();
        private final long[] aggregate = new long[METRICS.length];
        private long totalMillis;

        /**
         * 合并各区间，并返回选择范围的曲线点。
         *
         * @param samples 查询窗口内的快照
         * @param selected 筛选的缓存标识，为空时聚合
         * @param intervalMillis 预期采样周期
         * @return 查询范围的业务趋势
         */
        List<Point> collect(List<CacheSample> samples, String selected, long intervalMillis) {
            CacheSample before = null;
            List<Point> points = new ArrayList<>();
            for (CacheSample sample : samples) {
                long period = before == null ? 0 : sample.time() - before.time();
                long[] point = new long[METRICS.length];
                boolean valid = false;
                if (period > 0 && period <= intervalMillis * 3) {
                    valid = collectInterval(before, sample, period, selected, point);
                }
                points.add(new Point(sample.time(), valid ? "ready" : "baseline",
                        valid ? cacheMetrics(point, period) : Map.of()));
                before = sample;
            }
            return List.copyOf(points);
        }

        /**
         * 将可比较的缓存观测计数合并到区间、各缓存及全应用窗口。
         *
         * @param before 区间起点
         * @param after 区间终点
         * @param period 区间实际毫秒数
         * @param selected 当前趋势筛选，可为空
         * @param point 当前趋势点计数
         * @return 当前趋势点包含有效区间时返回 true
         */
        private boolean collectInterval(CacheSample before, CacheSample after, long period, String selected, long[] point) {
            boolean present = false;
            boolean pointPresent = false;
            for (var entry : after.snapshots().entrySet()) {
                String id = entry.getKey();
                var initial = before.snapshots().get(id);
                if (initial == null) {
                    continue;
                }
                long[] begin = initial.counts();
                long[] end = entry.getValue().counts();
                long[] total = totals.computeIfAbsent(id, key -> new long[METRICS.length]);
                boolean include = selected == null || selected.equals(id);
                for (int index = 0; index < end.length; index++) {
                    long delta = Math.max(0, end[index] - begin[index]);
                    total[index] += delta;
                    aggregate[index] += delta;
                    if (include) {
                        point[index] += delta;
                    }
                }
                present = true;
                pointPresent |= include;
                periods.merge(id, period, Long::sum);
            }
            if (present) {
                totalMillis += period;
            }
            return pointPresent;
        }

        /**
         * 展示最近登记缓存及其窗口指标。
         *
         * @param samples 查询区间内的缓存样本
         * @return 按缓存名称排列的列表
         */
        List<Cache> caches(List<CacheSample> samples) {
            if (samples.isEmpty()) {
                return List.of();
            }
            return samples.get(samples.size() - 1).snapshots().entrySet().stream().map(entry -> {
                String id = entry.getKey();
                var snapshot = entry.getValue();
                long[] values = totals.get(id);
                Map<String, Long> counts = new LinkedHashMap<>();
                if (values != null) {
                    for (var metric : METRICS) {
                        counts.put(metric.name(), values[metric.ordinal()]);
                    }
                }
                return new Cache(id, snapshot.name(), snapshot.type(), snapshot.circuit(), Map.copyOf(counts),
                        values == null ? Map.of() : cacheMetrics(values, periods.get(id)));
            }).sorted(Comparator.comparing(Cache::name).thenComparing(Cache::id)).toList();
        }

        /**
         * 返回全部应用缓存的窗口统计。
         *
         * @return 聚合后计算的比例、速率和平均耗时
         */
        Map<String, Double> metrics() {
            return totalMillis == 0 ? Map.of() : cacheMetrics(aggregate, totalMillis);
        }

        /**
         * 从共同口径的窗口计数计算比例和平均值。
         *
         * @param counts 当前窗口计数
         * @param elapsedMillis 窗口中有效区间的总长
         * @return 可用指标，分母为零时省略
         */
        private static Map<String, Double> cacheMetrics(long[] counts, long elapsedMillis) {
            Map<String, Double> result = new LinkedHashMap<>();
            long hits = counts[HIT.ordinal()] + counts[EMPTY_HIT.ordinal()];
            long loads = counts[LOAD.ordinal()];
            result.put("loadPerSecond", loads * 1_000.0 / elapsedMillis);
            ratio(result, "hitRatio", hits, hits + counts[MISS.ordinal()]);
            ratio(result, "loadRatio", loads, counts[ELIGIBLE.ordinal()]);
            ratio(result, "loadErrorRatio", counts[LOAD_ERROR.ordinal()], counts[LOAD_DONE.ordinal()]);
            ratio(result, "loadMillis", counts[LOAD_NANOS.ordinal()] / 1_000_000.0, counts[LOAD_DONE.ordinal()]);
            ratio(result, "queryMillis", counts[CALL_NANOS.ordinal()] / 1_000_000.0, counts[CALL_DONE.ordinal()]);
            ratio(result, "readMillis", counts[REDIS_READ_NANOS.ordinal()] / 1_000_000.0,
                    counts[REDIS_READ_COUNT.ordinal()]);
            ratio(result, "writeMillis", counts[WRITE_NANOS.ordinal()] / 1_000_000.0,
                    counts[REDIS_WRITE_COUNT.ordinal()]);
            return Map.copyOf(result);
        }

        /**
         * 保存具备样本的派生指标。
         *
         * @param result 目标指标映射
         * @param key 指标名称
         * @param numerator 分子
         * @param denominator 分母
         */
        private static void ratio(Map<String, Double> result, String key, double numerator, long denominator) {
            if (denominator > 0) {
                result.put(key, numerator / denominator);
            }
        }
    }
}
