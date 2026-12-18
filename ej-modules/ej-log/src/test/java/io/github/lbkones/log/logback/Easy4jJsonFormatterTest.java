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

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.LoggingEvent;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.logging.logback.StructuredLogEncoder;
import org.springframework.core.env.Environment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证 Boot 结构化编码器实际输出的事件，使用各自独立的 Logback 上下文，
 * 不依赖运行机器的应用配置或线程 MDC。
 */
public class Easy4jJsonFormatterTest {

    /**
     * 事件携带下划线命名的链路标识。事务日志开关未打开时，额外键配置也不能绕过限制。
     *
     * @throws IOException 输出不能解析为 JSON 时抛出
     */
    @Test
    public void usesSnapshotAndKeepsSeataIdentifiersReserved() throws IOException {
        var event = encode(Map.of(
                "easy4j.logback.console-format", "json",
                "easy4j.logback.mdc-keys", Set.of("X-TX-XID", "X-TX-BRANCH-ID", "missing"),
                "easy4j.seata-enable", true),
                Map.of("traceId", "[]", "trace_id", "trace", "span_id", "span",
                        "X-TX-XID", "xid", "X-TX-BRANCH-ID", "99", "password", "secret"));
        assertEquals("trace", event.path("traceId").asString());
        assertEquals("span", event.path("spanId").asString());
        assertFalse(event.has("mdc"));
        assertFalse(event.has("seataXid"));
        assertFalse(event.has("seataBranchId"));
        assertFalse(event.toString().contains("secret"));
    }

    /**
     * 应用可以通过原生配置整体关闭上下文，限制异常长度并调整字段名。
     *
     * @throws IOException 输出不能解析为 JSON 时抛出
     */
    @Test
    public void respectsContextSwitchAndStackTraceLimit() throws IOException {
        var event = encode(Map.of(
                "easy4j.logback.console-format", "json",
                "easy4j.logback.mdc-keys", "tenant",
                "logging.structured.json.context.include", false,
                "logging.structured.json.rename.level", "severity",
                "logging.structured.json.stacktrace.max-length", 160),
                Map.of("traceId", "abc", "tenant", "t1"));
        assertFalse(event.has("traceId"));
        assertFalse(event.has("mdc"));
        assertEquals("WARN", event.path("severity").asString());
        String stack = event.path("stack_trace").asString();
        assertTrue(stack.contains("IllegalStateException"));
        assertTrue(stack.length() <= 160);
    }

    /**
     * 选择三种原生格式时由 Boot 生成各自的字段结构，未配置应用名的 GELF 也携带来源。
     *
     * @throws IOException 输出不能解析为 JSON 时抛出
     */
    @Test
    public void producesNativeEvents() throws IOException {
        var ecs = encode(Map.of("easy4j.logback.console-format", "ecs",
                "easy4j.server-name", "orders"), Map.of());
        assertEquals("orders", ecs.at("/service/name").asString());
        assertEquals("WARN", ecs.at("/log/level").asString());
        var gelf = encode(Map.of("easy4j.logback.console-format", "gelf"), Map.of());
        assertEquals("easy4j-service", gelf.path("host").asString());
        assertEquals("1.1", gelf.path("version").asString());
        assertTrue(gelf.has("short_message"));
        var logstash = encode(Map.of("easy4j.logback.console-format", "logstash"), Map.of());
        assertEquals("orders", logstash.path("logger_name").asString());
        assertEquals("1", logstash.path("@version").asString());
        assertTrue(logstash.has("stack_trace"));
    }

    /**
     * 按 Spring Boot 的环境处理及编码器启动顺序编码一条带异常的事件，检查物理行边界。
     *
     * @param properties 应用日志配置
     * @param mdc 日志事件携带的上下文快照
     * @return 单行日志对应的 JSON 对象
     * @throws IOException 输出不能解析为 JSON 时抛出
     */
    private JsonNode encode(Map<String, Object> properties, Map<String, String> mdc) throws IOException {
        var environment = new StandardEnvironment();
        var sources = environment.getPropertySources();
        sources.remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        sources.remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        sources.addFirst(new MapPropertySource("application", properties));
        new LogbackEnvironment().postProcessEnvironment(environment, new SpringApplication(getClass()));

        var context = new LoggerContext();
        context.putObject(Environment.class.getName(), environment);
        var encoder = new StructuredLogEncoder();
        encoder.setContext(context);
        encoder.setFormat(environment.getRequiredProperty("logging.structured.format.console"));
        try {
            encoder.start();
            var event = new LoggingEvent(getClass().getName(), context.getLogger("orders"), Level.WARN,
                    "第一行\n第二行", new IllegalStateException("失败"), null);
            event.setMDCPropertyMap(mdc);
            String line = new String(encoder.encode(event), StandardCharsets.UTF_8);
            assertTrue(line.endsWith("\n"));
            assertEquals(1, line.lines().count());
            return JsonMapper.shared().readTree(line);
        } finally {
            encoder.stop();
            context.stop();
        }
    }
}
