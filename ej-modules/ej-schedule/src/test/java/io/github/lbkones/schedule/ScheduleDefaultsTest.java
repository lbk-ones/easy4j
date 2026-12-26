package io.github.lbkones.schedule;

import io.github.lbkones.base.properties.ScheduleProperties;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.base.starter.env.EnvironmentResource;
import io.github.lbkones.dbaccess.OrmInternal;
import io.github.lbkones.schedule.dispatchfixture.DispatchFixtures;
import org.junit.jupiter.api.Test;
import org.quartz.Scheduler;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.env.DefaultPropertiesPropertySource;
import org.springframework.boot.quartz.autoconfigure.QuartzAutoConfiguration;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.PropertiesPropertySource;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mockStatic;

/**
 * 从环境处理器到容器刷新验证调度缺省配置，防止改名造成扫描与装配角色不一致。
 */
class ScheduleDefaultsTest {

    /**
     * 启动时用空的 H2 库完成建表探测，刷新时移除显式覆盖并更换表前缀。
     * 验证模块默认值仍可回退，新的配置能生效，整个刷新过程不再请求临时数据源。
     */
    @Test
    void reusesOnlyTheStartupSchemaDecisionOnRefresh() {
        String schema = "spring.quartz.jdbc.initialize-schema";
        String prefix = "spring.quartz.properties.org.quartz.jobStore.tablePrefix";
        String url = "jdbc:h2:mem:schedule_" + UUID.randomUUID();
        var app = new SpringApplication(ScheduleDefaultsTest.class);
        var live = new MockEnvironment().withProperty("spring.datasource.url", url)
                .withProperty(schema, "never");
        try (var context = new AnnotationConfigApplicationContext()) {
            context.setEnvironment(live);
            var processor = new Environment();
            processor.postProcessEnvironment(live, app);
            context.refresh();
            EnvironmentResource.attach(context);
            assertThat(live.getProperty(schema)).isEqualTo("never");
            assertThat(live.getPropertySources().get(processor.getName()).getProperty(schema)).isEqualTo("always");

            /*
             * Spring Cloud 只从原环境保留默认属性等引导源，模块源在刷新副本中重新生成。
             */
            var copy = new MockEnvironment().withProperty("spring.datasource.url", url)
                    .withProperty(prefix, "NEW_");
            copy.getPropertySources().addLast(live.getPropertySources().get(DefaultPropertiesPropertySource.NAME));
            try (var orm = mockStatic(OrmInternal.class)) {
                new Environment().postProcessEnvironment(copy, app);
                orm.verifyNoInteractions();
            }
            assertThat(copy.getProperty(schema)).isEqualTo("always");
            assertThat(copy.getPropertySources().get(processor.getName()).getProperty(prefix)).isEqualTo("NEW_");
        }
    }

    /**
     * 未安装调度默认属性源的运行环境在刷新时保守地跳过建表。
     * 同一进程随后独立启动应用，仍要探测数据库并向调用方报告连接失败。
     */
    @Test
    void skipsMissingSchemaDefaultsOnlyForRefreshCopies() {
        var app = new SpringApplication(ScheduleDefaultsTest.class);
        String key = "spring.datasource.url";
        String url = "jdbc:h2:mem:schedule_missing";
        try (var context = new AnnotationConfigApplicationContext(); var orm = mockStatic(OrmInternal.class)) {
            context.refresh();
            EnvironmentResource.attach(context);
            var copy = new MockEnvironment().withProperty(key, url);
            copy.getPropertySources().addLast(
                    context.getEnvironment().getPropertySources().get(DefaultPropertiesPropertySource.NAME));
            new Environment().postProcessEnvironment(copy, app);
            assertThat(copy.getProperty("spring.quartz.jdbc.initialize-schema")).isEqualTo("never");
            orm.verifyNoInteractions();

            /*
             * 只有携带原应用默认属性源的副本才属于刷新，独立环境必须继续执行启动检查。
             */
            var failure = new IllegalStateException("无法连接调度库");
            orm.when(OrmInternal::getTempDataSource).thenThrow(failure);
            var startup = new MockEnvironment().withProperty(key, url);
            assertThatThrownBy(() -> new Environment().postProcessEnvironment(startup, app)).isSameAs(failure);
        }
    }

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
