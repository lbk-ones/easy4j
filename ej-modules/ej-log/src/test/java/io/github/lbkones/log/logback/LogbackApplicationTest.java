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
package io.github.lbkones.log.logback;

import ch.qos.logback.classic.LoggerContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import io.github.lbkones.base.starter.env.Easy4j;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.AnnotatedElementContext;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.io.TempDirFactory;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Map;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 通过 Spring Boot 实际启动链验证编码、控制台及滚动文件。
 * 测试串行占用当前 JVM 的日志系统，结束时恢复标准输出和系统属性，释放临时日志文件。
 */
public class LogbackApplicationTest {

    /**
     * 当前测试独占的应用配置和日志目录，由 JUnit 在关闭日志系统后清理。
     */
    @TempDir(factory = LogDirectory.class)
    Path directory;

    private final ByteArrayOutputStream output = new ByteArrayOutputStream();
    private final PrintStream capture = new PrintStream(output, false, StandardCharsets.UTF_8);
    private final PrintStream original = System.out;
    private final Properties properties = System.getProperties();
    private final Map<String, String> previousMdc = MDC.getCopyOfContextMap();

    /**
     * Boot 在日志初始化时写入 JVM 属性。隔离每次启动的格式、文件名、标准输出及线程上下文。
     */
    @BeforeEach
    public void captureOutput() {
        System.setProperties((Properties) properties.clone());
        System.setOut(capture);
        MDC.clear();
    }

    /**
     * 释放临时文件句柄，恢复测试前的输出流、属性和 MDC。
     */
    @AfterEach
    public void releaseOutput() {
        System.setOut(original);
        System.setProperties(properties);
        MDC.setContextMap(previousMdc);
        ((LoggerContext) LoggerFactory.getILoggerFactory()).reset();
        capture.close();
    }

    /**
     * 只采集标准输出时不创建文件 appender，启动阶段也应输出可解析的 JSON。
     *
     * @throws Exception 应用启动失败或输出无法解析时抛出
     */
    @Test
    public void writesOnlyToStandardOutput() throws Exception {
        try (var context = start("--easy4j.logback.console-format=json", "--easy4j.logback.file-enabled=false")) {
            var root = ((LoggerContext) LoggerFactory.getILoggerFactory()).getLogger(Logger.ROOT_LOGGER_NAME);
            assertNotNull(root.getAppender("CONSOLE"));
            assertNull(root.getAppender("FILE"));
            root.info("标准输出");
            assertNull(context.getEnvironment().getProperty("logging.file.name"));
        }
        var lines = output.toString(StandardCharsets.UTF_8).lines().toList();
        JsonMapper json = JsonMapper.shared();
        for (String line : lines) {
            assertTrue(json.readTree(line).isObject());
        }
        assertEquals("标准输出", json.readTree(lines.get(lines.size() - 1)).path("message").asString());
    }

    /**
     * 仅开启文件 JSON 时，控制台继续走原先的默认链路占位符，避免生成转换器解析错误。
     *
     * @throws Exception 应用启动、文件读取或 JSON 解析失败时抛出
     */
    @Test
    public void retainsTextConsoleWithStructuredFile() throws Exception {
        var file = directory.resolve("mixed.log");
        try (var context = start("--spring.main.banner-mode=off", "--easy4j.logback.file-format=json",
                "--logging.file.name=" + file)) {
            LoggerFactory.getLogger("orders").info("mixed output");
        }
        /*
         * 文本控制台继续使用平台字符集，文件的结构化编码独立使用 UTF-8。
         */
        String console = output.toString(Charset.defaultCharset());
        assertTrue(console.contains("[]- mixed output"), console);
        assertFalse(console.contains("PARSER_ERROR"));
        var lines = Files.readAllLines(file);
        assertEquals("mixed output", JsonMapper.shared().readTree(lines.get(lines.size() - 1)).path("message").asString());
    }

    /**
     * 两种配置文件下，一次异常调用都只应产生一行 JSON。引号、换行、中文和堆栈应能还原，
     * 业务 MDC 不得覆盖保留字段，事件之间也不能串用上下文。
     *
     * @param format 启动配置扩展名，取 properties 或 yaml
     * @throws Exception 临时配置、应用启动或输出解析失败时抛出
     */
    @ParameterizedTest
    @ValueSource(strings = {"properties", "yaml"})
    public void collectsConsoleAndFileEventsFromApplicationConfig(String format) throws Exception {
        var file = directory.resolve("orders.log");
        /*
         * 使用同一组输出选项，验证 Properties 逗号列表与 YAML 数组绑定到相同的 MDC 清单。
         * 正斜线保证 Windows 上的路径不会作为 Properties 转义字符处理。
         */
        String config = "properties".equals(format) ? """
                easy4j.server-name=orders
                easy4j.seata-enable=true
                easy4j.seata-tx-log=true
                easy4j.logback.console-format=json
                easy4j.logback.file-format=json
                easy4j.logback.mdc-keys=tenantId,message,traceId
                logging.file.name=%s
                logging.structured.json.add.region=east
                """ : """
                easy4j:
                  server-name: orders
                  seata-enable: true
                  seata-tx-log: true
                  logback:
                    console-format: json
                    file-format: json
                    mdc-keys: [tenantId, message, traceId]
                logging:
                  file:
                    name: '%s'
                  structured:
                    json:
                      add:
                        region: east
                """;
        Files.writeString(directory.resolve("application." + format),
                config.formatted(file.toString().replace('\\', '/')));
        String message = "订单 \"A\"\\B\r\n第二行\t\u0001";
        try (var context = start("--spring.profiles.active=test")) {
            var settings = Easy4j.getEjSysPropertiesFromEnv(context.getEnvironment()).getLogback();
            assertTrue(settings.getMdcKeys().contains("tenantId"));
            var logger = LoggerFactory.getLogger("orders.checkout");
            MDC.setContextMap(Map.of("traceId", "[abc]", "spanId", "span-1", "tenantId", "t1",
                    "message", "custom", "token", "private", "X-TX-XID", "tx", "X-TX-BRANCH-ID", "42"));
            logger.error("失败 {}", message, new IllegalStateException("outer", new RuntimeException("inner")));
            assertEquals("[abc]", MDC.get("traceId"));
            MDC.clear();
            logger.info("完成");
        }

        /*
         * 逐行读取真实输出，独立验证两端未出现额外的横幅、颜色转义和多行堆栈。
         */
        var console = output.toString(StandardCharsets.UTF_8).lines().toList();
        assertEquals(Files.readAllLines(file), console);
        JsonMapper json = JsonMapper.shared();
        var events = new ArrayList<JsonNode>();
        for (String line : console) {
            JsonNode event = json.readTree(line);
            assertTrue(event.isObject());
            if ("orders.checkout".equals(event.path("logger").asString())) {
                events.add(event);
            }
        }
        assertEquals(2, events.size());
        JsonNode error = events.get(0);
        Instant.parse(error.path("@timestamp").asString());
        assertEquals("orders", error.path("service").asString());
        assertFalse(error.path("host").asString().isBlank());
        assertTrue(error.path("pid").isIntegralNumber());
        assertEquals("test", error.path("profiles").get(0).asString());
        assertEquals("east", error.path("region").asString());
        assertEquals("orders.checkout", error.path("logger").asString());
        assertEquals("ERROR", error.path("level").asString());
        assertEquals("失败 " + message, error.path("message").asString());
        assertEquals("abc", error.path("traceId").asString());
        assertEquals("span-1", error.path("spanId").asString());
        assertEquals("tx", error.path("seataXid").asString());
        assertEquals("42", error.path("seataBranchId").asString());
        assertEquals("t1", error.path("mdc").path("tenantId").asString());
        assertEquals("custom", error.path("mdc").path("message").asString());
        assertEquals(2, error.path("mdc").size());
        assertFalse(error.toString().contains("private"));
        assertEquals(IllegalStateException.class.getName(), error.path("errorType").asString());
        assertTrue(error.path("stack_trace").asString().contains("RuntimeException: inner"));
        JsonNode next = events.get(1);
        assertEquals("完成", next.path("message").asString());
        assertFalse(next.has("mdc"));
        assertFalse(next.has("traceId"));
        assertFalse(next.has("stack_trace"));
    }

    /**
     * 使用当前用例的临时目录加载本地配置，避免读取机器上的项目配置。
     *
     * @param args 当前用例的启动参数
     * @return 由调用方在断言结束后关闭的应用上下文
     */
    private ConfigurableApplicationContext start(String... args) {
        var app = new SpringApplication(App.class);
        app.setWebApplicationType(WebApplicationType.NONE);
        app.setDefaultProperties(Map.of("spring.config.location", directory.toUri().toString()));
        app.setLogStartupInfo(false);
        return app.run(args);
    }

    /**
     * 仅加载框架的启动监听器和环境处理器，无需业务自动装配或外部服务。
     */
    @Configuration(proxyBeanMethods = false)
    static class App {
    }

    /**
     * 让滚动文件使用构建目录，避免 Logback 将系统临时目录中的花括号当作正则表达式解析。
     * JUnit 在用例执行完毕后清理各自的目录。
     */
    static class LogDirectory implements TempDirFactory {
        /**
         * 为当前用例创建独占的日志目录。
         *
         * @param element 标注临时目录的测试成员
         * @param context 当前用例的扩展上下文
         * @return 构建目录下的独立临时目录
         * @throws IOException 无法创建目录时抛出
         */
        @Override
        public Path createTempDirectory(AnnotatedElementContext element, ExtensionContext context) throws IOException {
            return Files.createTempDirectory(Files.createDirectories(Path.of("target")), "logback-");
        }
    }
}
