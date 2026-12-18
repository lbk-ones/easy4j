package io.github.lbkones.jaeger;

import io.github.lbkones.jaeger.opentracing.jdbc.TracingDataSource;
import io.github.lbkones.jaeger.opentracing.web.TracingFilter;
import io.github.lbkones.jaeger.spring.autoconfig.TracerAutoConfiguration;
import io.github.lbkones.jaeger.spring.autoconfig.TracerRegisterAutoConfiguration;
import io.github.lbkones.jaeger.spring.starter.JaegerAutoConfiguration;
import io.jaegertracing.internal.JaegerTracer;
import io.jaegertracing.internal.reporters.InMemoryReporter;
import io.jaegertracing.spi.Reporter;
import io.opentracing.Tracer;
import io.opentracing.noop.NoopTracerFactory;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.annotation.ImportCandidates;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证 Boot 4 的追踪组件发现和按需装配。使用内存上报器与临时数据源，不连接外部采集器。
 */
class JaegerAutoConfigurationTest {
    private final AutoConfigurations configurations = AutoConfigurations.of(JaegerAutoConfiguration.class,
            TracerAutoConfiguration.class, TracerRegisterAutoConfiguration.class);

    /**
     * Boot 必须能够读取三个配置类，引入依赖本身不得创建追踪器或替换数据源。
     */
    @Test
    void discoversOptionalConfigurationWithoutStartingAReporter() {
        var imports = ImportCandidates.load(AutoConfiguration.class, getClass().getClassLoader());
        assertThat(imports.getCandidates()).contains(JaegerAutoConfiguration.class.getName(),
                TracerAutoConfiguration.class.getName(), TracerRegisterAutoConfiguration.class.getName());
        new ApplicationContextRunner().withConfiguration(configurations).run(context -> {
            assertThat(context).doesNotHaveBean(Tracer.class).doesNotHaveBean(Reporter.class)
                    .doesNotHaveBean(TracingFilter.class).doesNotHaveBean(DataSource.class);
        });
    }

    /**
     * 显式开启后在 Servlet 应用中创建追踪器和过滤器。缺少主库时不应产生数据源。
     */
    @Test
    void tracesWebRequestsWithoutRequiringJdbc() {
        var reporter = new InMemoryReporter();
        new WebApplicationContextRunner().withConfiguration(configurations)
                .withPropertyValues("opentracing.jaeger.enabled=true", "spring.application.name=sample")
                .withBean(Reporter.class, () -> reporter)
                .run(context -> {
                    assertThat(context).hasSingleBean(Tracer.class).hasSingleBean(TracingFilter.class)
                            .doesNotHaveBean(DataSource.class);
                    var tracer = context.getBean(Tracer.class);
                    assertThat(tracer).isInstanceOf(JaegerTracer.class);
                    tracer.buildSpan("probe").start().finish();
                    assertThat(reporter.getSpans()).hasSize(1);
                });
    }

    /**
     * 用户已有追踪器时直接复用。仅在启用 JDBC 选项时包装业务数据源，保留原连接池所有者。
     */
    @Test
    void usesExistingTracerAndWrapsAnExplicitDataSource() {
        var tracer = NoopTracerFactory.create();
        new WebApplicationContextRunner().withConfiguration(configurations).withPropertyValues(
                        "opentracing.jaeger.enabled=true", "opentracing.jaeger.enable-web-filter=false",
                        "opentracing.jaeger.enable-datasource-filter=true")
                .withBean(Tracer.class, () -> tracer)
                .withBean("orders", DataSource.class, () -> new DriverManagerDataSource("jdbc:h2:mem:traces"))
                .run(context -> {
                    assertThat(context).hasSingleBean(Tracer.class).doesNotHaveBean(Reporter.class)
                            .doesNotHaveBean(TracingFilter.class);
                    assertThat(context.getBean(Tracer.class)).isSameAs(tracer);
                    assertThat(context.getBean(DataSource.class)).isInstanceOf(TracingDataSource.class);
                });
    }
}
