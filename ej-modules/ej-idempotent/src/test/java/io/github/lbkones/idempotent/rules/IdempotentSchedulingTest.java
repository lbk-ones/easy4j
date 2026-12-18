package io.github.lbkones.idempotent.rules;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.context.api.idempotent.Easy4jIdempotentStorage;
import io.github.lbkones.dbaccess.OrmInternal;
import io.github.lbkones.idempotent.Config;
import io.github.lbkones.idempotent.IdempotentHandlerInterceptor;
import io.github.lbkones.idempotent.IdempotentToolFactory;
import io.github.lbkones.idempotent.StorageTypeEnum;
import io.github.lbkones.idempotent.WebIdempotent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.web.method.HandlerMethod;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

/**
 * 回归幂等组件装配和清理任务登记。关闭自动建表后跳过数据库幂等，Redis 仍执行防重。
 */
class IdempotentSchedulingTest {
    /**
     * 模拟默认选择存储的接口，使用全局幂等键隔离登录状态对测试的影响。
     */
    @WebIdempotent(globalIdempotent = true)
    public void automatic() {
    }

    /**
     * 模拟明确要求数据库存储的接口，即使开启 Redis 也不应切换存储。
     */
    @WebIdempotent(storageType = StorageTypeEnum.DB, globalIdempotent = true)
    public void database() {
    }

    /**
     * 模拟已提供 Redis 存储且接口明确指定 Redis 的场景。
     */
    @WebIdempotent(storageType = StorageTypeEnum.REDIS, globalIdempotent = true)
    public void redis() {
    }

    /**
     * 没有幂等工厂和数据源时验证默认或显式数据库入口直接放行，也不登记解锁凭据。
     *
     * @param method 控制器测试方法名
     * @param redisEnabled 是否允许默认选择 Redis
     * @throws Exception 无法解析测试方法
     */
    @ParameterizedTest
    @CsvSource({"automatic,false", "database,false", "database,true"})
    void bypassesDatabaseBeforeLookingUpFactory(String method, boolean redisEnabled) throws Exception {
        var environment = new MockEnvironment()
                .withProperty("easy4j.disabled.db.autoddl", "true")
                .withProperty("easy4j.redis-enable", Boolean.toString(redisEnabled));
        var interceptor = spy(new IdempotentHandlerInterceptor());
        var handler = new HandlerMethod(this, getClass().getMethod(method));
        var request = new MockHttpServletRequest("POST", "/orders");
        var response = new MockHttpServletResponse();
        try (var ignored = Easy4j.useEnvironment(environment)) {
            assertThat(interceptor.preHandle(request, response, handler)).isTrue();
            interceptor.afterCompletion(request, response, null, handler);
            verify(interceptor, never()).idempotentToolFactory();
            assertThat(request.getAttribute(IdempotentHandlerInterceptor.IDENTIFY_KEY)).isNull();
            assertThat(request.getAttribute(IdempotentHandlerInterceptor.WEB_ANNOTATION_KEY)).isNull();
        }
    }

    /**
     * 未设置关闭开关时仍执行数据库防重，验证正常请求获得的锁在完成后释放。
     *
     * @throws Exception 无法解析测试方法
     */
    @Test
    void keepsDatabaseIdempotencyByDefault() throws Exception {
        var factory = mock(IdempotentToolFactory.class);
        var storage = mock(Easy4jIdempotentStorage.class, CALLS_REAL_METHODS);
        var interceptor = spy(new IdempotentHandlerInterceptor());
        doReturn(factory).when(interceptor).idempotentToolFactory();
        when(factory.getKeyGenerator("token")).thenReturn(new TokenEasy4jIdempotentKeyGenerator());
        when(factory.getStorage(StorageTypeEnum.DB)).thenReturn(storage);
        var handler = new HandlerMethod(this, getClass().getMethod("automatic"));
        var request = new MockHttpServletRequest("POST", "/orders");
        var response = new MockHttpServletResponse();
        when(storage.acquireLock(anyString(), eq(300), same(request))).thenAnswer(invocation -> {
            request.setAttribute(Easy4jIdempotentStorage.IS_LOCK, "1");
            return true;
        });
        try (var ignored = Easy4j.useEnvironment(new MockEnvironment())) {
            assertThat(interceptor.preHandle(request, response, handler)).isTrue();
            interceptor.afterCompletion(request, response, null, handler);
            /*
             * 默认重载仍调用已有数据库存储的单参数释放入口。
             */
            verify(storage).releaseLock((String) request.getAttribute(IdempotentHandlerInterceptor.IDENTIFY_KEY));
        }
    }

    /**
     * 只提供 Redis 存储时验证自动选择和显式指定均可加锁、拒绝重复请求和释放。
     * 被拒绝的请求不能释放当前持有者的锁。
     *
     * @param method 控制器测试方法名
     * @param redisEnabled 是否允许默认选择 Redis
     */
    @ParameterizedTest
    @CsvSource({"automatic,true", "redis,false"})
    void keepsRedisWithoutDataSource(String method, boolean redisEnabled) {
        var storage = mock(Easy4jIdempotentStorage.class, CALLS_REAL_METHODS);
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(Config.class))
                .withBean("redisIdempotentStorage", Easy4jIdempotentStorage.class, () -> storage)
                .withPropertyValues("easy4j.disabled.db.autoddl=true", "easy4j.redis-enable=" + redisEnabled)
                .run(context -> {
                    assertThat(context).doesNotHaveBean(DbEasy4jIdempotentStorage.class);
                    var interceptor = new IdempotentHandlerInterceptor();
                    var handler = new HandlerMethod(this, getClass().getMethod(method));
                    var first = new MockHttpServletRequest("POST", "/orders");
                    var duplicate = new MockHttpServletRequest("POST", "/orders");
                    var response = new MockHttpServletResponse();
                    when(storage.acquireLock(anyString(), eq(300), same(first))).thenAnswer(invocation -> {
                        first.setAttribute(Easy4jIdempotentStorage.IS_LOCK, "1");
                        return true;
                    });
                    try (var ignored = Easy4j.useApplicationContext(context.getSourceApplicationContext())) {
                        assertThat(interceptor.preHandle(first, response, handler)).isTrue();
                        String key = (String) first.getAttribute(IdempotentHandlerInterceptor.IDENTIFY_KEY);
                        assertThat(key).isNotBlank();
                        assertThrows(EasyException.class, () -> interceptor.preHandle(duplicate, response, handler));
                        verify(storage).acquireLock(key, 300, duplicate);
                        interceptor.afterCompletion(duplicate, response, null, handler);
                        verify(storage, never()).releaseLock(anyString(), any());
                        interceptor.afterCompletion(first, response, null, handler);
                        verify(storage).releaseLock(key, first);
                    }
                });
    }

    /**
     * 模拟应用由 Spring Boot 自动提供数据源，验证装配顺序不会导致写接口缺少幂等工厂。
     * 没有数据源也没有 Redis 存储时跳过配置，测试上下文退出时自动关闭连接池。
     */
    @Test
    void registersRequestIdempotencyAfterDataSource() {
        var runner = new ApplicationContextRunner()
                .withPropertyValues("easy4j.disabled.db.autoddl=true");
        runner.withConfiguration(AutoConfigurations.of(Config.class))
                .run(context -> assertThat(context).doesNotHaveBean(IdempotentToolFactory.class));
        runner.withConfiguration(AutoConfigurations.of(Config.class, DataSourceAutoConfiguration.class))
                .run(context -> {
                    assertThat(context).hasSingleBean(IdempotentToolFactory.class);
                    var factory = context.getBean(IdempotentToolFactory.class);
                    assertThat(factory.getKeyGenerator("token")).isInstanceOf(TokenEasy4jIdempotentKeyGenerator.class);
                    assertThat(factory.getStorage(StorageTypeEnum.DB)).isInstanceOf(DbEasy4jIdempotentStorage.class);
                });
    }

    /**
     * 用独立登记器验证禁用和默认场景，测试期间不启动真正的调度线程。
     *
     * @throws Exception 存储初始化失败
     */
    @Test
    void registersCleanupOnlyWhenEnabled() throws Exception {
        var environment = new MockEnvironment().withProperty("easy4j.disabled.db.autoddl", "true");
        try (var ignored = Easy4j.useEnvironment(environment); var orm = mockStatic(OrmInternal.class)) {
            var registrar = new ScheduledTaskRegistrar();
            var storage = new DbEasy4jIdempotentStorage();
            storage.afterPropertiesSet();
            storage.configureTasks(registrar);
            storage.scheduleIdempotentDb();
            orm.verifyNoInteractions();
            assertEquals(0, registrar.getFixedRateTaskList().size());
            environment.setProperty("easy4j.disabled.db.autoddl", "false");
            var enabled = new DbEasy4jIdempotentStorage();
            enabled.afterPropertiesSet();
            enabled.configureTasks(registrar);
            assertEquals(1, registrar.getFixedRateTaskList().size());
        }
    }
}
