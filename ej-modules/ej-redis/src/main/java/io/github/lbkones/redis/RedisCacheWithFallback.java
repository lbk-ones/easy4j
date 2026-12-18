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

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.time.SystemClock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.data.redis.serializer.RedisSerializer;

import java.lang.reflect.Array;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

import static io.github.lbkones.redis.RedisCacheObservation.Metric.*;

/**
 * 优先读取 Redis，未命中或 Redis 不可用时同步查询数据源。
 * 按业务缓存命名空间复用实例。熔断状态由实例维护，传入的查询和取键函数须可并发调用。
 * Redis 连接由模板的所有者管理，组件在调用线程执行查询。
 *
 * @param <K> 回源查询使用的参数类型
 */
public class RedisCacheWithFallback<K> {
    public static final String EMPTY_SUFFIX = "__empty__";
    private static final Logger LOG = LoggerFactory.getLogger(RedisCacheWithFallback.class);
    private static final Duration DEFAULT_TTL = Duration.ofMinutes(5);
    private static final long HASH_TTL_SECONDS = Duration.ofDays(1).toSeconds();
    private static final long EMPTY_HASH_TTL_SECONDS = Duration.ofMinutes(1).toSeconds();
    private static final int MAX_FAILURES = 5;
    private static final long RECOVERY_NANOS = Duration.ofSeconds(30).toNanos();
    private static final long SKIP_REDIS = -1;
    private static final Object READ_FAILED = new Object();
    private static final Object READ_SKIPPED = new Object();
    private static final RedisScript<Long> WRITE_HASH = RedisScript.of("""
            redis.call('HSET', KEYS[1], ARGV[1], ARGV[2])
            redis.call('EXPIRE', KEYS[1], ARGV[3])
            return 1
            """, Long.class);

    private final RedisTemplate<String, Object> redisTemplate;
    private final Function<K, Object> databaseFallback;
    private final Function<K, String> getRedisKey;
    private final String hashKey;
    private final String keyPrefix;
    private final boolean hash;
    private final Duration duration;
    private final LongSupplier nanoTime;
    private final RedisCacheObservation observation;
    private final Object circuitMonitor = new Object();
    private int failures;
    private long openedAt;
    private long generation;
    private boolean probing;
    private volatile boolean forceFlush;

    /**
     * 创建普通键缓存，默认过期时间为五分钟。
     *
     * @param redisTemplate Redis 模板，为空时直接回源
     * @param databaseFallback 数据源查询函数，为空时回源结果为 null
     * @param getRedisKey 从查询参数生成业务键的函数，为空时直接回源
     * @param cachePrefix 业务命名空间，为空时使用框架前缀
     */
    public RedisCacheWithFallback(RedisTemplate<String, Object> redisTemplate,
                                  Function<K, Object> databaseFallback,
                                  Function<K, String> getRedisKey, String cachePrefix) {
        this(redisTemplate, databaseFallback, getRedisKey, cachePrefix, DEFAULT_TTL);
    }

    /**
     * 创建使用指定过期时间的普通键缓存。
     *
     * @param redisTemplate Redis 模板，为空时直接回源
     * @param databaseFallback 数据源查询函数，为空时回源结果为 null
     * @param getRedisKey 从查询参数生成业务键的函数，为空时直接回源
     * @param cachePrefix 业务命名空间，为空时使用框架前缀
     * @param duration 正数过期时间，为空时使用五分钟
     */
    public RedisCacheWithFallback(RedisTemplate<String, Object> redisTemplate,
                                  Function<K, Object> databaseFallback,
                                  Function<K, String> getRedisKey, String cachePrefix, Duration duration) {
        this(redisTemplate, databaseFallback, getRedisKey, cachePrefix, duration, false);
    }

    /**
     * 创建普通键或 Hash 缓存，保留正常值和空结果各自的 Redis 键。
     *
     * @param redisTemplate Redis 模板，为空时直接回源
     * @param databaseFallback 数据源查询函数，为空时回源结果为 null
     * @param getRedisKey 从查询参数生成业务键的函数，为空时直接回源
     * @param cachePrefix 业务命名空间，为空时使用框架前缀
     * @param duration 普通键的过期时间，为空时使用五分钟
     * @param isHashKey 为 true 时使用 Hash，Hash 正常值和空结果分别过期
     * @throws IllegalArgumentException 普通键的过期时间小于一毫秒时抛出
     */
    public RedisCacheWithFallback(RedisTemplate<String, Object> redisTemplate,
                                  Function<K, Object> databaseFallback,
                                  Function<K, String> getRedisKey, String cachePrefix,
                                  Duration duration, Boolean isHashKey) {
        this(redisTemplate, databaseFallback, getRedisKey, cachePrefix, duration,
                Boolean.TRUE.equals(isHashKey), SystemClock::nanoTime);
    }

    /**
     * 创建使用指定单调时钟的缓存，便于精确验证恢复窗口。
     *
     * @param redisTemplate Redis 模板，为空时直接回源
     * @param databaseFallback 数据源查询函数，为空时回源结果为 null
     * @param getRedisKey 业务取键函数，为空时直接回源
     * @param cachePrefix 缓存命名空间，可为空
     * @param duration 普通键的过期时间，可为空
     * @param hash 是否使用 Hash
     * @param nanoTime 单调时钟，单位为纳秒
     */
    RedisCacheWithFallback(RedisTemplate<String, Object> redisTemplate, Function<K, Object> databaseFallback,
                           Function<K, String> getRedisKey, String cachePrefix, Duration duration,
                           boolean hash, LongSupplier nanoTime) {
        this.redisTemplate = redisTemplate;
        this.databaseFallback = databaseFallback;
        this.getRedisKey = getRedisKey;
        this.hash = hash;
        this.duration = duration == null ? DEFAULT_TTL : duration;
        if (!hash && this.duration.compareTo(Duration.ofMillis(1)) < 0) {
            throw new IllegalArgumentException("Redis 缓存的过期时间至少为一毫秒");
        }
        this.nanoTime = nanoTime;
        String frameworkPrefix = SysConstant.PARAM_PREFIX + SP.COLON;
        String namespace = StrUtil.blankToDefault(cachePrefix, SP.EMPTY);
        hashKey = namespace.startsWith(frameworkPrefix) ? namespace : frameworkPrefix + namespace;
        keyPrefix = hashKey.endsWith(SP.COLON) ? hashKey : hashKey + SP.COLON;
        observation = new RedisCacheObservation(namespace, "fallback");
    }

    /**
     * 使用工厂登记名展示本缓存，与 Redis 键前缀独立。
     *
     * @param name 工厂登记名
     */
    void monitorName(String name) {
        observation.name(name);
        observation.start();
    }

    /**
     * 设置实例是否跳过缓存读取，后续调用共享此设置。
     *
     * @param forceFlush 为 true 时直接回源并尝试回填
     * @return 当前缓存实例
     */
    public RedisCacheWithFallback<K> setForceFlush(boolean forceFlush) {
        this.forceFlush = forceFlush;
        return this;
    }

    /**
     * 查询缓存或同步回源。一次调用最多执行一次回源，成功读取的数据可在缓存未命中时回填。
     *
     * @param data 回源入参，为空时直接返回 null
     * @return 命中的缓存值或数据源结果，两处都无结果时返回 null
     * @throws RuntimeException 回源失败时携带原始原因，取键函数异常由调用方处理
     */
    public Object get(K data) {
        if (data == null) {
            return null;
        }
        return observation.measureCall(() -> getCachedOrLoad(data));
    }

    /**
     * 先判定是否能读取 Redis，再按实际失败或旁路路径执行一次回源。
     *
     * @param data 已通过非空校验的查询参数
     * @return 缓存或数据源的结果，可为空
     */
    private Object getCachedOrLoad(K data) {
        Long started = observation.start();
        int eligible = databaseFallback == null ? 0 : 1;
        if (getRedisKey == null || !redisEnabled()) {
            observation.read(started, 0, 0, 0, 0, 1, eligible);
            return getFromDatabase(data, getRedisKey == null ? LOAD_NO_KEY : LOAD_DISABLED);
        }
        String key = getRedisKey.apply(data);
        if (StrUtil.isBlank(key)) {
            observation.read(started, 0, 0, 0, 0, 1, eligible);
            return getFromDatabase(data, LOAD_NO_KEY);
        }
        if (forceFlush) {
            observation.read(started, 0, 0, 0, 0, 1, eligible);
            Object value = getFromDatabase(data, LOAD_REFRESH);
            writeCache(key, value, BACKFILL);
            return value;
        }
        Object cached = executeRedis(() -> readCache(key), READ_FAILED, READ_SKIPPED);
        if (cached == READ_FAILED || cached == READ_SKIPPED) {
            boolean failed = cached == READ_FAILED;
            observation.read(started, 0, 0, 0, failed ? 1 : 0, failed ? 0 : 1, eligible);
            return getFromDatabase(data, failed ? LOAD_REDIS_ERROR : LOAD_CIRCUIT);
        }
        if (cached instanceof EmptyHit hit) {
            observation.read(started, 0, 1, 0, 0, 0, eligible);
            return hit.value();
        }
        if (cached != null) {
            observation.read(started, 1, 0, 0, 0, 0, eligible);
            return cached;
        }
        /*
         * 把回源放在 Redis 异常处理之外，避免写回失败时重复查询或用数据库异常触发熔断。
         */
        observation.read(started, 0, 0, 1, 0, 0, eligible);
        Object value = getFromDatabase(data, LOAD_MISS);
        writeCache(key, value, BACKFILL);
        return value;
    }

    /**
     * 优先读取正常值，随后检查空结果缓存，兼容现有普通键和 Hash 数据。
     *
     * @param key 非空业务键或 Hash 字段
     * @return 正常值或标记为负缓存的结果，两处均未命中时返回 null
     */
    private Object readCache(String key) {
        if (hash) {
            HashOperations<String, String, Object> operations = redisTemplate.opsForHash();
            Object value = operations.get(hashKey, key);
            return value != null ? value : EmptyHit.of(operations.get(hashKey + EMPTY_SUFFIX, key));
        }
        String cacheKey = keyPrefix + key;
        var operations = redisTemplate.opsForValue();
        Object value = operations.get(cacheKey);
        return value != null ? value : EmptyHit.of(operations.get(cacheKey + EMPTY_SUFFIX));
    }

    /**
     * 标记来自空结果键的命中，兼容能够由业务主动写入的同类型普通值。
     *
     * @param value 从空结果缓存读到的非空数据
     */
    private record EmptyHit(Object value) {
        /**
         * 包装真实的空结果命中。
         *
         * @param value 后备缓存读值，可为空
         * @return 空结果命中，无缓存时为空
         */
        private static EmptyHit of(Object value) {
            return value == null ? null : new EmptyHit(value);
        }
    }

    /**
     * 调用数据源查询，并保留异常原因。
     *
     * @param data 非空回源参数
     * @param reason 本次回源的唯一原因
     * @return 数据源返回的值，可为空
     * @throws RuntimeException 查询函数失败时抛出
     */
    private Object getFromDatabase(K data, RedisCacheObservation.Metric reason) {
        if (databaseFallback == null) {
            return null;
        }
        Long started = observation.beginLoad(reason);
        try {
            Object value = databaseFallback.apply(data);
            observation.loaded(started, started != null && isEmptyCollection(value), false);
            return value;
        } catch (RuntimeException failure) {
            observation.loaded(started, false, true);
            throw new RuntimeException("Database operation failed", failure);
        }
    }

    /**
     * 判断是否应使用空结果缓存，兼容对象数组和基本类型数组。
     *
     * @param value 待检查的值，可为空
     * @return 值为 null、空白文本、空集合或零长度数组时为 true
     */
    public static boolean isEmptyCollection(Object value) {
        return value == null || StrUtil.isBlankIfStr(value)
                || (value instanceof Collection<?> collection && collection.isEmpty())
                || (value.getClass().isArray() && Array.getLength(value) == 0);
    }

    /**
     * 使用模板的 Hash 序列化器写入字段并原子刷新该 Hash 的过期时间。
     *
     * @param key 完整 Redis Hash 键，无需再次拼接业务前缀
     * @param field 要写入的 Hash 字段
     * @param value 要写入的非空值
     * @param seconds 整个 Hash 的过期时间，单位为秒，须为正数
     * @throws IllegalArgumentException 过期时间为空或非正数时抛出
     * @throws RuntimeException 模板不可用、Redis 写入或序列化失败时抛出
     */
    public void saveHashWithExpireLua(String key, String field, Object value, Long seconds) {
        if (seconds == null || seconds <= 0) {
            throw new IllegalArgumentException("Redis Hash 的过期时间必须为正数");
        }
        redisTemplate.execute(WRITE_HASH, RedisSerializer.byteArray(), null, List.of(key),
                serialize(redisTemplate.getHashKeySerializer(), field),
                serialize(redisTemplate.getHashValueSerializer(), value),
                RedisSerializer.string().serialize(seconds.toString()));
    }

    /**
     * 使用模板中实际绑定的序列化器生成脚本参数。
     *
     * @param serializer 对应 Hash 字段或值的序列化器
     * @param value 待序列化的字段或值
     * @return Redis 脚本所用的二进制参数
     */
    @SuppressWarnings("unchecked")
    private static byte[] serialize(RedisSerializer<?> serializer, Object value) {
        if (serializer == null && value instanceof byte[] bytes) {
            return bytes;
        }
        return ((RedisSerializer<Object>) serializer).serialize(value);
    }

    /**
     * 回填普通键或 Hash 字段，并清除同一业务键原有的另一种结果。
     * Redis 不可用时跳过写入，调用方仍可使用已查询到的数据。
     *
     * @param key 业务键或 Hash 字段，空白键忽略
     * @param value 待缓存的结果，为 null 时跳过回填
     */
    public void updateCache(String key, Object value) {
        writeCache(key, value, WRITE);
    }

    /**
     * 分别统计显式写入和自动回填，Redis 故障时由调用方继续使用回源结果。
     *
     * @param key 非空业务键，可为空白
     * @param value 数据源结果，为空时不执行回填
     * @param action 主动写入或自动回填
     */
    private void writeCache(String key, Object value, RedisCacheObservation.Metric action) {
        Long started = observation.start();
        if (StrUtil.isBlank(key) || value == null || !redisEnabled()) {
            observation.write(started, action, WRITE_SKIPPED, 1);
            return;
        }
        var result = executeRedis(() -> {
            boolean empty = isEmptyCollection(value);
            if (hash) {
                String emptyKey = hashKey + EMPTY_SUFFIX;
                saveHashWithExpireLua(empty ? emptyKey : hashKey, key, value,
                        empty ? EMPTY_HASH_TTL_SECONDS : HASH_TTL_SECONDS);
                redisTemplate.opsForHash().delete(empty ? hashKey : emptyKey, key);
            } else {
                String cacheKey = keyPrefix + key;
                String emptyKey = cacheKey + EMPTY_SUFFIX;
                redisTemplate.opsForValue().set(empty ? emptyKey : cacheKey, value, duration);
                redisTemplate.delete(empty ? cacheKey : emptyKey);
            }
            return WRITE_OK;
        }, WRITE_ERROR, WRITE_SKIPPED);
        observation.write(started, action, result, 1);
    }

    /**
     * 清除正常值和空结果。使用独立的单键命令，兼容现有键分布在不同 Redis Cluster 槽位。
     *
     * @param key 业务键，Hash 模式下保留非空首参数作为调用约定
     * @param key2 Hash 字段，空白时清除整个 Hash 命名空间，普通键模式忽略此参数
     * @return 清除命令全部执行完成时为 true，目标原本不存在也视为完成
     */
    public boolean clearKey(String key, String key2) {
        if (StrUtil.isBlank(key) || !redisEnabled()) {
            return false;
        }
        Long started = observation.start();
        Boolean cleared = executeRedis(() -> {
            if (hash && StrUtil.isNotBlank(key2)) {
                var operations = redisTemplate.opsForHash();
                operations.delete(hashKey, key2);
                operations.delete(hashKey + EMPTY_SUFFIX, key2);
            } else {
                String cacheKey = hash ? hashKey : keyPrefix + key;
                redisTemplate.delete(cacheKey);
                redisTemplate.delete(cacheKey + EMPTY_SUFFIX);
            }
            return true;
        }, null, false);
        if (!Boolean.FALSE.equals(cleared)) {
            observation.write(started, EVICT, cleared == null ? EVICT_ERROR : null, 1);
        }
        return Boolean.TRUE.equals(cleared);
    }

    /**
     * 按业务键清除缓存，Hash 模式仅清除该字段。
     *
     * @param key 业务键或 Hash 字段，空白值忽略
     */
    public void delete(String key) {
        clearKey(key, key);
    }

    /**
     * 检查是否具备访问 Redis 的条件，缺少开关配置时直接走回源。
     *
     * @return 有 Redis 模板且开关开启时为 true
     */
    private boolean redisEnabled() {
        return redisTemplate != null
                && Boolean.TRUE.equals(Easy4j.getProperty(SysConstant.EASY4J_REDIS_ENABLE, Boolean.class));
    }

    /**
     * 执行一次受熔断状态管理的 Redis 操作，Redis I/O 在同步块之外进行。
     *
     * @param <T> Redis 操作的返回类型
     * @param operation 仅执行 Redis 操作的回调
     * @param failed 发生异常时的结果
     * @param skipped 跳过操作时的结果
     * @return Redis 操作或对应状态的结果
     */
    private <T> T executeRedis(Supplier<T> operation, T failed, T skipped) {
        long attempt = acquireAttempt();
        if (attempt == SKIP_REDIS) {
            return skipped;
        }
        try {
            T result = operation.get();
            completeAttempt(attempt, null);
            return result;
        } catch (RuntimeException failure) {
            completeAttempt(attempt, failure);
            return failed;
        }
    }

    /**
     * 获取当前熔断周期标识，恢复窗口结束后只允许一次探测。
     *
     * @return 当前周期标识，熔断期间或有探测正在执行时返回跳过标记
     */
    private long acquireAttempt() {
        synchronized (circuitMonitor) {
            if (failures < MAX_FAILURES) {
                return generation;
            }
            if (probing || nanoTime.getAsLong() - openedAt < RECOVERY_NANOS) {
                return SKIP_REDIS;
            }
            probing = true;
            observation.circuit("probing", null);
            return generation;
        }
    }

    /**
     * 用当前周期的完成结果更新熔断状态，已开始新周期时忽略此前在途请求的结果。
     *
     * @param attempt 该 Redis 操作开始时所在的熔断周期
     * @param failure Redis 操作的异常，成功时为空
     */
    private void completeAttempt(long attempt, RuntimeException failure) {
        int failureCount;
        boolean opened;
        synchronized (circuitMonitor) {
            if (attempt != generation) {
                return;
            }
            if (failure == null) {
                if (probing) {
                    probing = false;
                    generation++;
                    observation.circuit("closed", PROBE_OK);
                }
                failures = 0;
                return;
            }
            boolean failedProbe = probing;
            opened = failedProbe || ++failures == MAX_FAILURES;
            if (opened) {
                probing = false;
                openedAt = nanoTime.getAsLong();
                generation++;
                observation.circuit("open", failedProbe ? PROBE_ERROR : CIRCUIT_OPEN);
            }
            failureCount = failures;
        }
        if (opened) {
            LOG.warn("Redis 缓存熔断已打开，命名空间为 {}", hashKey, failure);
        } else {
            LOG.debug("Redis 缓存操作失败，命名空间为 {}，连续失败 {} 次", hashKey, failureCount, failure);
        }
    }

    /**
     * 独立检查模板与 Redis 的连通性，探测结果不改变熔断状态。
     *
     * @return Redis 返回 PONG 时为 true
     */
    public boolean isRedisAvailable() {
        if (redisTemplate == null) {
            return false;
        }
        try {
            return Objects.equals("PONG", redisTemplate.execute(RedisConnection::ping));
        } catch (RuntimeException failure) {
            LOG.debug("Redis 连通性检查失败", failure);
            return false;
        }
    }
}
