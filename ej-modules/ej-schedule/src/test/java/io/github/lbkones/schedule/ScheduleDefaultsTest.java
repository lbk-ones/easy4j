package io.github.lbkones.schedule;

import io.github.lbkones.base.properties.ScheduleProperties;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.schedule.dispatchfixture.DispatchFixtures;
import org.junit.jupiter.api.Test;
import org.quartz.Scheduler;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.quartz.autoconfigure.QuartzAutoConfiguration;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.PropertiesPropertySource;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 从环境处理器到容器刷新验证调度缺省配置，防止改名造成扫描与装配角色不一致。
 */
class ScheduleDefaultsTest {

    /**
     * 应用仅引入 Starter 且未添加 Quartz 核心包时，Boot 4 的独立自动配置模块
     * 和 Easy4j 调度配置都应退让，容器可正常刷新。
     *
     * @throws IOException 测试类加载器关闭失败时抛出
     */
    @Test
    void skipsSchedulingWithoutQuartzCore() throws IOException {
        try (var loader = new FilteredClassLoader("org.quartz")) {
            new ApplicationContextRunner()
                    .withClassLoader(loader)
                    .withConfiguration(AutoConfigurations.of(QuartzAutoConfiguration.class, Config.class))
                    .run(context -> {
                        assertThat(context).hasNotFailed();
                        assertThat(context).doesNotHaveBean(QuartzAutoConfiguration.class);
                        assertThat(context).doesNotHaveBean(Config.class);
                        assertThat(context).doesNotHaveBean(Scheduler.class);
                    });
        }
    }

    /**
     * 无数据源、无注册中心、无调度参数的单机应用直接使用内存调度，
     * 分发任务也可以通过本地同名处理器执行。
     *
     * @throws Exception 容器启动、调度或等待处理器执行出错
     */
    @Test
    void runsLocalHandlerWithoutAnySettings() throws Exception {
        var environment = new MockEnvironment();
        try (var ignored = Easy4j.useEnvironment(environment);
             var application = new AnnotationConfigApplicationContext()) {
            var processor = new Environment();
            processor.configEnvironment = environment;
            environment.getPropertySources().addLast(
                    new PropertiesPropertySource(processor.getName(), processor.getProperties()));
            processor.handlerEnvironMent(environment, null);
            application.setEnvironment(environment);
            application.register(DispatchFixtures.class, QuartzAutoConfiguration.class, Config.class);
            application.refresh();

            var options = application.getBean(ScheduleProperties.class);
            assertThat(options.getRole()).isEqualTo(ScheduleProperties.Role.CENTER);
            assertThat(options.getPort()).isEqualTo(19010);
            assertThat(options.getNamespace()).isEqualTo("easy4j-schedule");
            assertThat(options.getRegistryNacos().getGroup()).isEqualTo("EASY4J_SCHEDULE");
            assertThat(options.getRegisterType()).isEqualTo("JDBC");
            Scheduler scheduler = application.getBean(Scheduler.class);
            assertThat(scheduler.isStarted()).isTrue();
            assertThat(scheduler.getMetaData().isJobStoreSupportsPersistence()).isFalse();
            scheduler.triggerJob(DispatchIntegrationTest.KEY);
            String executionId = application.getBean(DispatchFixtures.class).received.poll(5, TimeUnit.SECONDS);
            assertThat(executionId).isNotBlank().isNotEqualTo("original");
        }
    }

    /**
     * 验证调度角色、命名空间、日志及清理开关的绑定，并拒绝非法端口。
     */
    @Test
    void bindsScheduleOptionsAndValidatesPort() {
        var environment = new MockEnvironment()
                .withProperty("easy4j.schedule.role", "worker")
                .withProperty("easy4j.schedule.namespace", "billing")
                .withProperty("easy4j.schedule.print-log", "false")
                .withProperty("easy4j.schedule.restart-check-delete", "false");
        Config config = new Config();
        assertThat(Config.worker(environment)).isTrue();
        assertThat(config.scheduleOptions(environment).getPort()).isEqualTo(19010);
        assertThat(config.scheduleOptions(environment).isPrintLog()).isFalse();
        assertThat(config.scheduleOptions(environment).isRestartCheckDelete()).isFalse();
        environment.setProperty("easy4j.schedule.print-log", "true");
        environment.setProperty("easy4j.schedule.restart-check-delete", "true");
        environment.setProperty("easy4j.schedule.role", "CENTER");
        environment.setProperty("easy4j.schedule.port", "19011");
        var options = config.scheduleOptions(environment);
        assertThat(options.getRole()).isEqualTo(ScheduleProperties.Role.CENTER);
        assertThat(options.isPrintLog()).isTrue();
        assertThat(options.isRestartCheckDelete()).isTrue();
        assertThat(options.getNamespace()).isEqualTo("billing");
        assertThat(options.getPort()).isEqualTo(19011);
        environment.setProperty("easy4j.schedule.port", "65536");
        assertThatThrownBy(() -> config.scheduleOptions(environment))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("easy4j.schedule.port");
    }

    /**
     * 从统一属性绑定并校验并发、退避、连续失败及历史采样边界。
     * 零次重试和关闭连续失败保护均有效，队列或采样步长为零则必须拒绝启动。
     */
    @Test
    void validatesShardBudgetsBeforeStartingTheCenter() {
        var environment = new MockEnvironment()
                .withProperty("easy4j.schedule.shard-max-in-flight", "12")
                .withProperty("easy4j.schedule.shard-retry-limit", "0")
                .withProperty("easy4j.schedule.shard-retry-delay-millis", "250")
                .withProperty("easy4j.schedule.shard-failure-threshold", "0")
                .withProperty("easy4j.schedule.shard-history-sample", "100");
        Config config = new Config();
        var options = config.scheduleOptions(environment);
        assertThat(options.getShardMaxInFlight()).isEqualTo(12);
        assertThat(options.getShardRetryLimit()).isZero();
        assertThat(options.getShardRetryDelayMillis()).isEqualTo(250);
        assertThat(options.getShardFailureThreshold()).isZero();
        assertThat(options.getShardHistorySample()).isEqualTo(100);
        for (String key : java.util.List.of("max-in-flight", "history-sample", "retry-delay-millis")) {
            var invalid = new MockEnvironment().withProperty("easy4j.schedule.shard-" + key, "0");
            assertThatThrownBy(() -> config.scheduleOptions(invalid))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining(key);
        }
    }
}
