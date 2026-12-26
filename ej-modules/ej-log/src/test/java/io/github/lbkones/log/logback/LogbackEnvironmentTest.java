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

import ch.qos.logback.classic.PatternLayout;
import io.github.lbkones.base.starter.env.EnvironmentResource;
import io.github.lbkones.pure.net.NetUtil;
import io.github.lbkones.pure.system.SysConstant;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.DefaultPropertiesPropertySource;
import org.springframework.boot.logging.LogFile;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.mock.env.MockEnvironment;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 通过启动期环境处理入口验证日志默认值和覆盖顺序。
 * 每次使用独立的属性源，只检查交给 Spring Boot 的配置，不打开日志文件。
 */
public class LogbackEnvironmentTest {

    private static final String CONSOLE_FORMAT = "logging.structured.format.console";
    private static final String FILE_FORMAT = "logging.structured.format.file";
    private static final String ARCHIVE_PATTERN = "logging.logback.rollingpolicy.file-name-pattern";
    private static final String MAX_FILE_SIZE = "logging.logback.rollingpolicy.max-file-size";

    /**
     * 模拟应用在启动后移除链路转换器，刷新副本应继续计算日志格式，不能重装转换器。
     * 在转换表的锁内恢复测试前的供应器，避免改变其他应用的日志行为。
     */
    @Test
    public void refreshesPatternsWithoutRegisteringConverters() {
        var converters = PatternLayout.DEFAULT_CONVERTER_SUPPLIER_MAP;
        String trace = SysConstant.TRACE_ID_NAME;
        synchronized (converters) {
            var previous = converters.remove(trace);
            try (var context = new GenericApplicationContext()) {
                var live = process(Map.of("spring.application.name", "orders"));
                context.setEnvironment(live);
                context.refresh();
                EnvironmentResource.attach(context);
                assertNotNull(converters.remove(trace));

                /*
                 * 通过默认属性源识别 Spring Cloud 副本，使用新的应用名检查派生值确实重新计算。
                 */
                var copy = new MockEnvironment().withProperty("spring.application.name", "inventory");
                copy.getPropertySources().addLast(live.getPropertySources().get(DefaultPropertiesPropertySource.NAME));
                new LogbackEnvironment().postProcessEnvironment(copy, new SpringApplication(getClass()));
                assertTrue(copy.getRequiredProperty("logging.pattern.console").contains("[inventory]"));
                assertFalse(converters.containsKey(trace));
            } finally {
                if (previous == null) {
                    converters.remove(trace);
                } else {
                    converters.put(trace, previous);
                }
            }
        }
    }

    /**
     * 未配置格式时保留彩色控制台、纯文本文件和按主机名滚动的历史约定。
     */
    @Test
    public void preservesTextAndRollingDefaults() {
        var environment = process(Map.of("spring.application.name", "orders"));
        assertNull(environment.getProperty(CONSOLE_FORMAT));
        assertNull(environment.getProperty(FILE_FORMAT));
        assertEquals("INFO", environment.getProperty("logging.level.root"));
        assertEquals("UTF-8", environment.getProperty("logging.charset.file"));
        String console = environment.getRequiredProperty("logging.pattern.console");
        String file = environment.getRequiredProperty("logging.pattern.file");
        assertTrue(console.contains("%clr("));
        assertFalse(file.contains("%clr("));
        for (String pattern : new String[]{console, file}) {
            assertTrue(pattern.contains("[orders] [%thread]"));
            assertTrue(pattern.contains("%traceId- %msg%n"));
            assertFalse(pattern.contains("X-TX-XID"));
        }
        String base = "logs/" + NetUtil.getLocalhost().getHostName();
        assertEquals(base + ".log", environment.getProperty("logging.file.name"));
        assertEquals(base + ".%d{yyyy-MM-dd}.%i.log", environment.getProperty(ARCHIVE_PATTERN));
        assertEquals("200MB", environment.getProperty(MAX_FILE_SIZE));
    }

    /**
     * 单服务链路从 MDC 读取，Seata 原生启用键和事务日志开关同时生效时才追加事务信息。
     */
    @Test
    public void preservesTraceAndSeataSwitches() {
        var environment = process(Map.of(
                "easy4j.simple-link-tracking", "true",
                "seata.enabled", "true",
                "easy4j.seata-tx-log", "true"));
        String trace = "%X{traceId:-[]} [%X{X-TX-XID:-}-%X{X-TX-BRANCH-ID:-}]";
        assertTrue(environment.getRequiredProperty("logging.pattern.console").contains(trace));
        assertTrue(environment.getRequiredProperty("logging.pattern.file").contains(trace));
        var disabled = process(Map.of("easy4j.seata-tx-log", "true"));
        assertFalse(disabled.getRequiredProperty("logging.pattern.console").contains("X-TX-XID"));
    }

    /**
     * 文件单独使用 JSON 时，控制台保留文本，当前文件和归档使用同一自定义目录。
     */
    @Test
    public void usesConfiguredDirectoryForJsonFile() {
        var environment = process(Map.of(
                "easy4j.log-path", "collector",
                "easy4j.logback.file-format", "json"));
        assertNull(environment.getProperty(CONSOLE_FORMAT));
        assertEquals(Easy4jJsonFormatter.class.getName(), environment.getProperty(FILE_FORMAT));
        String base = "collector/" + NetUtil.getLocalhost().getHostName();
        assertEquals(base + ".log", environment.getProperty("logging.file.name"));
        assertEquals(base + ".%d{yyyy-MM-dd}.%i.log", environment.getProperty(ARCHIVE_PATTERN));
        /*
         * Spring Cloud 可能再次处理同一环境。重新计算时不应把第一次注入的文件名当成应用配置。
         */
        ConfigurationPropertySources.attach(environment);
        new LogbackEnvironment().postProcessEnvironment(environment, new SpringApplication(getClass()));
        assertEquals(base + ".log", environment.getProperty("logging.file.name"));
        assertEquals(base + ".%d{yyyy-MM-dd}.%i.log", environment.getProperty(ARCHIVE_PATTERN));
    }

    /**
     * 采集标准输出时关闭默认落盘，控制台格式独立生效，Boot 不创建文件目标。
     */
    @Test
    public void supportsConsoleWithoutDefaultLogFile() {
        var environment = process(Map.of(
                "easy4j.logback.console-format", "json",
                "easy4j.logback.file-enabled", "false"));
        assertEquals(Easy4jJsonFormatter.class.getName(), environment.getProperty(CONSOLE_FORMAT));
        assertEquals("off", environment.getProperty("spring.main.banner-mode"));
        assertEquals("UTF-8", environment.getProperty("logging.charset.console"));
        assertNull(LogFile.get(environment));
        assertNull(environment.getProperty(ARCHIVE_PATTERN));
        assertNull(environment.getProperty(MAX_FILE_SIZE));
    }

    /**
     * 容器通过环境变量启用控制台采集，优先于文件内的文本默认值。
     * Spring 环境变量使用去掉短横线后的大写配置名。
     */
    @Test
    public void supportsContainerEnvironmentVariables() {
        var environment = process(Map.of("easy4j.logback.console-format", "text"));
        environment.getPropertySources().addFirst(new SystemEnvironmentPropertySource(
                StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, Map.of(
                "EASY4J_LOGBACK_CONSOLEFORMAT", "json",
                "EASY4J_LOGBACK_FILEENABLED", "false")));
        new LogbackEnvironment().postProcessEnvironment(environment, new SpringApplication(getClass()));
        assertEquals(Easy4jJsonFormatter.class.getName(), environment.getProperty(CONSOLE_FORMAT));
        assertNull(LogFile.get(environment));
    }

    /**
     * 显式文件名或路径由 Boot 解析，关闭默认落盘也不屏蔽应用自己的文件目标。
     */
    @Test
    public void leavesExplicitFileLocationsAndArchivesToBoot() {
        var named = process(Map.of(
                "logging.file.name", "custom/orders.log",
                "easy4j.logback.file-enabled", "false"));
        assertEquals("custom/orders.log", LogFile.get(named).toString());
        assertNull(named.getProperty(ARCHIVE_PATTERN));
        var directory = process(Map.of("logging.file.path", "custom"));
        assertEquals(Path.of("custom", "spring.log"), Path.of(LogFile.get(directory).toString()));
        assertNull(directory.getProperty(ARCHIVE_PATTERN));
    }

    /**
     * 分别选择两端的内置格式，确认枚举映射为 Boot 接受的小写格式标识。
     */
    @Test
    public void mapsNativeFormatsIndependently() {
        var environment = process(Map.of(
                "easy4j.logback.console-format", "ECS",
                "easy4j.logback.file-format", "logstash"));
        assertEquals("ecs", environment.getProperty(CONSOLE_FORMAT));
        assertEquals("logstash", environment.getProperty(FILE_FORMAT));
        var graylog = process(Map.of("easy4j.logback.console-format", "gelf"));
        assertEquals("gelf", graylog.getProperty(CONSOLE_FORMAT));
        assertNull(graylog.getProperty(FILE_FORMAT));
    }

    /**
     * 应用原生配置优先于格式简写和模块提供的默认值。
     */
    @Test
    public void respectsExplicitLoggingProperties() {
        var environment = process(Map.of(
                "easy4j.logback.console-format", "json",
                CONSOLE_FORMAT, "ecs",
                "logging.pattern.file", "%msg%n",
                "logging.level.root", "WARN",
                ARCHIVE_PATTERN, "app.%d.%i.gz",
                MAX_FILE_SIZE, "50MB"));
        assertEquals("ecs", environment.getProperty(CONSOLE_FORMAT));
        assertEquals("%msg%n", environment.getProperty("logging.pattern.file"));
        assertEquals("WARN", environment.getProperty("logging.level.root"));
        assertEquals("app.%d.%i.gz", environment.getProperty(ARCHIVE_PATTERN));
        assertEquals("50MB", environment.getProperty(MAX_FILE_SIZE));
    }

    /**
     * 不支持的格式应在引导期暴露错误配置键，避免采集器悄然收到文本日志。
     */
    @Test
    public void rejectsUnknownFormatAtStartup() {
        String key = "easy4j.logback.console-format";
        BindException failure = assertThrows(BindException.class, () -> process(Map.of(key, "unknown")));
        assertEquals(key, failure.getName().toString());
    }

    /**
     * 按正常启动顺序向隔离的 Spring 环境注入模块配置。
     *
     * @param properties 本用例提供的应用属性，可为空映射
     * @return 已执行日志环境处理器的环境
     * @throws BindException 日志配置无法绑定时抛出
     */
    private StandardEnvironment process(Map<String, Object> properties) {
        var environment = new StandardEnvironment();
        /*
         * 排除运行机器与同一 JVM 中其他应用遗留的日志属性，只保留本用例的输入。
         */
        var sources = environment.getPropertySources();
        sources.remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        sources.remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        sources.addFirst(new MapPropertySource("application", properties));
        new LogbackEnvironment().postProcessEnvironment(environment, new SpringApplication(getClass()));
        return environment;
    }
}
