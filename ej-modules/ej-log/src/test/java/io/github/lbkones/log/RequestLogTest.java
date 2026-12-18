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
package io.github.lbkones.log;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.base.properties.EjLogProperties;
import io.github.lbkones.common.utils.ThreadPoolUtils;
import io.github.lbkones.dbaccess.OrmInternal;
import io.github.lbkones.log.operate.OperateLogAutoConfiguration;
import io.github.lbkones.log.operate.OperationLogAspect;
import io.github.lbkones.webmvc.filter.RequestWrapperFilter;
import io.github.lbkones.dbaccess.domain.SysLogRecord;
import org.aspectj.lang.ProceedingJoinPoint;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.Environment;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockFilterConfig;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.util.ContentCachingRequestWrapper;
import org.springframework.web.method.HandlerMethod;
import org.springframework.context.ApplicationContext;
import org.mockito.MockedStatic;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RequestLogTest {
    /**
     * 全局禁用自动建表后，即使开启日志和清理，也不创建日志线程、清理任务或操作日志切面。
     */
    @Test
    void skipsLogResourcesWhenAutoDdlIsDisabled() {
        new ApplicationContextRunner()
                .withUserConfiguration(Config.class, OperateLogAutoConfiguration.class)
                .withPropertyValues("easy4j.disabled.db.autoddl=true", "easy4j.request-log.cleanup.enabled=true",
                        "easy4j.operate-log-enable=true", "easy4j.db-request-log-enable=true")
                .run(context -> {
                    assertFalse(context.containsBean("requestLogCleanupScheduler"));
                    assertFalse(context.containsBean("requestLogCleanupRegistration"));
                    assertFalse(context.containsBean("requestLogBatchWriter"));
                    assertFalse(context.containsBean("requestLogExecutor"));
                    assertFalse(context.containsBean("operationLogAspect"));
                });
    }

    /**
     * 关闭自动建表后，验证同步、异步和仅打印请求都不会开始记录，
     * 异步二次派发和完成阶段也不会访问日志上下文。
     *
     * @param method 标注了请求日志的测试方法
     * @param mode 请求日志写入方式
     * @throws Exception 无法解析测试方法
     */
    @ParameterizedTest
    @CsvSource({"writeDatabase,sync", "writeDatabase,async", "printOnly,sync"})
    void skipsRequestLoggingWhenAutoDdlIsDisabled(String method, String mode) throws Exception {
        var environment = new MockEnvironment()
                .withProperty("easy4j.disabled.db.autoddl", "true")
                .withProperty("easy4j.db-request-log-enable", "true")
                .withProperty("easy4j.request-log.write-mode", mode);
        var request = new MockHttpServletRequest("POST", "/orders");
        var response = new MockHttpServletResponse();
        var handler = new HandlerMethod(this, getClass().getMethod(method));
        var interceptor = new LogInterceptor();
        try (var ignored = Easy4j.useEnvironment(environment); var logs = mockStatic(DbLog.class)) {
            assertTrue(interceptor.preHandle(request, response, handler));
            interceptor.afterConcurrentHandlingStarted(request, response, handler);
            interceptor.afterAsyncDispatch(request, response, handler);
            interceptor.afterCompletion(request, response, null, handler);
            logs.verifyNoInteractions();
        }
    }

    /**
     * 直接构造切面也必须跳过初始化和日志采集，业务返回值及异常均原样传递。
     *
     * @throws Throwable 模拟的业务调用出现非预期异常
     */
    @Test
    void bypassesOperationLogWhenAutoDdlIsDisabled() throws Throwable {
        var environment = new MockEnvironment()
                .withProperty("easy4j.disabled.db.autoddl", "true")
                .withProperty("easy4j.operate-log-enable", "true");
        var invocation = mock(ProceedingJoinPoint.class);
        var expected = new IllegalArgumentException("业务失败");
        when(invocation.proceed()).thenReturn("ok").thenThrow(expected);
        try (var ignored = Easy4j.useEnvironment(environment);
             var database = mockStatic(OrmInternal.class);
             var pools = mockStatic(ThreadPoolUtils.class)) {
            var aspect = new OperationLogAspect();
            assertEquals("ok", aspect.around(invocation));
            assertSame(expected, assertThrows(IllegalArgumentException.class, () -> aspect.around(invocation)));
            verify(invocation, times(2)).proceed();
            verifyNoMoreInteractions(invocation);
            database.verifyNoInteractions();
            pools.verifyNoInteractions();
        }
    }

    private final Environment originalEnvironment = Easy4j.environment;
    private final ApplicationContext originalContext = Easy4j.applicationContext;

    @AfterEach
    void restoreEnvironment() {
        Easy4j.environment = originalEnvironment;
        Easy4j.applicationContext = originalContext;
    }

    @RequestLog(writeToDb = false)
    public void printOnly() { }

    @RequestLog
    public void writeDatabase() { }

    public void unannotated() { }

    @Test
    void asyncUnannotatedFailureIsKeptWhenSamplingRateIsZero() throws Exception {
        Easy4j.environment = new MockEnvironment()
                .withProperty("easy4j.db-request-log-enable", "true")
                .withProperty("easy4j.request-log.write-mode", "async")
                .withProperty("easy4j.request-log.rules[0].path", "/temporary/**")
                .withProperty("easy4j.request-log.rules[0].include-unannotated", "true")
                .withProperty("easy4j.request-log.rules[0].sample-rate", "0");
        ApplicationContext applicationContext = mock(ApplicationContext.class);
        RequestLogBatchWriter writer = mock(RequestLogBatchWriter.class);
        Easy4j.applicationContext = applicationContext;
        when(applicationContext.getBean(RequestLogBatchWriter.class)).thenReturn(writer);
        when(writer.submit(any())).thenReturn(true);
        SysLogRecord record = new SysLogRecord();
        SysLogRecord snapshot = new SysLogRecord();
        snapshot.setProcessTime("10");
        snapshot.setStatus("1");
        try (MockedStatic<DbLog> dbLog = mockStatic(DbLog.class)) {
            dbLog.when(() -> DbLog.beginRequest(anyString(), anyString(), eq(false))).thenReturn(record);
            dbLog.when(() -> DbLog.finishRequest(eq(record), isNull(), anyLong())).thenReturn(snapshot);
            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/temporary/test");
            MockHttpServletResponse response = new MockHttpServletResponse();
            HandlerMethod handler = new HandlerMethod(this, getClass().getMethod("unannotated"));
            LogInterceptor interceptor = new LogInterceptor();
            assertTrue(interceptor.preHandle(request, response, handler));
            response.setStatus(500);
            interceptor.afterCompletion(request, response, null, handler);
            assertEquals("0", snapshot.getStatus());
            verify(writer).submit(snapshot);
        }
    }

    @Test
    void unannotatedRequestsRequireExplicitPathOptIn() throws Exception {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("easy4j.db-request-log-enable", "true")
                .withProperty("easy4j.request-log.rules[0].path", "/temporary/**")
                .withProperty("easy4j.request-log.rules[0].mode", "PRINT");
        Easy4j.environment = environment;
        LogInterceptor interceptor = new LogInterceptor();
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/temporary/test");
        Method resolve = LogInterceptor.class.getDeclaredMethod("resolveMode", jakarta.servlet.http.HttpServletRequest.class, RequestLog.class);
        resolve.setAccessible(true);
        assertEquals("OFF", resolve.invoke(interceptor, request, null));
        environment.setProperty("easy4j.request-log.rules[0].include-unannotated", "true");
        assertEquals("PRINT", resolve.invoke(interceptor, request, null));
        request.setRequestURI("/other");
        assertEquals("OFF", resolve.invoke(interceptor, request, null));
        request.setRequestURI("/temporary/test");
        environment.setProperty("easy4j.request-log.rules[0].mode", "DB");
        assertEquals("DB", resolve.invoke(interceptor, request, null));
        environment.setProperty("easy4j.db-request-log-enable", "false");
        assertEquals("OFF", resolve.invoke(interceptor, request, null));
    }

    @Test
    void unsampledUnannotatedRequestDoesNotStartLogging() throws Exception {
        Easy4j.environment = new MockEnvironment()
                .withProperty("easy4j.request-log.rules[0].path", "/temporary/**")
                .withProperty("easy4j.request-log.rules[0].mode", "PRINT")
                .withProperty("easy4j.request-log.rules[0].include-unannotated", "true")
                .withProperty("easy4j.request-log.rules[0].sample-rate", "0");
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/temporary/test");
        HandlerMethod handler = new HandlerMethod(this, getClass().getMethod("unannotated"));
        assertTrue(new LogInterceptor().preHandle(request, new MockHttpServletResponse(), handler));
        assertNull(request.getAttribute(LogInterceptor.class.getName() + ".context"));
    }

    @Test
    void nestedLogConfigurationHasDefaultsWhenNoOptionsAreSet() {
        Easy4j.environment = new MockEnvironment();
        EjLogProperties properties = Easy4j.getEjSysProperties().getRequestLog();
        assertNotNull(properties);
        assertEquals("async", properties.getWriteMode());
        assertEquals(10000, properties.getBatch().getQueueSize());
        assertTrue(properties.getCleanup().isEnabled());
    }

    @Test
    void propertiesBindExistingKeysAndPreserveDefaults() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("easy4j.request-log.write-mode", "async")
                .withProperty("easy4j.request-log.sample-rate", "0.4")
                .withProperty("easy4j.request-log.batch.queue-size", "24")
                .withProperty("easy4j.request-log.executor.core-size", "3")
                .withProperty("easy4j.request-log.cleanup.enabled", "false")
                .withProperty("easy4j.request-log.cleanup.retention-days", "14")
                .withProperty("easy4j.db-request-log-enable", "false")
                .withProperty("easy4j.operate-log-enable", "true")
                .withProperty("easy4j.request-log.rules[0].path", "/orders/**")
                .withProperty("easy4j.request-log.rules[0].sample-rate", "0.2");
        Easy4j.environment = environment;
        EjLogProperties properties = EjLogProperties.current();
        EjLogProperties nested = Easy4j.getEjSysPropertiesFromEnv(environment).getRequestLog();
        assertNotNull(nested);
        assertEquals("async", nested.getWriteMode());
        assertEquals(24, nested.getBatch().getQueueSize());
        assertEquals("async", properties.getWriteMode());
        assertEquals(0.4, properties.getSampleRate());
        assertEquals(24, properties.getBatch().getQueueSize());
        assertEquals(100, properties.getBatch().getSize());
        assertEquals(3, properties.getExecutor().getCoreSize());
        assertFalse(properties.getCleanup().isEnabled());
        assertEquals(14, properties.getCleanup().getRetentionDays());
        assertEquals("0.2", properties.getRules().get(0).get("sample-rate"));
        assertFalse(EjLogProperties.isDbRequestLogEnabled());
        assertTrue(EjLogProperties.isOperateLogEnabled());
        environment.setProperty("easy4j.request-log.write-mode", "sync");
        assertEquals("sync", EjLogProperties.current().getWriteMode());
    }

    @Test
    void samplingAlwaysKeepsFailuresAndSlowRequests() {
        SysLogRecord record = new SysLogRecord();
        record.setStatus("1");
        assertTrue(LogInterceptor.shouldSampleOut(record, 10, 1000, 0, 0.5));
        assertFalse(LogInterceptor.shouldSampleOut(record, 1000, 1000, 0, 0.5));
        record.setStatus("0");
        assertFalse(LogInterceptor.shouldSampleOut(record, 10, 1000, 0, 0.5));
    }

    @Test
    void pathRulesAndAnnotationControlOutput() throws Exception {
        Easy4j.environment = new MockEnvironment()
                .withProperty("easy4j.db-request-log-enable", "true")
                .withProperty("easy4j.request-log.rules[0].path", "/orders/private/**")
                .withProperty("easy4j.request-log.rules[0].mode", "OFF")
                .withProperty("easy4j.request-log.rules[1].path", "/orders/**")
                .withProperty("easy4j.request-log.rules[1].mode", "DB")
                .withProperty("easy4j.request-log.rules[1].sample-rate", "0.2");
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/orders/private/1");
        Method resolve = LogInterceptor.class.getDeclaredMethod("resolveMode", jakarta.servlet.http.HttpServletRequest.class, RequestLog.class);
        resolve.setAccessible(true);
        LogInterceptor interceptor = new LogInterceptor();
        RequestLog database = getClass().getMethod("writeDatabase").getAnnotation(RequestLog.class);
        RequestLog print = getClass().getMethod("printOnly").getAnnotation(RequestLog.class);
        assertEquals("OFF", resolve.invoke(interceptor, request, database));
        request.setRequestURI("/orders/1");
        assertEquals("DB", resolve.invoke(interceptor, request, database));
        assertEquals("PRINT", resolve.invoke(interceptor, request, print));
        Method matchingRule = LogInterceptor.class.getDeclaredMethod("matchingRule", jakarta.servlet.http.HttpServletRequest.class);
        matchingRule.setAccessible(true);
        assertEquals("0.2", ((Map<?, ?>) matchingRule.invoke(interceptor, request)).get("sample-rate"));
    }

    @Test
    void nonJsonBodyRemainsReadableAndCacheIsBounded() throws Exception {
        RequestWrapperFilter filter = new RequestWrapperFilter();
        MockFilterConfig config = new MockFilterConfig();
        config.addInitParameter("easy4j.cache-http-content-length", "4");
        filter.init(config);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/upload");
        request.setContentType("text/plain");
        request.setContent("abcdefgh".getBytes(StandardCharsets.UTF_8));
        filter.doFilter(request, new MockHttpServletResponse(), (wrapped, response) -> {
            ContentCachingRequestWrapper cached = (ContentCachingRequestWrapper) wrapped;
            assertEquals("abcdefgh", new String(cached.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
            assertEquals("abcd", new String(cached.getContentAsByteArray(), StandardCharsets.UTF_8));
        });
    }

    @Test
    void formAndQueryParametersAreRecordedAndMasked() throws Exception {
        Easy4j.environment = new MockEnvironment().withProperty("easy4j.request-log.max-parameter-bytes", "16384");
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/orders");
        request.setContentType("application/x-www-form-urlencoded");
        request.setQueryString("name=alice&%70assword=secret");
        request.addParameter("name", "alice");
        request.addParameter("password", "secret");
        Method collect = LogInterceptor.class.getDeclaredMethod("collectParameters", jakarta.servlet.http.HttpServletRequest.class, jakarta.servlet.http.HttpServletResponse.class);
        collect.setAccessible(true);
        String result = (String) collect.invoke(new LogInterceptor(), request, new MockHttpServletResponse());
        assertTrue(result.contains("form"));
        assertTrue(result.contains("query"));
        assertTrue(result.contains("alice"));
        assertFalse(result.contains("secret"));
    }

    @Test
    void jsonIsCollectedOnlyAfterApplicationReadsIt() throws Exception {
        Easy4j.environment = new MockEnvironment().withProperty("easy4j.request-log.max-parameter-bytes", "16384");
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/orders");
        request.setContentType("application/json");
        request.setContent("{\"name\":\"alice\",\"password\":\"secret\"}".getBytes(StandardCharsets.UTF_8));
        ContentCachingRequestWrapper cached = new ContentCachingRequestWrapper(request, 1024);
        cached.getInputStream().readAllBytes();
        Method collect = LogInterceptor.class.getDeclaredMethod("collectParameters", jakarta.servlet.http.HttpServletRequest.class, jakarta.servlet.http.HttpServletResponse.class);
        collect.setAccessible(true);
        String result = (String) collect.invoke(new LogInterceptor(), cached, new MockHttpServletResponse());
        assertTrue(result.contains("alice"));
        assertFalse(result.contains("secret"));
    }
}
