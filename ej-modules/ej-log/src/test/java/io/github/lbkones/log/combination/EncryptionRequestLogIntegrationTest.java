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
package io.github.lbkones.log.combination;

import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.base.properties.EjLogProperties;
import io.github.lbkones.dbaccess.domain.SysLogRecord;
import io.github.lbkones.log.DbLog;
import io.github.lbkones.log.LogInterceptor;
import io.github.lbkones.log.RequestLog;
import io.github.lbkones.log.operate.OperateLog;
import io.github.lbkones.log.operate.OperationLogAspect;
import io.github.lbkones.log.operate.DbOperate;
import io.github.lbkones.dbaccess.domain.OperationLogs;
import io.github.lbkones.context.Easy4jContext;
import io.github.lbkones.context.Easy4jContextFactory;
import io.github.lbkones.common.utils.ThreadPoolUtils;
import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.webmvc.filter.RequestWrapperFilter;
import io.github.lbkones.encryption.advice.EncryptionResponseBodyAdvice;
import io.github.lbkones.encryption.config.EncryptionProperties;
import io.github.lbkones.encryption.filter.DecryptionFilter;
import io.github.lbkones.encryption.provider.EncryptionProviderFactory;
import io.github.lbkones.encryption.provider.RsaEncryptionProvider;
import io.github.lbkones.encryption.util.SUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.MockedConstruction;
import org.mockito.ArgumentCaptor;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockFilterConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.AsyncHandlerInterceptor;
import org.springframework.web.servlet.HandlerExecutionChain;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import javax.crypto.Cipher;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAKey;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 验证真实 RSA 提供者、请求过滤器和日志拦截器的组合。
 */
class EncryptionRequestLogIntegrationTest {
    private final Environment originalEnvironment = Easy4j.environment;
    private MockedStatic<DbLog> dbLog;
    private MockedStatic<SUtils> encryptionUtils;
    private KeyPair keyPair;
    private EncryptionProperties properties;
    private SysLogRecord record;
    private MockMvc mvc;
    private Controller controller;

    @RestController
    static class Controller {
        volatile Map<String, Object> received;

        @RequestLog(writeToDb = false)
        @PostMapping("/sync")
        public Map<String, Object> sync(@RequestBody Map<String, Object> body) {
            received = body;
            return Map.of("result", "ok");
        }

        @RequestLog(writeToDb = false)
        @PostMapping("/async")
        public Callable<Map<String, Object>> async(@RequestBody Map<String, Object> body) {
            received = body;
            return () -> Map.of("result", "async-ok");
        }

        @RequestLog(writeToDb = false)
        @OperateLog(module = "order", action = "create", description = "创建订单", recordResult = true)
        @PostMapping("/operate")
        public Map<String, Object> operate(@RequestBody Map<String, Object> body) {
            received = body;
            return Map.of("result", "created");
        }

        @RequestLog(writeToDb = false)
        @OperateLog(module = "order", action = "fail")
        @PostMapping("/operate-fail")
        public Map<String, Object> operateFail(@RequestBody Map<String, Object> body) {
            received = body;
            throw new IllegalStateException("订单处理失败");
        }
    }

    /**
     * 初始化本次请求使用的临时密钥、模拟业务控制器和日志记录器，测试完成后释放静态替身。
     *
     * @throws Exception 生成临时密钥或创建 MVC 处理链失败
     */
    @BeforeEach
    void setUp() throws Exception {
        Easy4j.environment = new MockEnvironment();
        keyPair = KeyPairGenerator.getInstance("RSA").generateKeyPair();
        properties = new EncryptionProperties() {
            /**
             * 仅在这个测试容器内将示例控制器当作业务接口，保留其他排除项。
             *
             * @return 不含框架根包的测试排除列表
             */
            @Override
            public String getSkipList() {
                return super.getSkipList().replace("io.github.lbkones.,", "");
            }
        };
        properties.setEnabled(true);
        properties.setDisabledApiEnc(false);
        properties.setEncryptionType("test-rsa-combination");
        properties.setRsaBlockSize(((RSAKey) keyPair.getPrivate()).getModulus().bitLength() / 8);
        RsaEncryptionProvider provider = new RsaEncryptionProvider();
        provider.setPrivateKey(Base64.getEncoder().encodeToString(keyPair.getPrivate().getEncoded()));
        EncryptionProviderFactory.register(properties.getEncryptionType(), provider);
        encryptionUtils = mockStatic(SUtils.class);
        encryptionUtils.when(SUtils::getEncryptProperties).thenReturn(properties);
        dbLog = mockStatic(DbLog.class);
        record = new SysLogRecord();
        dbLog.when(() -> DbLog.beginRequest(anyString(), anyString(), eq(false))).thenReturn(record);
        dbLog.when(() -> DbLog.finishRequest(eq(record), any(), anyLong())).thenAnswer(invocation -> record.toNewLogRecord());
        controller = new Controller();
        mvc = createMvc(controller);
    }

    private MockMvc createMvc(Controller handlerController) throws Exception {
        RequestMappingHandlerMapping mapping = mock(RequestMappingHandlerMapping.class);
        when(mapping.getHandler(any())).thenAnswer(invocation -> {
            HttpServletRequest request = invocation.getArgument(0);
            String method = switch (request.getRequestURI()) {
                case "/async" -> "async";
                case "/operate" -> "operate";
                case "/operate-fail" -> "operateFail";
                default -> "sync";
            };
            return new HandlerExecutionChain(new HandlerMethod(handlerController, Controller.class.getMethod(method, Map.class)));
        });
        RequestWrapperFilter cache = new RequestWrapperFilter();
        MockFilterConfig filterConfig = new MockFilterConfig();
        filterConfig.addInitParameter("easy4j.cache-http-content-length", "128");
        cache.init(filterConfig);
        LogInterceptor logInterceptor = new LogInterceptor();
        AsyncHandlerInterceptor adapter = new AsyncHandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                return logInterceptor.preHandle(request, response, (HandlerMethod) handler);
            }
            @Override
            public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
                logInterceptor.afterCompletion(request, response, ex, (HandlerMethod) handler);
            }
            @Override
            public void afterConcurrentHandlingStarted(HttpServletRequest request, HttpServletResponse response, Object handler) {
                logInterceptor.afterConcurrentHandlingStarted(request, response, (HandlerMethod) handler);
            }
        };
        return MockMvcBuilders.standaloneSetup(handlerController)
                .addFilters(new DecryptionFilter(properties, mapping), cache)
                .addInterceptors(adapter)
                .setControllerAdvice(new EncryptionResponseBodyAdvice(properties))
                .build();
    }

    @AfterEach
    void tearDown() {
        dbLog.close();
        encryptionUtils.close();
        EncryptionProviderFactory.remove(properties.getEncryptionType());
        Easy4j.environment = originalEnvironment;
    }

    private String encryptedRequest(String json) throws Exception {
        Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        cipher.init(Cipher.ENCRYPT_MODE, keyPair.getPublic());
        byte[] data = json.getBytes(StandardCharsets.UTF_8);
        int blockSize = properties.getRsaBlockSize() - 11;
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        for (int offset = 0; offset < data.length; offset += blockSize) {
            output.write(cipher.doFinal(data, offset, Math.min(blockSize, data.length - offset)));
        }
        return "{\"data\":\"" + Base64.getEncoder().encodeToString(output.toByteArray()) + "\"}";
    }

    /**
     * 按独立客户端的约定解开服务端密文。
     *
     * @param json 含 data 字段的加密响应
     * @return 解密后的 JSON 文本
     * @throws Exception 响应解析或解密失败
     */
    private String decryptResponse(String json) throws Exception {
        String data = JacksonUtil.getMapper().readTree(json).get("data").asString();
        byte[] ciphertext = Base64.getDecoder().decode(data);
        Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        cipher.init(Cipher.DECRYPT_MODE, keyPair.getPublic());
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        int blockSize = properties.getRsaBlockSize();
        for (int offset = 0; offset < ciphertext.length; offset += blockSize) {
            output.write(cipher.doFinal(ciphertext, offset, Math.min(blockSize, ciphertext.length - offset)));
        }
        return output.toString(StandardCharsets.UTF_8);
    }

    /**
     * 控制器读取明文，日志隐藏凭据，对外响应只暴露密文数据。
     *
     * @throws Exception 请求加密、MVC 处理或响应解密失败
     */
    @Test
    void decryptedBodyReachesControllerAndLogAndResponseIsEncrypted() throws Exception {
        MvcResult result = mvc.perform(post("/sync").contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                .content(encryptedRequest("{\"name\":\"alice\",\"password\":\"secret\"}")))
                .andExpect(status().isOk()).andReturn();
        assertEquals("alice", controller.received.get("name"));
        assertTrue(record.getParams().contains("alice"));
        assertFalse(record.getParams().contains("secret"));
        assertTrue(result.getResponse().getContentAsString().contains("data"));
        assertFalse(JacksonUtil.getMapper().readTree(result.getResponse().getContentAsString()).has("result"));
        String decrypted = decryptResponse(result.getResponse().getContentAsString());
        assertEquals("ok", JacksonUtil.getMapper().readTree(decrypted).get("result").asString());
    }

    /**
     * 使用独立的 UTF-8 客户端加密中文请求，验证控制器收到完整的非 ASCII 文本。
     * 同时核对请求日志保留业务字段并遮盖嵌套数组中的凭据。
     *
     * @throws Exception 请求加密或 MVC 处理失败时抛出
     */
    @Test
    void utf8ClientPreservesRequestTextAndMasksNestedSecrets() throws Exception {
        String name = "订单\uD83D\uDCE6";
        String request = """
                {"name":"%s","users":[{"PassWord":"private-value","token":"private-token"}]}""".formatted(name);
        mvc.perform(post("/sync").contentType(MediaType.APPLICATION_JSON)
                        .characterEncoding(StandardCharsets.UTF_8)
                        .content(encryptedRequest(request)))
                .andExpect(status().isOk());
        assertEquals(name, controller.received.get("name"));
        var body = JacksonUtil.getMapper().readTree(record.getParams()).path("body");
        assertEquals(name, body.path("name").asString());
        assertEquals("***", body.at("/users/0/PassWord").asString());
        assertEquals("***", body.at("/users/0/token").asString());
        assertFalse(record.getParams().contains("private-"));
    }

    /**
     * 复现请求只声明 JSON 且容器未预设字符集的路径，验证日志缓存包装器不会把
     * 已解密的 UTF-8 字节按 Servlet 默认编码传给控制器。
     *
     * @throws Exception 请求加密或 MVC 处理失败时抛出
     */
    @Test
    void decryptedBodyKeepsUtf8WithoutRequestCharset() throws Exception {
        mvc.perform(post("/sync").contentType(MediaType.APPLICATION_JSON)
                        .content(encryptedRequest("{\"name\":\"订单\"}")))
                .andExpect(status().isOk());
        var logged = JacksonUtil.getMapper().readTree(record.getParams()).at("/body/name");
        assertEquals("订单", logged.asString());
        assertEquals("订单", controller.received.get("name"));
    }

    @Test
    void largeDecryptedBodyReachesControllerAndLogIsTruncated() throws Exception {
        String payload = "a".repeat(400);
        mvc.perform(post("/sync").contentType(MediaType.APPLICATION_JSON)
                .content(encryptedRequest("{\"name\":\"" + payload + "\"}")))
                .andExpect(status().isOk());
        assertEquals(payload, controller.received.get("name"));
        assertTrue(record.getParams().contains("\"truncated\":true"));
        assertTrue(record.getParams().contains("invalid-or-truncated"));
    }

    @Test
    void invalidCiphertextStopsBeforeController() {
        ServletException exception = assertThrows(ServletException.class, () -> mvc.perform(post("/sync").contentType(MediaType.APPLICATION_JSON)
                .content("{\"data\":\"invalid\"}")));
        assertEquals("Decryption failed", exception.getMessage());
        assertNull(controller.received);
        assertNull(record.getParams());
    }

    @Test
    void asyncDispatchKeepsDecryptedBodyAvailableToLog() throws Exception {
        MvcResult initial = mvc.perform(post("/async").contentType(MediaType.APPLICATION_JSON)
                .content(encryptedRequest("{\"name\":\"alice\"}")))
                .andExpect(request().asyncStarted()).andReturn();
        mvc.perform(asyncDispatch(initial)).andExpect(status().isOk());
        assertEquals("alice", controller.received.get("name"));
        assertTrue(record.getParams().contains("alice"));
    }

    @Test
    void encryptedRequestProducesBothRequestAndOperationLogs() throws Exception {
        verifyOperationLog(false);
    }

    @Test
    void failedBusinessMethodProducesFailureOperationLog() throws Exception {
        verifyOperationLog(true);
    }

    /**
     * 通过操作日志切面核对加密接口的正常及异常记录。
     *
     * @param fail 是否触发业务异常
     * @throws Exception 模拟请求、执行切面或读取记录失败
     */
    private void verifyOperationLog(boolean fail) throws Exception {
        Easy4j.environment = new MockEnvironment().withProperty("easy4j.operate-log-enable", "true");
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setThreadFactory(Easy4jThreads.threadFactory(executor.getThreadNamePrefix(), executor));
        executor.initialize();
        Easy4jContext context = mock(Easy4jContext.class);
        when(context.getThreadHashValue(anyString(), anyString())).thenReturn(Optional.of("test-trace"));
        EjLogProperties requestLog = Easy4j.getRequestLogProperties();
        try (MockedStatic<Easy4jContextFactory> contexts = mockStatic(Easy4jContextFactory.class);
             MockedStatic<Easy4j> easy4j = mockStatic(Easy4j.class);
             MockedStatic<ThreadPoolUtils> pools = mockStatic(ThreadPoolUtils.class);
             MockedConstruction<DbOperate> repositories = mockConstruction(DbOperate.class)) {
            contexts.when(Easy4jContextFactory::getContext).thenReturn(context);
            easy4j.when(Easy4j::getContext).thenReturn(context);
            easy4j.when(Easy4j::getRequestLogProperties).thenReturn(requestLog);
            easy4j.when(() -> Easy4j.getProperty("easy4j.operate-log-enable", Boolean.class)).thenReturn(true);
            pools.when(() -> ThreadPoolUtils.getThreadPoolTaskExecutor(anyString(), anyInt(), anyInt(), anyInt()))
                    .thenReturn(executor);
            OperationLogAspect aspect = new OperationLogAspect();
            DbOperate repository = repositories.constructed().get(0);
            AspectJProxyFactory factory = new AspectJProxyFactory(controller);
            factory.setProxyTargetClass(true);
            factory.addAspect(aspect);
            MockMvc combined = createMvc(factory.getProxy());
            String path = fail ? "/operate-fail" : "/operate";
            if (fail) {
                ServletException exception = assertThrows(ServletException.class, () -> combined.perform(
                        post(path).contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                                .content(encryptedRequest("{\"name\":\"alice\"}"))));
                assertNotEquals("Decryption failed", exception.getMessage());
                assertEquals("订单处理失败", exception.getCause().getMessage());
            } else {
                MvcResult result = combined.perform(post(path).contentType(MediaType.APPLICATION_JSON)
                                .accept(MediaType.APPLICATION_JSON)
                                .content(encryptedRequest("{\"name\":\"alice\"}")))
                        .andExpect(status().isOk()).andReturn();
                assertEquals("created", JacksonUtil.getMapper().readTree(
                        decryptResponse(result.getResponse().getContentAsString())).get("result").asString());
            }
            assertEquals("alice", controller.received.get("name"));
            assertTrue(record.getParams().contains("alice"));
            if (fail) {
                dbLog.verify(() -> DbLog.finishRequest(eq(record), any(IllegalStateException.class), anyLong()));
            } else {
                dbLog.verify(() -> DbLog.finishRequest(eq(record), isNull(), anyLong()));
            }
            ArgumentCaptor<OperationLogs> captured = ArgumentCaptor.forClass(OperationLogs.class);
            verify(repository, timeout(5000)).save(captured.capture());
            assertEquals("order", captured.getValue().getModule());
            assertEquals(fail ? "fail" : "create", captured.getValue().getAction());
            assertEquals(fail ? 0 : 1, captured.getValue().getSuccess());
            if (fail) {
                assertEquals("订单处理失败", captured.getValue().getErrorMsg());
            } else {
                assertTrue(captured.getValue().getResponseData().contains("created"));
            }
        } finally {
            executor.shutdown();
        }
    }
}
