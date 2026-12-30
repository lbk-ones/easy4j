package io.github.lbkones.sauth.session;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.time.SystemClock;
import io.github.lbkones.sauth.context.Easy4jSecurityContext;
import io.github.lbkones.sauth.domain.SecuritySession;
import io.github.lbkones.sauth.domain.SecurityUser;
import io.github.lbkones.seed.CommonKey;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.env.MockPropertySource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

/**
 * 验证以会话接口注册策略时的依赖注入，以及会话存续期间认证配置的动态读取。
 * 每个用例单独创建并关闭容器，无需外部数据库或 Redis。
 */
class SessionStrategyLifecycleTest {

    /**
     * 验证无数据源时仍按所属应用的配置初始化，并沿用安全上下文的名称优先规则。
     *
     * @param named 是否提供默认名称的安全上下文，缺少时仅提供一个其他名称的候选
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void initializesDatabaseStrategyWithLocalContext(boolean named) {
        var database = spy(new DbSessionStrategy());
        try (var context = new GenericApplicationContext()) {
            context.setEnvironment(new MockEnvironment()
                    .withProperty("easy4j.sauth.enabled", "true")
                    .withProperty("easy4j.sauth.server", "true"));
            var expected = new Easy4jSecurityContext();
            /*
             * 有默认名称时增加同类型候选，确保不会因仅按类型查找而产生歧义。
             */
            if (named) {
                context.getBeanFactory().registerSingleton("otherContext", new Easy4jSecurityContext());
            }
            context.getBeanFactory().registerSingleton(named ? "securityContext" : "customContext", expected);
            context.registerBean(SessionStrategy.class, () -> database);
            context.refresh();

            var strategy = assertInstanceOf(DbSessionStrategy.class, context.getBean(SessionStrategy.class));
            assertSame(expected, strategy.securityContext);
            assertTrue(strategy.sAuthEnable);
            assertTrue(strategy.isServer);
        }
        /*
         * 容器关闭时必须通知实际的数据库策略终止清理任务，即使注册类型仅为会话接口。
         */
        verify(database).stopCleaner();
    }

    /**
     * 验证多个管理器共存时使用指定的 Redis 管理器，缓存未命中返回空值。
     */
    @Test
    void usesNamedSessionCache() {
        try (var context = new GenericApplicationContext()) {
            var cache = new ConcurrentMapCacheManager();
            context.getBeanFactory().registerSingleton("otherCache", new ConcurrentMapCacheManager());
            context.getBeanFactory().registerSingleton(SysConstant.REDIS_CACHE_MANAGER, cache);
            context.registerBean(SessionStrategy.class, RedisSessionStrategy::new);
            context.refresh();

            var strategy = assertInstanceOf(RedisSessionStrategy.class, context.getBean(SessionStrategy.class));
            assertSame(cache, strategy.cacheManager);
            assertNull(strategy.getSession("missing"));
        }
    }

    /**
     * 在同一个缓存策略中调大续期窗口并修改有效期。下一次续期应同时使用两项新值，
     * 创建和续期都不能触发应用根配置绑定。
     */
    @Test
    void renewsCachedSessionsWithCurrentAuthenticationSettings() {
        var environment = new MockEnvironment();
        var source = spy(new MockPropertySource("session")
                .withProperty("easy4j.server-port", "8080")
                .withProperty("easy4j.sauth.session-expire-time-seconds", "60")
                .withProperty("easy4j.sauth.session-refresh-time-remaining", "10"));
        environment.getPropertySources().addFirst(source);
        var strategy = new RedisSessionStrategy();
        strategy.cacheManager = new ConcurrentMapCacheManager();
        long now = SystemClock.now();
        /*
         * 单独执行时，首次生成主键会初始化雪花节点并读取启动配置。
         * 固定本次测试的令牌编号，避免把节点初始化计入会话的配置读取次数。
         */
        try (var ignored = Easy4j.useEnvironment(environment);
             var clock = mockStatic(SystemClock.class);
             var keys = mockStatic(CommonKey.class)) {
            keys.when(CommonKey::gennerString).thenReturn("1");
            clock.when(SystemClock::now).thenReturn(now);
            var session = new SecuritySession().init(SecurityUser.of(1L, "viewer", null));
            var token = strategy.saveSession(session).getShaToken();
            assertEquals(now + 60_000L, strategy.refreshSession(token, null, null).getExpireTimeSeconds());
            source.setProperty("easy4j.sauth.session-refresh-time-remaining", "60");
            source.setProperty("easy4j.sauth.session-expire-time-seconds", "120");
            strategy.refreshSession(token, null, null);
            assertEquals(now + 120_000L, strategy.getSession(token).getExpireTimeSeconds());
            verify(source, never()).getProperty("easy4j.server-port");
        }
    }

    /**
     * 验证缺少专用管理器时容器启动失败，避免将认证会话写入普通缓存。
     */
    @Test
    void rejectsUnrelatedCacheManager() {
        try (var context = new GenericApplicationContext()) {
            context.getBeanFactory().registerSingleton("otherCache", new ConcurrentMapCacheManager());
            context.registerBean(SessionStrategy.class, RedisSessionStrategy::new);
            assertThrows(BeanCreationException.class, context::refresh);
        }
    }
}
