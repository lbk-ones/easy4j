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
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY StringIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.lbkones.redis;

import io.github.lbkones.pure.time.SystemClock;
import io.github.lbkones.context.AutoRegisterContext;
import io.github.lbkones.context.Easy4jContext;
import io.github.lbkones.context.api.cache.RedisEasy4jCache;
import org.springframework.data.redis.connection.RedisClusterConnection;
import org.springframework.data.redis.connection.SetCondition;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.types.Expiration;
import org.springframework.data.redis.serializer.RedisSerializer;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.function.Supplier;

import static io.github.lbkones.redis.RedisCacheObservation.Metric.*;

/**
 * 基于 Redis 的普通缓存。应用可选择在未命中时加载数据，
 * 监控只记录既有读写和加载路径。Redis 模板的连接生命周期由容器负责。
 */
public class RedisEasy4jCacheImpl extends RedisEasy4jCache implements AutoRegisterContext {

    private final String name;
    private final RedisTemplate<String, Object> redisTemplate;
    private final Duration defaultExpiration;
    private final DefaultCacheStats stats = new DefaultCacheStats();
    private final RedisCacheObservation observation;

    /**
     * 创建没有默认过期时间的 Redis 缓存。
     *
     * @param name 应用内的缓存名称
     * @param redisTemplate 应用配置的 Redis 模板
     */
    public RedisEasy4jCacheImpl(String name, RedisTemplate<String, Object> redisTemplate) {
        this(name, redisTemplate, null);
    }

    /**
     * 创建 Redis 缓存并配置对默认写入适用的过期时间。
     *
     * @param name 应用内的缓存名称
     * @param redisTemplate 应用配置的 Redis 模板
     * @param defaultExpiration 默认 TTL，为空时不设置过期时间
     */
    public RedisEasy4jCacheImpl(String name, RedisTemplate<String, Object> redisTemplate, Duration defaultExpiration) {
        this.name = name;
        this.redisTemplate = redisTemplate;
        this.defaultExpiration = defaultExpiration;
        this.observation = new RedisCacheObservation(name, "standard");
    }

    /**
     * 将缓存登记到创建该 Bean 的应用上下文。
     *
     * @param monitor 所属应用的监控服务，为空时仅保留原有缓存统计
     */
    void bindMonitor(RedisMonitorService monitor) {
        observation.bind(monitor);
    }

    @Override
    public String getName() {
        return name;
    }

    /**
     * 读取单个键，并记录一次命中、缺失或 Redis 错误。
     *
     * @param key 业务键
     * @return 缓存值，缺失时为 null
     */
    @Override
    public Object get(String key) {
        return observation.measureCall(() -> read(key, false));
    }

    /**
     * 读取单个键，区分调用方是否可在未命中时加载值。
     *
     * @param key 业务键
     * @param eligible 是否存在查询加载入口
     * @return 缓存值，缺失时为 null
     */
    private Object read(String key, boolean eligible) {
        stats.incrementRequestCount();
        Long start = observation.start();
        Object value;
        try {
            value = redisTemplate.opsForValue().get(key);
        } catch (RuntimeException error) {
            observation.read(start, 0, 0, 0, 1, 0, eligible ? 1 : 0);
            throw error;
        }
        if (value != null) {
            stats.incrementHitCount();
        } else {
            stats.incrementMissCount();
        }
        observation.read(start, value == null ? 0 : 1, 0, value == null ? 1 : 0, 0, 0, eligible ? 1 : 0);
        return value;
    }

    @Override
    public Optional<Object> getOptional(String key) {
        return Optional.ofNullable(get(key));
    }

    /**
     * 读取单个键，未命中时调用加载函数并回填非空结果。
     *
     * @param key 业务键
     * @param valueLoader 未命中时调用的加载函数
     * @return 缓存或加载函数返回的值，可为空
     */
    @Override
    public Object get(String key, Callable<Object> valueLoader) {
        return observation.measureCall(() -> readWithLoader(key, valueLoader));
    }

    /**
     * 将单条读取、回源和回填拆开计数。
     *
     * @param key 业务键
     * @param valueLoader 缓存未命中时加载数据
     * @return 缓存值或加载结果，可为空
     */
    private Object readWithLoader(String key, Callable<Object> valueLoader) {
        Object value = read(key, valueLoader != null);
        if (value != null) {
            return value;
        }

        try {
            value = load(valueLoader);
            if (value != null) {
                writeValue(key, value, defaultExpiration, BACKFILL);
            }
            return value;
        } catch (Exception e) {
            throw new RuntimeException("Failed to load value for key: " + key, e);
        }
    }

    /**
     * 记录加载函数本身的耗时和结果，Redis 回填由调用方另行计数。
     *
     * @param loader 实际加载函数
     * @return 加载所得结果，可为空
     * @throws Exception 加载函数抛出的原异常
     */
    private Object load(Callable<Object> loader) throws Exception {
        Long measured = observation.beginLoad(LOAD_MISS);
        long started = SystemClock.nanoTime();
        try {
            Object value = loader.call();
            stats.recordLoadTime(SystemClock.nanoTime() - started);
            observation.loaded(measured, value == null, false);
            return value;
        } catch (Exception error) {
            observation.loaded(measured, false, true);
            throw error;
        }
    }

    @Override
    public Object getOrDefault(String key, Object defaultValue) {
        Object value = get(key);
        return value != null ? value : defaultValue;
    }

    /**
     * 按首次出现顺序去重，再按同一顺序映射 Redis 的批量结果。
     *
     * @param keys 待查的键集合，可为空
     * @return 命中的键值映射
     */
    @Override
    public Map<String, Object> getAll(Collection<String> keys) {
        return keys == null || keys.isEmpty() ? Collections.emptyMap() : observation.measureCall(() -> readAll(keys, false));
    }

    /**
     * 批量读写使用同一组有序去重键，计数按实际查找项汇总。
     *
     * @param keys 待查的键集合，可为空
     * @param eligible 是否存在批量加载入口
     * @return 命中的键值映射，带加载函数的调用可追加结果
     */
    private Map<String, Object> readAll(Collection<String> keys, boolean eligible) {
        if (keys == null || keys.isEmpty()) {
            return Collections.emptyMap();
        }

        var uniqueKeys = new LinkedHashSet<>(keys);
        int count = uniqueKeys.size();
        stats.incrementRequestCount(count);
        Long started = observation.start();
        List<Object> values;
        try {
            values = redisTemplate.opsForValue().multiGet(uniqueKeys);
        } catch (RuntimeException error) {
            observation.read(started, 0, 0, 0, count, 0, eligible ? count : 0);
            throw error;
        }

        Map<String, Object> result = new HashMap<>();
        if (values != null) {
            var iterator = uniqueKeys.iterator();
            for (Object value : values) {
                if (!iterator.hasNext()) {
                    break;
                }
                String key = iterator.next();
                if (value != null) {
                    result.put(key, value);
                }
            }
        }
        int hitCount = result.size();
        stats.incrementHitCount(hitCount);
        stats.incrementMissCount(count - hitCount);
        observation.read(started, hitCount, 0, count - hitCount, 0, 0, eligible ? count : 0);
        return result;
    }

    /**
     * 批量读取，每个实际缺失的键单独加载，回填非空结果。
     *
     * @param keys 待查的键集合，可为空
     * @param valueMapper 为单个缓存缺失键提供数据
     * @return 合并后的非空缓存和加载结果
     */
    @Override
    public Map<String, Object> getAll(Collection<String> keys, Function<String, Object> valueMapper) {
        if (keys == null || keys.isEmpty()) {
            return Collections.emptyMap();
        }
        return observation.measureCall(() -> readAllWithLoader(keys, valueMapper));
    }

    /**
     * 对缺失键独立执行加载，合并缓存结果并批量回填。
     *
     * @param keys 非空、非空集合的业务键
     * @param valueMapper 提供单个键的数据
     * @return 查询到的非空结果
     */
    private Map<String, Object> readAllWithLoader(Collection<String> keys, Function<String, Object> valueMapper) {
        Map<String, Object> result = readAll(keys, valueMapper != null);
        Map<String, Object> loaded = new LinkedHashMap<>();
        for (String key : new LinkedHashSet<>(keys)) {
            if (!result.containsKey(key)) {
                try {
                    Object value = load(() -> valueMapper.apply(key));
                    if (value != null) {
                        loaded.put(key, value);
                    }
                } catch (RuntimeException error) {
                    throw error;
                } catch (Exception error) {
                    throw new IllegalStateException("缓存批量加载失败", error);
                }
            }
        }
        writeValues(loaded, defaultExpiration, BACKFILL);
        result.putAll(loaded);
        return result;
    }

    @Override
    public void put(String key, Object value) {
        put(key, value, defaultExpiration);
    }

    /**
     * 写入缓存并使用指定的过期时间，空值按失效处理。
     *
     * @param key 业务键
     * @param value 缓存值，可为空
     * @param ttl 正数时设置过期时间
     */
    @Override
    public void put(String key, Object value, Duration ttl) {
        if (value == null) {
            evict(key);
            return;
        }

        writeValue(key, value, ttl, WRITE);
    }

    /**
     * 按来源区分主动写入和加载回填。
     *
     * @param key 待写的业务键
     * @param value 非空缓存值
     * @param ttl 过期时间，可为空
     * @param action 主动写入或回填
     */
    private void writeValue(String key, Object value, Duration ttl, RedisCacheObservation.Metric action) {
        measureMutation(action, 1, () -> {
            /*
             * 由 Redis 同时保存值和过期时间，避免写入与单独设置过期时间之间断线产生永久键。
             */
            if (ttl != null && !ttl.isNegative() && !ttl.isZero()) {
                redisTemplate.opsForValue().set(key, value, ttl);
            } else {
                redisTemplate.opsForValue().set(key, value);
            }
            stats.incrementPutCount();
            return true;
        });
    }

    @Override
    public void putAll(Map<String, Object> entries) {
        putAll(entries, defaultExpiration);
    }

    /**
     * 用指定过期时间批量写入映射中的非空值。
     *
     * @param entries 待写入的键值映射，可为空
     * @param ttl 正数时设置过期时间
     */
    @Override
    public void putAll(Map<String, Object> entries, Duration ttl) {
        writeValues(entries, ttl, WRITE);
    }

    /**
     * 批量写入非空值，按完成的批次统计写入项数。单机使用同一事务，集群按键写入。
     *
     * @param entries 待写入的键和值，可为空
     * @param ttl 过期时间，可为空
     * @param action 主动写入或回填
     */
    private void writeValues(Map<String, Object> entries, Duration ttl, RedisCacheObservation.Metric action) {
        if (entries == null || entries.isEmpty()) {
            return;
        }

        Map<String, Object> nonNullEntries = new HashMap<>();
        for (Map.Entry<String, Object> entry : entries.entrySet()) {
            if (entry.getValue() != null) {
                nonNullEntries.put(entry.getKey(), entry.getValue());
            }
        }

        if (!nonNullEntries.isEmpty()) {
            measureMutation(action, nonNullEntries.size(), () -> {
                /*
                 * Redis 7 的 MSET 不接受 TTL。无期限的批次沿用原命令，有期限的批次用带过期时间的 SET。
                 */
                if (ttl != null && !ttl.isNegative() && !ttl.isZero()) {
                    writeExpiringBatch(nonNullEntries, ttl);
                } else {
                    redisTemplate.opsForValue().multiSet(nonNullEntries);
                }
                stats.incrementPutCount(nonNullEntries.size());
                return true;
            });
        }
    }

    /**
     * 先按模板序列化整批键值，避免部分写入后才发现某个对象不可序列化。
     * 单机保持整批可见性，集群可能跨槽，仅保证各键与过期时间一起生效。
     *
     * @param entries 已剔除空值的非空批次
     * @param ttl 所有条目的正过期时间
     * @throws RuntimeException 序列化或 Redis 写入失败时保留原始异常
     */
    @SuppressWarnings("unchecked")
    private void writeExpiringBatch(Map<String, Object> entries, Duration ttl) {
        var keys = (RedisSerializer<String>) redisTemplate.getKeySerializer();
        var values = (RedisSerializer<Object>) redisTemplate.getValueSerializer();
        var batch = new LinkedHashMap<byte[], byte[]>();
        entries.forEach((key, value) -> batch.put(keys.serialize(key), values.serialize(value)));
        var expiration = Expiration.from(ttl);
        redisTemplate.execute((RedisCallback<Void>) connection -> {
            /*
             * 连接由模板借还。已有流水线或事务由外层完成，不能提交或丢弃调用方的命令。
             */
            boolean ownTransaction = !(connection instanceof RedisClusterConnection)
                    && !connection.isQueueing() && !connection.isPipelined();
            if (ownTransaction) {
                connection.multi();
            }
            try {
                var commands = connection.stringCommands();
                batch.forEach((key, value) -> commands.set(key, value, SetCondition.upsert(), expiration));
                if (ownTransaction) {
                    connection.exec();
                }
            } catch (RuntimeException failure) {
                if (ownTransaction && connection.isQueueing()) {
                    try {
                        connection.discard();
                    } catch (RuntimeException cleanup) {
                        failure.addSuppressed(cleanup);
                    }
                }
                throw failure;
            }
            return null;
        });
    }

    @Override
    public boolean putIfAbsent(String key, Object value) {
        return putIfAbsent(key, value, defaultExpiration);
    }

    /**
     * 当键不存在时尝试写入非空值，分别统计成功和跳过。
     *
     * @param key 业务键
     * @param value 待缓存的值，为空时跳过
     * @param ttl 正数时设置过期时间
     * @return 实际写入时返回 true
     */
    @Override
    public boolean putIfAbsent(String key, Object value, Duration ttl) {
        if (value == null) {
            return false;
        }

        return measureMutation(WRITE, 1, () -> {
            /*
             * 条件写入与过期时间同时生效。已有键的值和剩余时间均不得被竞争者修改。
             * 未指定期限的成功写入也需要计入统计。
             */
            var values = redisTemplate.opsForValue();
            boolean written = Boolean.TRUE.equals(ttl != null && !ttl.isNegative() && !ttl.isZero()
                    ? values.setIfAbsent(key, value, ttl)
                    : values.setIfAbsent(key, value));
            if (written) {
                stats.incrementPutCount();
            }
            return written;
        });
    }

    /**
     * 主动清除单个业务键。
     *
     * @param key 需失效的业务键
     */
    @Override
    public void evict(String key) {
        measureMutation(EVICT, 1, () -> {
            redisTemplate.delete(key);
            stats.incrementEvictionCount();
            return true;
        });
    }

    /**
     * 批量清除缓存，并按实际去重后的键数记录操作。
     *
     * @param keys 需失效的业务键，可为空
     */
    @Override
    public void evictAll(Collection<String> keys) {
        if (keys != null && !keys.isEmpty()) {
            Set<String> unique = new HashSet<>(keys);
            measureMutation(EVICT, unique.size(), () -> {
                redisTemplate.delete(unique);
                stats.incrementEvictionCount(unique.size());
                return true;
            });
        }
    }

    /**
     * 记录写入、失效或回填，保留普通缓存原有失败行为。
     *
     * @param action 操作类型
     * @param count 操作中的键数量
     * @param operation 实际 Redis 操作
     * @return 操作是否发生，为 false 时对应条件写入跳过
     */
    private boolean measureMutation(RedisCacheObservation.Metric action, int count, Supplier<Boolean> operation) {
        Long start = observation.start();
        try {
            boolean result = operation.get();
            observation.write(start, action, action == EVICT ? null : result ? WRITE_OK : WRITE_SKIPPED, count);
            return result;
        } catch (RuntimeException error) {
            observation.write(start, action, action == EVICT ? EVICT_ERROR : WRITE_ERROR, count);
            throw error;
        }
    }

    @Override
    public boolean containsKey(String key) {
        return Boolean.TRUE.equals(redisTemplate.hasKey(key));
    }

    @Override
    public double getHitRate() {
        return stats.getHitRate();
    }

    @Override
    public CacheStats getStats() {
        return stats;
    }

    /**
     * 在应用刷新阶段登记容器当前处理的缓存 Bean。
     *
     * @param easy4jContext 该 Bean 所属应用的上下文
     */
    @Override
    public void registerToContext(Easy4jContext easy4jContext) {
        easy4jContext.register(this);
    }

    /**
     * 默认缓存统计实现
     */
    private static class DefaultCacheStats implements CacheStats {

        // 获取缓存次数
        private final AtomicLong requestCount = new AtomicLong(0);
        // 缓存命中次数
        private final AtomicLong hitCount = new AtomicLong(0);
        // 缓存未命中
        private final AtomicLong missCount = new AtomicLong(0);
        // 当前缓存放入数量
        private final AtomicLong putCount = new AtomicLong(0);

        // 缓存过期时间
        private final AtomicLong evictionCount = new AtomicLong(0);

        // 缓存平均拿取时间
        private final AtomicLong totalLoadTime = new AtomicLong(0);

        // 缓存总加载个数
        private final AtomicLong loadCount = new AtomicLong(0);

        @Override
        public long getRequestCount() {
            return requestCount.get();
        }

        @Override
        public long getHitCount() {
            return hitCount.get();
        }

        @Override
        public long getMissCount() {
            return missCount.get();
        }

        @Override
        public double getHitRate() {
            long reqs = requestCount.get();
            return (reqs > 0) ? (double) hitCount.get() / reqs : 0.0;
        }

        @Override
        public double getMissRate() {
            long reqs = requestCount.get();
            return (reqs > 0) ? (double) missCount.get() / reqs : 0.0;
        }

        @Override
        public long getEvictionCount() {
            return evictionCount.get();
        }

        @Override
        public long getPutCount() {
            return putCount.get();
        }

        @Override
        public Duration getAverageLoadPenalty() {
            long count = loadCount.get();
            return (count > 0) ?
                    Duration.ofNanos(totalLoadTime.get() / count) :
                    Duration.ZERO;
        }

        public void incrementRequestCount() {
            requestCount.incrementAndGet();
        }

        public void incrementRequestCount(long count) {
            requestCount.addAndGet(count);
        }

        public void incrementHitCount() {
            hitCount.incrementAndGet();
        }

        public void incrementHitCount(long count) {
            hitCount.addAndGet(count);
        }

        public void incrementMissCount() {
            missCount.incrementAndGet();
        }

        public void incrementMissCount(long count) {
            missCount.addAndGet(count);
        }

        public void incrementPutCount() {
            putCount.incrementAndGet();
        }

        public void incrementPutCount(long count) {
            putCount.addAndGet(count);
        }

        public void incrementEvictionCount() {
            evictionCount.incrementAndGet();
        }

        public void incrementEvictionCount(long count) {
            evictionCount.addAndGet(count);
        }

        public void recordLoadTime(long loadTime) {
            totalLoadTime.addAndGet(loadTime);
            loadCount.incrementAndGet();
        }
    }
}
