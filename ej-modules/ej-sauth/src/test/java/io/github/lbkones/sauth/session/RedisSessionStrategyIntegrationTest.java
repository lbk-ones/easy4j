package io.github.lbkones.sauth.session;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.time.SystemClock;
import io.github.lbkones.sauth.domain.SecuritySession;
import io.github.lbkones.sauth.domain.SecurityUser;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.redisson.Redisson;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.redisson.spring.data.connection.RedissonConnectionFactory;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.serializer.GenericJacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import org.springframework.mock.env.MockEnvironment;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 在显式指定的测试 Redis 上验证会话过期和并发续期。整组测试共用客户端，
 * 各用例独占随机键前缀和当前线程的应用环境，结束后仅清理自己的会话。
 */
@EnabledIfSystemProperty(named = "easy4j.test.redis.address", matches = ".+")
class RedisSessionStrategyIntegrationTest {
    private static RedissonClient client;
    private final RedisSessionStrategy sessions = new RedisSessionStrategy();
    private final MockEnvironment environment = new MockEnvironment();
    private Easy4j.EnvironmentScope scope;
    private RBucket<Object> key;
    private String token;
    private Runnable beforeWrite;

    /**
     * 连接测试专用地址，使用与框架一致的客户端和凭据简写。
     */
    @BeforeAll
    static void connect() {
        var address = ConnectionString.parse(System.getProperty("easy4j.test.redis.address"));
        var config = new Config();
        config.setThreads(2).setNettyThreads(2);
        config.setUsername(address.username()).setPassword(address.password());
        config.useSingleServer().setAddress(address.url())
                .setConnectionMinimumIdleSize(1).setConnectionPoolSize(4).setRetryAttempts(0);
        client = Redisson.create(config);
    }

    /**
     * 所有用例结束后释放客户端连接和工作线程。
     */
    @AfterAll
    static void disconnect() {
        if (client != null) client.shutdown();
    }

    /**
     * 按框架的会话缓存格式保存普通登录会话。额外的随机前缀也能检出续期逻辑硬编码缓存键的问题。
     */
    @BeforeEach
    void login() {
        scope = Easy4j.useEnvironment(environment);
        String prefix = UUID.randomUUID() + SP.COLON;
        var json = SerializationPair.fromSerializer(new GenericJacksonJsonRedisSerializer(JacksonUtil.getMapper()));
        /*
         * 在写入候选值前确定性地插入另一个请求，复现读取旧值后遇到续期或注销的顺序。
         * 回调先移除再执行，避免内层请求序列化时递归触发。
         */
        var values = SerializationPair.<Object>just(json.getReader(), value -> {
            var action = beforeWrite;
            beforeWrite = null;
            if (action != null) action.run();
            return json.write(value);
        });
        var config = RedisCacheConfiguration.defaultCacheConfig()
                .computePrefixWith(name -> prefix + name + SP.COLON)
                .serializeKeysWith(SerializationPair.fromSerializer(StringRedisSerializer.UTF_8))
                .serializeValuesWith(values).disableCachingNullValues()
                .entryTtl(Duration.ofHours(3));
        var manager = RedisCacheManager.builder(new RedissonConnectionFactory(client)).cacheDefaults(config).build();
        manager.afterPropertiesSet();
        sessions.cacheManager = manager;
        var session = new SecuritySession().init(SecurityUser.of(1L, "viewer", null));
        token = session.getShaToken();
        key = client.getBucket(config.getKeyPrefixFor(SysConstant.PARAM_PREFIX_SESSION) + token);
        sessions.saveSession(session);
    }

    /**
     * 清除当前用例的唯一键。即使 Redis 清理失败也恢复原有的应用环境。
     */
    @AfterEach
    void cleanUp() {
        try {
            if (key != null) key.delete();
        } finally {
            scope.close();
        }
    }

    /**
     * 只将键缩短到五分钟，旧会话仍剩三小时。续期应同时采用当前配置更新值和键的有效期。
     */
    @Test
    void renewsFromShortenedRedisTtlWithCurrentSettings() {
        assertTrue(key.expire(Duration.ofMinutes(5)));
        environment.setProperty("easy4j.sauth.session-expire-time-seconds", "14400");
        var renewed = sessions.refreshSession(token, null, null);
        assertSynchronizedExpiry(renewed, Duration.ofHours(4));
    }

    /**
     * 键和会话均在续期窗口外时，即使指定了不同的续期时长也不能覆盖原来的两处时间。
     */
    @Test
    void leavesBothDeadlinesAloneOutsideWindow() {
        var original = sessions.getSession(token);
        assertTrue(key.expire(Duration.ofHours(1)));
        var refreshed = sessions.refreshSession(token, 2, TimeUnit.HOURS);
        assertEquals(original.getExpireTimeSeconds(), refreshed.getExpireTimeSeconds());
        long ttl = key.remainTimeToLive();
        assertTrue(ttl > Duration.ofMinutes(59).toMillis() && ttl <= Duration.ofHours(1).toMillis());
    }

    /**
     * Redis 键还剩一小时，会话本身只剩一分钟。按显式时长续期时，两处时间也应同步。
     */
    @Test
    void renewsFromShortenedSessionDeadline() {
        var current = sessions.getSession(token);
        current.setExpireTimeSeconds(SystemClock.now() + Duration.ofMinutes(1).toMillis());
        sessions.saveSession(current);
        assertSynchronizedExpiry(current, Duration.ofMinutes(1));
        assertTrue(key.expire(Duration.ofHours(1)));
        assertSynchronizedExpiry(sessions.refreshSession(token, 45, TimeUnit.MINUTES), Duration.ofMinutes(45));
    }

    /**
     * 永久键没有可比较的 TTL。会话本身进入窗口后才续期，同时恢复键的过期时间。
     */
    @Test
    void fallsBackToSessionDeadlineForPersistentKey() {
        var original = sessions.getSession(token);
        assertTrue(key.clearExpire());
        assertEquals(original.getExpireTimeSeconds(), sessions.refreshSession(token, null, null).getExpireTimeSeconds());
        assertEquals(-1L, key.remainTimeToLive());

        original.setExpireTimeSeconds(SystemClock.now() + Duration.ofMinutes(1).toMillis());
        sessions.saveSession(original);
        assertTrue(key.clearExpire());
        assertSynchronizedExpiry(sessions.refreshSession(token, null, null), Duration.ofHours(3));
    }

    /**
     * 在准备提交期间，另一个请求只更新了 TTL，缓存值仍一致。提交时须重新判断窗口，保留新的 TTL。
     */
    @Test
    void rechecksRedisTtlAtCommit() {
        var original = sessions.getSession(token);
        assertTrue(key.expire(Duration.ofMinutes(5)));
        beforeWrite = () -> assertTrue(key.expire(Duration.ofHours(1)));
        var refreshed = sessions.refreshSession(token, 2, TimeUnit.HOURS);
        assertEquals(original.getExpireTimeSeconds(), refreshed.getExpireTimeSeconds());
        assertTrue(Math.abs(key.remainTimeToLive() - Duration.ofHours(1).toMillis()) < 5_000L);
    }

    /**
     * 直接放入仍有 Redis 有效期的旧记录，模拟逻辑过期和管理端撤销，两者都不能被刷新为有效会话。
     */
    @Test
    void rejectsExpiredOrRevokedRecords() {
        var cache = sessions.cacheManager.getCache(SysConstant.PARAM_PREFIX_SESSION);
        assertNotNull(cache);
        var stale = sessions.getSession(token);
        stale.setExpireTimeSeconds(SystemClock.now() - 1);
        cache.put(token, stale);
        assertNull(sessions.refreshSession(token, null, null));
        stale.setExpireTimeSeconds(SystemClock.now() + Duration.ofMinutes(1).toMillis());
        stale.setIsInvalid(1);
        cache.put(token, stale);
        assertNull(sessions.refreshSession(token, null, null));
    }

    /**
     * 两个请求都决定续期，后发请求先提交。旧值在提交前始终可读，较早的请求不能覆盖新结果。
     */
    @Test
    void keepsSessionReadableAndPreservesConcurrentRenewal() {
        assertTrue(key.expire(Duration.ofMinutes(5)));
        beforeWrite = () -> {
            assertNotNull(sessions.getSession(token));
            assertNotNull(sessions.refreshSession(token, 2, TimeUnit.HOURS));
        };
        var refreshed = sessions.refreshSession(token, 1, TimeUnit.HOURS);
        assertSynchronizedExpiry(refreshed, Duration.ofHours(2));
    }

    /**
     * 续期读取与提交之间完成注销，旧的续期请求和后续请求均不能恢复已删除的键。
     */
    @Test
    void neverRecreatesSessionDeletedBeforeCommit() {
        assertTrue(key.expire(Duration.ofMinutes(5)));
        beforeWrite = () -> sessions.deleteSession(token);
        assertNull(sessions.refreshSession(token, null, null));
        assertNull(sessions.refreshSession(token, null, null));
        assertNull(sessions.getSession(token));
        assertEquals(-2L, key.remainTimeToLive());
    }

    /**
     * 比较接口返回、缓存回读和 Redis 实际剩余毫秒数，给测试机调度和往返延迟留出余量。
     *
     * @param renewed 本次续期返回的有效会话
     * @param expected 预期续期时长
     */
    private void assertSynchronizedExpiry(SecuritySession renewed, Duration expected) {
        assertNotNull(renewed);
        assertTrue(renewed.isValid());
        assertEquals(renewed.getExpireTimeSeconds(), sessions.getSession(token).getExpireTimeSeconds());
        long ttl = key.remainTimeToLive();
        long remaining = renewed.getExpireTimeSeconds() - SystemClock.now();
        assertTrue(Math.abs(ttl - expected.toMillis()) < 5_000L);
        assertTrue(Math.abs(remaining - ttl) < 5_000L);
    }
}
