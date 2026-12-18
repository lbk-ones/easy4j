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

import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.base.properties.EjSysProperties;
import io.github.lbkones.pure.system.SysConstant;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.api.options.KeysScanOptions;
import org.redisson.spring.data.connection.RedissonConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.JdkSerializationRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.mock.env.MockEnvironment;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 使用真实 Redis 验证键隔离、TTL、序列化及服务端报错后的恢复。
 * 使用随机命名空间，每个用例只清除自己写入的键。
 */
@EnabledIfSystemProperty(named = "easy4j.test.redis.address", matches = ".+")
class RedisCacheWithFallbackIntegrationTest {
    private static RedissonClient client;
    private static RedissonConnectionFactory connectionFactory;
    private static RedisTemplate<String, Object> template;
    private String namespace;
    private Easy4j.EnvironmentScope environment;

    /**
     * 从测试专用地址简写中提取 ACL 和密码，连接显式指定的 Redis。
     * 客户端由整个测试类共用，测试完成后统一关闭。
     */
    @BeforeAll
    static void connect() {
        var config = new org.redisson.config.Config();
        config.setThreads(2).setNettyThreads(2);
        ConnectionString connection = ConnectionString.parse(System.getProperty("easy4j.test.redis.address"));
        config.setUsername(connection.username()).setPassword(connection.password());
        config.useSingleServer()
                .setAddress(connection.url())
                .setConnectionMinimumIdleSize(1)
                .setConnectionPoolSize(4)
                .setRetryAttempts(0);
        client = Redisson.create(config);
        connectionFactory = new RedissonConnectionFactory(client);
        template = new Config().redisTemplate(connectionFactory);
    }

    /**
     * 关闭测试创建的 Redis 客户端。
     */
    @AfterAll
    static void disconnect() {
        if (client != null) {
            client.shutdown();
        }
    }

    /**
     * 为当前用例创建命名空间并绑定开启 Redis 的环境。
     */
    @BeforeEach
    void setUp() {
        namespace = "easy4j:fallback-regression:" + UUID.randomUUID();
        environment = RedisCacheWithFallbackTest.enableRedis();
    }

    /**
     * 删除当前用例写入的键并还原该线程环境。
     */
    @AfterEach
    void cleanUp() {
        try {
            var options = KeysScanOptions.defaults().pattern(namespace + "*");
            for (String key : client.getKeys().getKeys(options)) {
                template.delete(key);
            }
        } finally {
            environment.close();
        }
    }

    /**
     * 带尾冒号的前缀仍拼接不同业务键，刷新后立即读取新值，并应用指定的 TTL。
     */
    @Test
    void isolatesKeysWithTrailingColonAndRefreshesImmediately() {
        var loads = new AtomicInteger();
        var cache = new RedisCacheWithFallback<String>(template, key -> key + "-" + loads.incrementAndGet(),
                key -> key, namespace + ":", Duration.ofSeconds(90));

        assertTrue(cache.isRedisAvailable());
        assertEquals("a-1", cache.get("a"));
        assertEquals("b-2", cache.get("b"));
        assertEquals("a-1", cache.get("a"));
        var ttl = template.getExpire(namespace + ":a", TimeUnit.SECONDS);
        assertTrue(ttl > 0 && ttl <= 90);

        assertEquals("a-3", cache.setForceFlush(true).get("a"));
        cache.setForceFlush(false);
        assertEquals("a-3", cache.get("a"));
        assertEquals("b-2", cache.get("b"));
        assertEquals(3, loads.get());
    }

    /**
     * 验证兼容已有的空结果键，在正常与空结果之间切换时清除对侧键。
     * 数据库返回 null 时继续允许后续查询回源。
     */
    @Test
    void replacesEmptyAndNormalEntriesAndInvalidatesBoth() {
        var loads = new AtomicInteger();
        var cache = new RedisCacheWithFallback<String>(template, key -> {
            loads.incrementAndGet();
            return null;
        }, key -> key, namespace);
        String key = namespace + ":a";
        String emptyKey = key + RedisCacheWithFallback.EMPTY_SUFFIX;
        template.opsForValue().set(emptyKey, List.of());

        assertEquals(List.of(), cache.get("a"));
        assertEquals(0, loads.get());
        cache.updateCache("a", "created");
        assertFalse(template.hasKey(emptyKey));
        assertEquals("created", cache.get("a"));
        cache.updateCache("a", List.of());
        assertFalse(template.hasKey(key));
        assertEquals(List.of(), cache.get("a"));
        cache.delete("a");
        assertFalse(template.hasKey(emptyKey));
        assertNull(cache.get("a"));
        assertNull(cache.get("a"));
        assertEquals(2, loads.get());
    }

    /**
     * Hash 脚本遵守模板的字段和值序列化配置，过期时间按整个 Hash 设置。
     * 单条失效保留其他字段，整组清理删除两个 Hash。
     */
    @Test
    void serializesHashFieldsAndValuesWithTemplateAndKeepsTheirTtls() {
        var hashTemplate = new RedisTemplate<String, Object>();
        hashTemplate.setConnectionFactory(connectionFactory);
        hashTemplate.setKeySerializer(RedisSerializer.string());
        hashTemplate.setHashKeySerializer(new JdkSerializationRedisSerializer());
        hashTemplate.setHashValueSerializer(new JdkSerializationRedisSerializer());
        hashTemplate.afterPropertiesSet();
        var cache = new RedisCacheWithFallback<String>(hashTemplate, key -> "from-db", key -> key,
                namespace, Duration.ofSeconds(10), true);
        String emptyHash = namespace + RedisCacheWithFallback.EMPTY_SUFFIX;

        cache.updateCache("a", List.of(1, 2));
        cache.updateCache("b", List.of());
        assertEquals(List.of(1, 2), cache.get("a"));
        assertEquals(List.of(), cache.get("b"));
        var ttl = hashTemplate.getExpire(namespace, TimeUnit.SECONDS);
        var emptyTtl = hashTemplate.getExpire(emptyHash, TimeUnit.SECONDS);
        assertTrue(ttl > 60 && ttl <= 86_400);
        assertTrue(emptyTtl > 0 && emptyTtl <= 60);

        cache.updateCache("a", List.of());
        assertFalse(hashTemplate.opsForHash().hasKey(namespace, "a"));
        assertEquals(List.of(), cache.get("a"));
        cache.delete("a");
        assertFalse(hashTemplate.opsForHash().hasKey(emptyHash, "a"));
        assertEquals(List.of(), cache.get("b"));
        assertTrue(cache.clearKey("group", null));
        assertFalse(hashTemplate.hasKey(emptyHash));
        assertFalse(hashTemplate.hasKey(namespace));
    }

    /**
     * 使用真实 Redis 返回的键类型异常模拟读失败，修复键后验证熔断按窗口恢复。
     */
    @Test
    void recoversFromRealRedisReadErrorsAfterRecoveryWindow() {
        var clock = new AtomicLong();
        var state = new AtomicReference<>("from-db");
        var cache = new RedisCacheWithFallback<String>(template, key -> state.get(), key -> key,
                namespace, null, false, clock::get);
        String key = namespace + ":a";
        template.opsForHash().put(key, "field", "wrong type for a string read");
        for (int attempt = 0; attempt < 5; attempt++) {
            assertEquals("from-db", cache.get("a"));
        }
        assertTrue(template.opsForHash().hasKey(key, "field"));
        template.delete(key);
        template.opsForValue().set(key, "cached");
        assertEquals("from-db", cache.get("a"));

        clock.addAndGet(Duration.ofSeconds(30).toNanos());
        assertEquals("cached", cache.get("a"));
        state.set("changed");
        assertEquals("cached", cache.get("a"));
    }

    /**
     * 通过真实 Redis 将普通读取和降级路径写入同一份监控历史。
     * 空结果命中纳入命中率，读取错误和强制旁路单独计数。
     */
    @Test
    void monitorsRealRedisAndLogicalCacheOutcomesAcrossBothImplementations() {
        var configuration = new EjSysProperties();
        configuration.setRedisEnable(true);
        configuration.getConsole().setEnabled(true);
        var clock = new AtomicLong(1_000_000L);
        try (var context = new GenericApplicationContext()) {
            var environment = new MockEnvironment().withProperty(SysConstant.EASY4J_REDIS_ENABLE, "true");
            context.setEnvironment(environment);
            context.registerBean(RedisConnectionFactory.class, () -> connectionFactory);
            context.registerBean(RedisMonitorService.class, () ->
                    new RedisMonitorService(context.getBeanProvider(RedisConnectionFactory.class), configuration, clock::get));
            context.refresh();
            try (var scope = Easy4j.useApplicationContext(context)) {
                var monitor = context.getBean(RedisMonitorService.class);
                var fallback = new RedisCacheWithFallback<String>(template, key -> "loaded", key -> key, namespace);
                var standard = new RedisEasy4jCacheImpl("standard-test", template);
                fallback.updateCache("normal", "hit");
                fallback.updateCache("empty", List.of());
                standard.bindMonitor(monitor);
                monitor.sampleNative();
                monitor.sampleCaches();

                assertEquals("hit", fallback.get("normal"));
                assertEquals("hit", fallback.get("normal"));
                assertEquals(List.of(), fallback.get("empty"));
                assertEquals("loaded", fallback.get("missing"));
                template.opsForHash().put(namespace + ":wrong", "field", "a");
                assertEquals("loaded", fallback.get("wrong"));
                assertEquals("loaded", fallback.setForceFlush(true).get("refresh"));
                fallback.setForceFlush(false);

                clock.addAndGet(15_000);
                monitor.sampleNative();
                monitor.sampleCaches();
                var first = monitor.report(15, null);
                assertEquals("ready", first.node().status());
                assertTrue(first.node().info().containsKey("used_memory"));
                assertFalse(first.node().info().containsKey("config_file"));
                var counters = first.caches().stream().filter(cache -> cache.type().equals("fallback")).findFirst().orElseThrow();
                assertEquals(0.75, counters.metrics().get("hitRatio"));
                assertEquals(1L, counters.counts().get("LOAD_REDIS_ERROR"));
                assertEquals(1L, counters.counts().get("LOAD_REFRESH"));
                assertEquals(3L, counters.counts().get("LOAD"));
                assertEquals(6L, counters.counts().get("CALL_DONE"));
                assertTrue(counters.metrics().containsKey("queryMillis"));
                assertEquals(0.75, monitor.report(15, counters.id()).cacheTrend().get(1).values().get("hitRatio"));

                standard.put(namespace + ":a", "first");
                standard.put(namespace + ":b", "second");
                assertEquals(Map.of(namespace + ":a", "first", namespace + ":b", "second"),
                        standard.getAll(List.of(namespace + ":b", namespace + ":a", namespace + ":b")));

                configuration.setRedisEnable(false);
                environment.setProperty(SysConstant.EASY4J_REDIS_ENABLE, "false");
                assertEquals("loaded", fallback.get("disabled"));
                clock.addAndGet(15_000);
                monitor.sampleNative();
                monitor.sampleCaches();
                var report = monitor.report(15, null);
                assertEquals("disabled", report.node().status());
                var ordinary = report.caches().stream().filter(cache -> cache.type().equals("standard")).findFirst().orElseThrow();
                assertEquals(2L, ordinary.counts().get("LOOKUPS"));
                assertEquals(2L, ordinary.counts().get("HIT"));
                assertEquals(1L, report.caches().stream().filter(cache -> cache.id().equals(counters.id()))
                        .findFirst().orElseThrow().counts().get("LOAD_DISABLED"));
            }
        }
    }
}
