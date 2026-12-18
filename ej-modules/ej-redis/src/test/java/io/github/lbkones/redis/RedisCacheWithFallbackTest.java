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
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.system.SysConstant;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mock.env.MockEnvironment;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 使用可控的 Redis 故障和单调时钟验证查询次数、实例隔离和恢复探测。
 */
class RedisCacheWithFallbackTest {
    private final AtomicLong clock = new AtomicLong();
    private final RedisTemplate<String, Object> template = mock();
    private final ValueOperations<String, Object> values = mock();

    /**
     * Redis 开关未设置和显式关闭时均正常回源，且不会调用 Redis 或键生成函数。
     */
    @Test
    void fallsBackWhenRedisIsDisabledOrUnset() {
        var cache = new RedisCacheWithFallback<String>(template, key -> "db", key -> {
            throw new AssertionError("Redis 关闭时不需要生成键");
        }, "orders:");
        try (var scope = Easy4j.useEnvironment(new MockEnvironment())) {
            assertEquals("db", cache.get("42"));
        }
        try (var scope = Easy4j.useEnvironment(new MockEnvironment()
                .withProperty(SysConstant.EASY4J_REDIS_ENABLE, "false"))) {
            assertEquals("db", cache.get("42"));
            assertNull(cache.get(null));
            assertFalse(cache.clearKey("42", null));
        }
        verifyNoInteractions(template);
    }

    /**
     * 验证基本类型数组与对象数组采用一致的空结果判断。
     */
    @Test
    void detectsEmptyPrimitiveAndObjectArrays() {
        assertTrue(RedisCacheWithFallback.isEmptyCollection(new int[0]));
        assertTrue(RedisCacheWithFallback.isEmptyCollection(new Object[0]));
        assertFalse(RedisCacheWithFallback.isEmptyCollection(new int[]{0}));
    }

    /**
     * 缓存未命中且数据库失败时始终保留原始异常。
     * 多次查询异常不能累计为 Redis 故障或触发同次重复回源。
     */
    @Test
    void propagatesDatabaseFailureOnceWithoutOpeningCircuit() {
        when(template.opsForValue()).thenReturn(values);
        var error = new IllegalStateException("database unavailable");
        var loads = new AtomicInteger();
        var cache = new RedisCacheWithFallback<String>(template, key -> {
            loads.incrementAndGet();
            throw error;
        }, key -> key, "orders");

        try (var scope = enableRedis()) {
            for (int attempt = 0; attempt < 6; attempt++) {
                assertSame(error, assertThrows(RuntimeException.class, () -> cache.get("42")).getCause());
            }
            assertEquals(6, loads.get());
            verify(values, times(6)).get("easy4j:orders:42");
        }
    }

    /**
     * Redis 读失败或写回失败时均返回数据库结果，一次业务查询只回源一次。
     */
    @Test
    void returnsLoadedValueAfterRedisReadOrWriteFailure() {
        when(template.opsForValue()).thenReturn(values);
        when(values.get("easy4j:orders:42")).thenThrow(new RedisConnectionFailureException("read failed"));
        doThrow(new RedisConnectionFailureException("write failed"))
                .when(values).set(eq("easy4j:orders:43"), eq("db"), any(Duration.class));
        var loads = new AtomicInteger();
        var cache = new RedisCacheWithFallback<String>(template, key -> {
            loads.incrementAndGet();
            return "db";
        }, key -> key, "orders");

        try (var scope = enableRedis()) {
            assertEquals("db", cache.get("42"));
            assertEquals("db", cache.get("43"));
            assertEquals(2, loads.get());
        }
    }

    /**
     * 连续五次故障打开实例的熔断，其他实例可正常查询。
     * 探测失败重新开始等待，探测成功后恢复普通读取。
     */
    @Test
    void isolatesInstancesAndRecoversAfterFailedProbe() {
        when(template.opsForValue()).thenReturn(values);
        when(values.get("easy4j:orders:42")).thenThrow(new RedisConnectionFailureException("offline"));
        when(values.get("easy4j:payments:42")).thenReturn("payment");
        var cache = new RedisCacheWithFallback<String>(template, key -> "db", key -> key,
                "orders", null, false, clock::get);
        var other = new RedisCacheWithFallback<String>(template, key -> "db", key -> key, "payments");

        try (var scope = enableRedis()) {
            for (int attempt = 0; attempt < 6; attempt++) {
                assertEquals("db", cache.get("42"));
            }
            verify(values, times(5)).get("easy4j:orders:42");
            assertEquals("payment", other.get("42"));

            clock.addAndGet(Duration.ofSeconds(30).toNanos());
            assertEquals("db", cache.get("42"));
            assertEquals("db", cache.get("42"));
            verify(values, times(6)).get("easy4j:orders:42");

            doReturn("cached").when(values).get("easy4j:orders:42");
            clock.addAndGet(Duration.ofSeconds(30).toNanos());
            assertEquals("cached", cache.get("42"));
            assertEquals("cached", cache.get("42"));
            verify(values, times(8)).get("easy4j:orders:42");
        }
    }

    /**
     * 恢复窗口仅允许一个并发探测，其他请求无需等待探测即可回源。
     *
     * @throws Exception 测试线程未按预期进入或完成探测
     */
    @Test
    void letsOtherRequestsFallBackWhileRecoveryProbeIsRunning() throws Exception {
        when(template.opsForValue()).thenReturn(values);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var reads = new AtomicInteger();
        when(values.get("easy4j:orders:42")).thenAnswer(call -> {
            if (reads.incrementAndGet() <= 5) {
                throw new RedisConnectionFailureException("offline");
            }
            entered.countDown();
            if (!release.await(5, TimeUnit.SECONDS)) {
                throw new AssertionError("探测未及时解除阻塞");
            }
            return "cached";
        });
        var cache = new RedisCacheWithFallback<String>(template, key -> "db", key -> key,
                "orders", null, false, clock::get);

        try (var scope = enableRedis()) {
            for (int attempt = 0; attempt < 5; attempt++) {
                assertEquals("db", cache.get("42"));
            }
            clock.addAndGet(Duration.ofSeconds(30).toNanos());
            var probe = new FutureTask<>(() -> {
                try (var threadScope = enableRedis()) {
                    return cache.get("42");
                }
            });
            Easy4jThreads.startThread(probe, "redis-cache-test-probe", true);
            try {
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                assertEquals("db", cache.get("42"));
                assertEquals(6, reads.get());
            } finally {
                release.countDown();
            }
            assertEquals("cached", probe.get(5, TimeUnit.SECONDS));
            assertEquals("cached", cache.get("42"));
        }
    }

    /**
     * 在当前测试线程开启 Redis，作用域关闭时还原原有环境。
     *
     * @return 当前线程的环境范围
     */
    static Easy4j.EnvironmentScope enableRedis() {
        return Easy4j.useEnvironment(new MockEnvironment()
                .withProperty(SysConstant.EASY4J_REDIS_ENABLE, "true"));
    }
}
