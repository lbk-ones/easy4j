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
package io.github.lbkones.base.diagnostics;

import io.github.lbkones.base.properties.EjSysProperties;
import io.github.lbkones.base.properties.NacosPropetiesParse;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.exception.EasyException;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.context.event.ApplicationFailedEvent;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.diagnostics.FailureAnalysis;
import org.springframework.boot.diagnostics.FailureAnalysisReporter;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.io.IOException;
import java.nio.file.Files;
import java.security.InvalidParameterException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

/**
 * 验证真实 Spring Boot 启动失败报告与独立配置解析，所有用例只使用临时文件和内存属性。
 * 每次启动只在当前线程收集报告，避免影响同一进程中的其他应用。
 */
public class Easy4jFailureAnalyzerTest {
    @Rule
    public TemporaryFolder files = new TemporaryFolder();

    private final Easy4jFailureAnalyzer analyzer = new Easy4jFailureAnalyzer();

    /**
     * 在创建 Bean 时使用与业务模块相同的配置绑定入口。
     */
    @Configuration(proxyBeanMethods = false)
    static class App {
        /**
         * 触发容器创建后的配置转换，验证多层 Bean 创建包装下的诊断。
         *
         * @param environment 当前测试应用的环境
         * @return 绑定后的系统配置
         */
        @Bean
        EjSysProperties settings(Environment environment) {
            return Easy4j.getEjSysPropertiesFromEnv(environment);
        }
    }

    /**
     * 测试类路径中注册的报告接收器。只在启动用例主动绑定集合时保存 Boot 实际选中的诊断。
     */
    public static final class Capture implements FailureAnalysisReporter {
        private static final ThreadLocal<List<FailureAnalysis>> REPORTS = new ThreadLocal<>();

        /**
         * 在启动线程记录最终报告，不修改默认日志接收器的输出。
         *
         * @param analysis Boot 选中的诊断
         */
        @Override
        public void report(FailureAnalysis analysis) {
            List<FailureAnalysis> reports = REPORTS.get();
            if (reports != null) {
                reports.add(analysis);
            }
        }
    }

    /**
     * 端口简写在容器创建前失败，必须能通过 spring.factories 找到分析器并且只报告一次。
     *
     * @throws IOException 写入测试配置失败
     */
    @Test
    public void reportsInvalidPortBeforeContextCreation() throws IOException {
        var report = startFailure("easy4j.server-port=private-input", false);
        assertTrue(report.getCause() instanceof InvalidParameterException);
        assertTrue(report.getDescription().contains("easy4j.server-port"));
        assertTrue(report.getAction().contains("8080"));
    }

    /**
     * Bean 中的布尔属性绑定失败时，优先展示配置项、行号和可用值，不输出原始输入。
     *
     * @throws IOException 写入测试配置失败
     */
    @Test
    public void reportsBindingLocationInsideBeanCreation() throws IOException {
        /*
         * 关闭启动注入，避免虚拟线程配置在环境阶段提前绑定全部属性，确保此处验证 Bean 创建失败。
         */
        var report = startFailure("easy4j.disabled.env.inject=true\neasy4j.druid-enable=private-input", true);
        assertTrue(report.getCause() instanceof BindException);
        assertTrue(report.getDescription().contains("easy4j.druid-enable"));
        assertTrue(report.getDescription().contains("application.properties 第 2 行"));
        assertTrue(report.getAction().contains("true 或 false"));
    }

    /**
     * 自动注入开启时引导处理器会在容器创建前绑定完整配置，数值错误也应指向原文件。
     *
     * @throws IOException 写入测试配置失败
     */
    @Test
    public void reportsNumericBindingDuringEnvironmentPreparation() throws IOException {
        var report = startFailure("easy4j.redis-connection-pool-size=private-input", false);
        assertTrue(report.getDescription().contains("easy4j.redis-connection-pool-size"));
        assertTrue(report.getDescription().contains("第 1 行"));
        assertTrue(report.getAction().contains("整数"));
    }

    /**
     * 验证时长和枚举绑定提供具体示例，方括号内的存储标识不进入报告，仍能定位到类型字段。
     *
     * @throws IOException 写入测试配置失败
     */
    @Test
    public void suggestsDurationAndEnumValues() throws IOException {
        var interval = startFailure("easy4j.ltl.poll-interval=private-input", false);
        assertTrue(interval.getAction().contains("30s"));
        var storage = startFailure("easy4j.storage.stores[private-input].type=unknown", false);
        assertTrue(storage.getDescription().contains("easy4j.storage.stores[*].type"));
        assertTrue(storage.getAction().contains("MINIO"));
    }

    /**
     * 非法 Redis 模式仅提供允许的选项，地址只有认证信息时应准确定位连接简写。
     *
     * @throws IOException 写入测试配置失败
     */
    @Test
    public void reportsRedisAndConnectionErrorsWithoutValues() throws IOException {
        var mode = startFailure("easy4j.redis-enable=true\neasy4j.redis-server-url=localhost:6379\n"
                + "easy4j.redis-connection-type=private-input", false);
        assertTrue(mode.getCause() instanceof EasyException);
        assertTrue(mode.getDescription().contains("easy4j.redis-connection-type"));
        assertTrue(mode.getAction().contains("Single、Sentinel 或 Cluster"));

        var address = startFailure("easy4j.data-source-url=@user:private-input", false);
        assertTrue(address.getDescription().contains("easy4j.data-source-url"));
        assertTrue(address.getCause().getCause() instanceof IllegalArgumentException);
    }

    /**
     * 引导真实应用并捕获最终报告，用失败事件确认出错阶段，启动结束后清除线程绑定。
     *
     * @param properties 写入独立配置目录的内容
     * @param hasContext 是否已创建应用上下文
     * @return Boot 唯一选中的启动诊断
     * @throws IOException 创建临时文件或写入配置失败
     */
    private FailureAnalysis startFailure(String properties, boolean hasContext) throws IOException {
        var config = files.newFolder().toPath().resolve("application.properties");
        Files.writeString(config, properties);
        var app = new SpringApplication(App.class);
        app.setWebApplicationType(WebApplicationType.NONE);
        app.setLogStartupInfo(false);
        var event = new AtomicReference<ApplicationFailedEvent>();
        app.addListeners((ApplicationListener<ApplicationFailedEvent>) event::set);
        var reports = new ArrayList<FailureAnalysis>();
        Capture.REPORTS.set(reports);
        try {
            assertThrows(RuntimeException.class, () -> {
                try (var ignored = app.run("--spring.config.location=" + config.toUri(), "--spring.main.banner-mode=off")) {
                    fail("非法配置未阻止启动");
                }
            });
        } finally {
            Capture.REPORTS.remove();
        }
        assertNotNull(event.get());
        assertEquals(hasContext, event.get().getApplicationContext() != null);
        assertEquals(1, reports.size());
        var report = reports.get(0);
        assertFalse(report.getDescription().contains("private-input"));
        assertFalse(report.getAction().contains("private-input"));
        return report;
    }

    /**
     * 配置订阅只提示实际缺失的字段；仅使用注册中心时不能要求提供文档。
     */
    @Test
    public void distinguishesMissingNacosSettings() {
        var environment = new StandardEnvironment();
        assertNotNull(NacosPropetiesParse.build(environment, false));
        environment.getPropertySources().addFirst(new MapPropertySource("nacos", Map.of(
                "easy4j.nacos-url", "host:8848@user:private-input")));
        var missingIds = assertThrows(IllegalStateException.class,
                () -> NacosPropetiesParse.forConfigClient(environment));
        var ids = analyzer.analyze(new IllegalStateException("wrapper", missingIds));
        assertSame(missingIds, ids.getCause());
        assertTrue(ids.getAction().contains("easy4j.data-ids"));
        assertFalse(ids.getAction().contains("easy4j.nacos-url"));
        assertFalse(ids.getDescription().contains("private-input"));

        environment.getPropertySources().replace("nacos", new MapPropertySource("nacos",
                Map.of("easy4j.data-ids", "test.yaml")));
        var missingUrl = assertThrows(IllegalStateException.class,
                () -> NacosPropetiesParse.build(environment, true));
        var url = analyzer.analyze(missingUrl);
        assertTrue(url.getAction().contains("easy4j.nacos-config-url"));
        assertTrue(url.getAction().contains("easy4j.nacos-url"));
        assertFalse(url.getAction().contains("easy4j.data-ids"));
    }

    /**
     * 必填项检查应显示可用别名，同文案的业务异常和其他前缀的绑定失败仍由原处理器负责。
     */
    @Test
    public void distinguishesRequiredSettingsFromUnrelatedFailures() {
        var environment = new StandardEnvironment();
        var missing = assertThrows(EasyException.class,
                () -> Easy4j.getRequiredEnvProperty("easy4j.nacos-url", String.class, environment));
        var report = analyzer.analyze(missing);
        assertTrue(report.getDescription().contains("easy4j.nacos-url"));
        assertTrue(report.getDescription().contains("spring.cloud.nacos.server-addr"));
        assertNull(analyzer.analyze(new EasyException(missing.getMessage())));

        environment.getPropertySources().addFirst(new MapPropertySource("business", Map.of("app.count", "wrong")));
        var other = assertThrows(BindException.class, () -> Binder.get(environment).bind("app.count", Integer.class));
        assertNull(analyzer.analyze(other));

        /*
         * 清理异常不应替代启动原因，异常链回到已经访问过的对象时应及时退出。
         */
        var first = new IllegalStateException();
        first.initCause(new IllegalArgumentException(first));
        first.addSuppressed(missing);
        assertNull(analyzer.analyze(first));
    }
}
