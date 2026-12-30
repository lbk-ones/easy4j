package io.github.lbkones.datasource;

import com.alibaba.druid.filter.Filter;
import com.alibaba.druid.pool.DruidDataSource;
import com.alibaba.druid.spring.boot4.autoconfigure.DruidDataSourceAutoConfigure;
import com.alibaba.druid.spring.boot4.autoconfigure.stat.DruidSpringAopConfiguration;
import com.alibaba.druid.wall.WallFilter;
import com.zaxxer.hikari.HikariDataSource;
import io.github.lbkones.base.diagnostics.Easy4jFailureAnalyzer;
import io.github.lbkones.base.properties.EjSysProperties;
import io.github.lbkones.base.starter.env.EnvironmentResource;
import io.github.lbkones.context.DataSourceContextHolder;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.datasource.dynamic.DsExecutor;
import io.github.lbkones.datasource.dynamic.DynamicDataSource;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.system.SysConstant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.env.DefaultPropertiesPropertySource;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 通过 Spring Boot 的环境处理和自动装配验证连接池开关与主库启动诊断。
 * 诊断场景不连接外部数据库，路由场景使用独立的 H2 内存库，结束时关闭应用并检查连接池释放情况。
 */
class DataSourceSwitchTest {

    private static final String STANDARD_PAGE = """
            select DATABASE() as DB_NAME, X as SHARD_INDEX from SYSTEM_RANGE(0, 4)
            where X > ? order by X desc offset 2 rows fetch next 2 rows only
            """;

    /**
     * 执行 H2 支持但 Druid 1.2.27 防火墙无法解析的标准分页语法。
     * 同时核对库名和第二页数据，避免只检查连接池类型而漏掉实际查询路由。
     *
     * @param database 当前容器自动装配的 ORM
     * @param expectedName 应当命中的 H2 内存库名称
     */
    private static void assertStandardPage(IDBAccess database, String expectedName) {
        assertThat(database.queryMapListBySql(STANDARD_PAGE, false, 0)).isEqualTo(List.of(
                Map.of("DB_NAME", expectedName, "SHARD_INDEX", 2L),
                Map.of("DB_NAME", expectedName, "SHARD_INDEX", 1L)));
    }

    /**
     * 启动精简的非 Web 应用，保留组件自身的自动装配顺序和事务代理。
     */
    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @Import(RouteProbe.class)
    static class TestApplication {
    }

    /**
     * 模拟业务层在切换数据源后开启事务，读取事务绑定连接的实际数据库地址。
     */
    static class RouteProbe {

        /**
         * 使用真实事务和路由注解，在报表库中执行与单库相同的分页查询。
         *
         * @param database 应用自动装配的 ORM，使用首选路由数据源
         */
        @io.github.lbkones.datasource.dynamic.DataSource("report")
        @Transactional
        public void checkReportPage(IDBAccess database) {
            assertStandardPage(database, "REPORT");
        }

        /**
         * 通过事务管理器绑定的连接检查切面顺序，并按 Spring 的规则归还连接。
         *
         * @param dataSource 应用首选的路由数据源
         * @return 报表库连接的 JDBC 地址
         * @throws SQLException 无法读取连接元数据
         */
        @io.github.lbkones.datasource.dynamic.DataSource("report")
        @Transactional
        public String reportUrl(DataSource dataSource) throws SQLException {
            Connection connection = DataSourceUtils.getConnection(dataSource);
            try {
                assertThat(DataSourceUtils.isConnectionTransactional(connection, dataSource)).isTrue();
                return connection.getMetaData().getURL();
            } finally {
                DataSourceUtils.releaseConnection(connection, dataSource);
            }
        }
    }

    /**
     * 启动带真实环境后处理器的测试应用，避免手工注册主库掩盖连接池装配顺序问题。
     *
     * @param args 当前场景使用的命令行配置
     * @return 由调用方在测试完成后关闭的上下文
     */
    private ConfigurableApplicationContext start(String... args) {
        SpringApplication app = new SpringApplication(TestApplication.class);
        app.setWebApplicationType(WebApplicationType.NONE);
        app.setBannerMode(Banner.Mode.OFF);
        app.setLogStartupInfo(false);
        app.setRegisterShutdownHook(false);
        return app.run(args);
    }

    /**
     * 未配置开关时主库和动态库仍使用 Druid，保留过滤器和分库容量设置。
     *
     * @throws SQLException 无法建立报表库连接或读取元数据
     */
    @Test
    void defaultsToDruidForBothPools() throws SQLException {
        DruidDataSource report;
        try (var context = start(
                "--easy4j.data-source-url=jdbc:h2:mem:defaultMain@sa:",
                "--spring.datasource.druid.min-idle=1",
                "--spring.datasource.druid.max-active=4",
                "--easy4j.dynamic-data-source.enabled=true",
                "--easy4j.dynamic-data-source.datasource.report.url=jdbc:h2:mem:defaultReport@sa:",
                "--easy4j.dynamic-data-source.datasource.report.max-active=2")) {
            assertThat(context.getBean(EjSysProperties.class).isDruidEnable()).isTrue();
            assertThat(context.getBean(WallFilter.class).checkValid(STANDARD_PAGE)).isFalse();
            DynamicDataSource routing = (DynamicDataSource) context.getBean(DataSource.class);
            assertThat(routing.getResolvedDefaultDataSource()).isInstanceOf(DruidDataSource.class);
            report = (DruidDataSource) routing.getResolvedDataSources().get("report");
            assertThat(report.getMaxActive()).isEqualTo(2);
            assertThat(report.getMinIdle()).isEqualTo(1);
            assertThat(context.getBean(RouteProbe.class).reportUrl(routing)).isEqualTo("jdbc:h2:mem:defaultReport");
        }
        assertThat(report.isClosed()).isTrue();
    }

    /**
     * 单库使用简写和空密码时，关闭 Druid 应跳过过滤器及其 JVM 设置。
     * 未配置动态路由开关时，保留报表库注解的方法也应正常访问主库。
     *
     * @throws SQLException 无法取得主库连接或读取元数据
     */
    @Test
    void disablesDruidEvenWithLegacySettings() throws SQLException {
        String logSetting = System.getProperty("druid.log.stmt.executableSql");
        HikariDataSource main;
        List<String> switches = List.of(
                "filter.wall.enabled", "filter.stat.enabled", "filter.stat.log-slow-sql",
                "filter.stat.merge-sql", "filter.config.enabled", "filter.encoding.enabled",
                "filter.slf4j.enabled", "filter.log4j.enabled", "filter.log4j2.enabled",
                "filter.log4j3.enabled", "filter.commons-log.enabled",
                "web-stat-filter.enabled", "stat-view-servlet.enabled");
        String prefix = "spring.datasource.druid.";
        List<String> args = ListTs.newArrayList(
                "--easy4j.druid-enable=false",
                "--easy4j.data-source-url=jdbc:h2:mem:single@sa:",
                "--spring.datasource.type=com.alibaba.druid.pool.DruidDataSource",
                "--spring.datasource.druid.filters=stat,wall,log4j3",
                "--spring.datasource.druid.connectionProperties=druid.stat.mergeSql=true",
                "--spring.datasource.druid.connection-properties=druid.stat.mergeSql=true",
                "--spring.datasource.druid.aop-patterns=example.dao.*",
                "--spring.datasource.hikari.maximum-pool-size=3");
        switches.forEach(key -> args.add("--" + prefix + key + "=true"));
        try (var context = start(args.toArray(String[]::new))) {
            assertThat(context.getBean(EjSysProperties.class).isDruidEnable()).isFalse();
            assertThat(context.getBeansOfType(DataSource.class)).containsOnlyKeys("dataSource");
            assertThat(context.getBeansOfType(DruidDataSourceAutoConfigure.class)).isEmpty();
            assertThat(context.getBeansOfType(DruidSpringAopConfiguration.class)).isEmpty();
            assertThat(context.getBeansOfType(Filter.class)).isEmpty();
            assertThat(context.getBeansOfType(DsExecutor.class)).hasSize(1);
            var environment = context.getEnvironment();
            for (String key : switches) {
                assertThat(environment.getProperty(prefix + key, Boolean.class)).as(key).isFalse();
            }
            assertThat(environment.getProperty(SysConstant.DRUID_FILTER)).isEmpty();
            assertThat(environment.getProperty(prefix + "aop-patterns")).isEmpty();
            assertThat(environment.getProperty(prefix + "connectionProperties")).isEmpty();
            assertThat(environment.getProperty(prefix + "connection-properties")).isEmpty();
            assertThat(System.getProperty("druid.log.stmt.executableSql")).isEqualTo(logSetting);
            main = context.getBean(HikariDataSource.class);
            assertThat(main.getMaximumPoolSize()).isEqualTo(3);
            assertThat(main.getThreadFactory()).isNotNull();
            assertThat(main.getUsername()).isEqualTo("sa");
            assertThat(main.getPassword()).isEmpty();
            /*
             * 单库部署无需注册报表库，带切库注解的方法仍通过主库连接执行。
             */
            assertThat(context.getBean(RouteProbe.class).reportUrl(main)).isEqualTo("jdbc:h2:mem:single");
            assertStandardPage(context.getBean(IDBAccess.class), "SINGLE");
            try (Connection connection = main.getConnection()) {
                assertThat(connection.getMetaData().getURL()).isEqualTo("jdbc:h2:mem:single");
            }
        }
        assertThat(main.isClosed()).isTrue();
    }

    /**
     * 在 Servlet 环境下显式开启两项监控，验证关闭 Druid 后两个注册 Bean 都消失。
     * 启用场景作为对照，确保断言覆盖实际的监控页面和 Web 统计过滤器。
     *
     * @param enabled 当前应用是否启用 Druid
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void registersWebMonitoringOnlyForDruid(boolean enabled) {
        new WebApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(DruidDataSourceAutoConfigure.class,
                        DataSourceAutoConfiguration.class, Config.class))
                .withPropertyValues(
                        "easy4j.druid-enable=" + enabled,
                        "easy4j.data-source-url=jdbc:h2:mem:monitor@sa:",
                        "spring.datasource.druid.min-idle=1",
                        "spring.datasource.druid.web-stat-filter.enabled=true",
                        "spring.datasource.druid.stat-view-servlet.enabled=true")
                .withInitializer(context -> new DataSourceEnvironment().postProcessEnvironment(
                        context.getEnvironment(), new SpringApplication(TestApplication.class)))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.containsBean("statViewServletRegistrationBean")).isEqualTo(enabled);
                    assertThat(context.containsBean("webStatFilterRegistrationBean")).isEqualTo(enabled);
                });
    }

    /**
     * 使用原生 Spring 主库配置和多个动态库，核对参数继承、独立凭据和严格路由。
     * 缺少密码的动态库沿用跳过规则，容器关闭时同时释放已启动和未借用过连接的池。
     *
     * @throws SQLException 无法取得连接或读取元数据
     */
    @Test
    void routesTransactionsThroughHikariAndClosesPools() throws SQLException {
        HikariDataSource main;
        HikariDataSource report;
        HikariDataSource archive;
        try (var context = start(
                "--easy4j.druid-enable=false",
                "--spring.datasource.url=jdbc:h2:mem:main",
                "--spring.datasource.username=sa",
                "--spring.datasource.password=main",
                "--spring.datasource.hikari.maximum-pool-size=5",
                "--spring.datasource.hikari.minimum-idle=1",
                "--spring.datasource.hikari.connection-timeout=5000",
                "--easy4j.dynamic-data-source.enabled=true",
                "--easy4j.dynamic-data-source.datasource.report.url=jdbc:h2:mem:report@reader:old",
                "--easy4j.dynamic-data-source.datasource.report.username=reporter",
                "--easy4j.dynamic-data-source.datasource.report.password=override",
                "--easy4j.dynamic-data-source.datasource.report.max-active=2",
                "--easy4j.dynamic-data-source.datasource.report.min-idle=0",
                "--easy4j.dynamic-data-source.datasource.report.max-wait=1500",
                "--easy4j.dynamic-data-source.datasource.archive.url=jdbc:h2:mem:archive@sa:",
                "--easy4j.dynamic-data-source.datasource.invalid.url=jdbc:h2:mem:invalid",
                "--easy4j.dynamic-data-source.datasource.invalid.username=sa")) {
            DynamicDataSource routing = (DynamicDataSource) context.getBean(DataSource.class);
            assertThat(context.getBean(DataSourceTransactionManager.class).getDataSource()).isSameAs(routing);
            main = context.getBean("dataSource", HikariDataSource.class);
            assertThat(routing.getResolvedDefaultDataSource()).isSameAs(main);
            assertThat(routing.getResolvedDataSources()).containsOnlyKeys("report", "archive");
            report = (HikariDataSource) routing.getResolvedDataSources().get("report");
            archive = (HikariDataSource) routing.getResolvedDataSources().get("archive");
            assertThat(report.getUsername()).isEqualTo("reporter");
            assertThat(report.getPassword()).isEqualTo("override");
            assertThat(report.getMaximumPoolSize()).isEqualTo(2);
            assertThat(report.getMinimumIdle()).isZero();
            assertThat(report.getConnectionTimeout()).isEqualTo(1500);
            assertThat(report.getThreadFactory()).isNotNull();
            assertThat(archive.getJdbcUrl()).isEqualTo("jdbc:h2:mem:archive");
            assertThat(archive.getPassword()).isEmpty();
            assertThat(archive.getMaximumPoolSize()).isEqualTo(5);
            assertThat(archive.getMinimumIdle()).isEqualTo(1);
            assertThat(archive.getConnectionTimeout()).isEqualTo(5000);

            assertThat(context.getBean(RouteProbe.class).reportUrl(routing)).isEqualTo("jdbc:h2:mem:report");
            context.getBean(RouteProbe.class).checkReportPage(context.getBean(IDBAccess.class));
            assertThat(DataSourceContextHolder.getDataSourceKey()).isEqualTo(DataSourceContextHolder.DEFAULT_KEY);
            /*
             * 手工指定的未知标识和因配置不完整而跳过的库都不能回退到主库。
             * 清除标识后，默认连接仍由原主库提供。
             */
            for (String key : List.of("unknown", "invalid", "report ")) {
                DataSourceContextHolder.setDataSourceKey(key);
                try {
                    assertThatThrownBy(() -> {
                        try (Connection unexpected = routing.getConnection()) {
                            throw new AssertionError(unexpected.getMetaData().getURL());
                        }
                    }).isInstanceOf(IllegalStateException.class).hasMessageContaining(key);
                } finally {
                    DataSourceContextHolder.clearDataSourceKey();
                }
            }
            try (Connection connection = routing.getConnection()) {
                assertThat(connection.getMetaData().getURL()).isEqualTo("jdbc:h2:mem:main");
            }
        }
        assertThat(main.isClosed()).isTrue();
        assertThat(report.isClosed()).isTrue();
        assertThat(archive.isClosed()).isTrue();
    }

    /**
     * 通过实际环境处理入口验证 log4j3 在启动时写入系统属性，刷新时仅重新推导连接信息。
     * 所有涉及的 JVM 属性由测试夹具在退出时恢复，避免影响后续应用。
     */
    @Test
    @ResourceLock(Resources.SYSTEM_PROPERTIES)
    void keepsProcessLoggingSettingsDuringRefresh() {
        TestPropertyValues.of("druid.log.conn=", "druid.log.stmt=false", "druid.log.stmt.executableSql=",
                "druid.log.rs=", "druid.log.conn.logError=", "druid.log.stmt.logError=").applyToSystemProperties(() -> {
            var app = new SpringApplication(TestApplication.class);
            var live = new MockEnvironment().withProperty(SysConstant.DB_URL_STR, "jdbc:h2:mem:logs")
                    .withProperty(SysConstant.DRUID_FILTER, "stat,log4j3");
            try (var context = new AnnotationConfigApplicationContext()) {
                context.setEnvironment(live);
                new DataSourceEnvironment().postProcessEnvironment(live, app);
                context.refresh();
                EnvironmentResource.attach(context);
                assertThat(System.getProperty("druid.log.stmt")).isEqualTo("true");

                /*
                 * 模拟应用启动后调整日志开关，刷新副本保留 Spring Cloud 传递的默认属性源。
                 */
                System.setProperty("druid.log.stmt", "false");
                var copy = new MockEnvironment().withProperty(SysConstant.DB_URL_STR_NEW, "jdbc:h2:mem:updated@sa:")
                        .withProperty(SysConstant.DRUID_FILTER, "stat,log4j3");
                copy.getPropertySources().addLast(live.getPropertySources().get(DefaultPropertiesPropertySource.NAME));
                new DataSourceEnvironment().postProcessEnvironment(copy, app);
                assertThat(copy.getProperty(SysConstant.DB_URL_STR)).isEqualTo("jdbc:h2:mem:updated");
                assertThat(System.getProperty("druid.log.stmt")).isEqualTo("false");
            }
        });
    }

    /**
     * Druid 使用自己的过滤器方言名，驱动和校验语句仍然来自原始协议。
     * 只处理启动环境，不要求安装 openGauss 驱动，也不连接外部服务。
     */
    @Test
    void separatesDruidDialectFromJdbcDriver() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(SysConstant.DB_URL_STR, "jdbc:opengauss://db:5432/mysql");
        new DataSourceEnvironment().postProcessEnvironment(environment, new SpringApplication(TestApplication.class));
        assertThat(environment.getProperty(SysConstant.DB_URL_DRIVER_CLASS_NAME)).isEqualTo("org.opengauss.Driver");
        assertThat(environment.getProperty("spring.datasource.druid.driver-class-name")).isEqualTo("org.opengauss.Driver");
        assertThat(environment.getProperty("spring.datasource.druid.filter.wall.db-type")).isEqualTo("gaussdb");
        assertThat(environment.getProperty("spring.datasource.druid.validationQuery")).isEqualTo("select 1");
    }

    /**
     * 对同一个产品，HikariCP 应保留协议专用驱动，Druid 的独立配置应服从主库显式驱动。
     * 两者都不能把地址中出现的其他产品名当成当前数据库。
     */
    @Test
    void respectsProtocolSpecificAndExplicitDrivers() {
        SpringApplication application = new SpringApplication(TestApplication.class);
        MockEnvironment hikari = new MockEnvironment()
                .withProperty("easy4j.druid-enable", "false")
                .withProperty(SysConstant.DB_URL_STR_NEW, "jdbc:as400://mysql@reader:password");
        new DataSourceEnvironment().postProcessEnvironment(hikari, application);
        assertThat(hikari.getProperty(SysConstant.DB_URL_DRIVER_CLASS_NAME))
                .isEqualTo("com.ibm.as400.access.AS400JDBCDriver");

        MockEnvironment druid = new MockEnvironment()
                .withProperty(SysConstant.DB_URL_STR, "jdbc:h2:mem:mysql")
                .withProperty(SysConstant.DB_URL_DRIVER_CLASS_NAME, "example.CustomDriver");
        new DataSourceEnvironment().postProcessEnvironment(druid, application);
        assertThat(druid.getProperty("spring.datasource.druid.driver-class-name")).isEqualTo("example.CustomDriver");
    }

    /**
     * 关闭 Druid 后，缺少地址时仍应提示两种主库地址配置方式，避免意外回退到内嵌数据库。
     * 补齐地址后允许使用自定义协议，并保留应用显式指定的驱动。
     */
    @Test
    void acceptsCustomDriverWithoutDruidDialectButRequiresUrl() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("easy4j.druid-enable", "false")
                .withProperty(SysConstant.DB_URL_DRIVER_CLASS_NAME, "example.CustomDriver");
        SpringApplication application = new SpringApplication(TestApplication.class);
        DataSourceEnvironment processor = new DataSourceEnvironment();
        var failure = assertThrows(IllegalArgumentException.class,
                () -> processor.postProcessEnvironment(environment, application));
        assertThat(failure).hasMessageContaining(SysConstant.DB_URL_STR_NEW);
        var analysis = new Easy4jFailureAnalyzer().analyze(failure);
        assertThat(analysis).isNotNull();
        assertThat(analysis.getDescription()).contains("未配置数据源", "主库地址");
        assertThat(analysis.getAction()).contains(
                SysConstant.DB_URL_STR_NEW, SysConstant.DB_URL_STR, SysConstant.H2_ENABLE);

        environment.setProperty(SysConstant.DB_URL_STR_NEW, "jdbc:custom:database@user:");
        processor.postProcessEnvironment(environment, application);
        assertThat(environment.getProperty(SysConstant.DB_DATASOURCE_TYPE)).isEqualTo(HikariDataSource.class.getName());
        assertThat(environment.getProperty(SysConstant.DB_URL_DRIVER_CLASS_NAME)).isEqualTo("example.CustomDriver");
        assertThat(environment.getProperty(SysConstant.DB_URL_STR)).isEqualTo("jdbc:custom:database");
        assertThat(environment.getProperty(SysConstant.DRUID_FILTER)).isEmpty();
    }

    /**
     * 通过连接简写触发真实的协议和方言识别流程，验证两类错误的修复建议及凭据保护。
     *
     * @param protocol 主库 JDBC 协议，覆盖未知协议和仅 Easy4j 可识别的协议
     * @param expectedDescription 对应失败阶段的诊断描述片段
     * @param expectedAction 该阶段特有的驱动或方言修复提示
     */
    @ParameterizedTest
    @CsvSource({
            "custom,无法识别数据库类型," + SysConstant.DB_URL_DRIVER_CLASS_NAME,
            "mysql+srv,Druid 无法识别数据库方言,Druid 支持的 JDBC 协议"
    })
    void diagnosesDruidFailuresWithoutConnectionDetails(String protocol, String expectedDescription,
            String expectedAction) {
        /*
         * 当前 SqlType 能从 mysql+srv 推断 MySQL，但 Druid 的过滤器无法由该协议推断方言。
         * 两条路径都保留显式驱动，确保诊断不泄露连接简写或应用提供的驱动类名。
         */
        var environment = new MockEnvironment()
                .withProperty(SysConstant.DB_URL_STR_NEW,
                        "jdbc:" + protocol + "://private-host/orders@db-user:db-secret")
                .withProperty(SysConstant.DB_URL_DRIVER_CLASS_NAME, "example.PrivateDriver");
        var application = new SpringApplication(TestApplication.class);
        var failure = assertThrows(IllegalArgumentException.class,
                () -> new DataSourceEnvironment().postProcessEnvironment(environment, application));
        var analysis = new Easy4jFailureAnalyzer().analyze(failure);
        assertThat(analysis).isNotNull();
        assertThat(analysis.getDescription()).contains(expectedDescription);
        assertThat(analysis.getAction()).contains(expectedAction, SysConstant.DB_URL_STR_NEW, SysConstant.DB_URL_STR,
                "easy4j.druid-enable", "HikariCP", "重启");
        assertThat(analysis.getDescription() + analysis.getAction() + failure.getMessage())
                .doesNotContain("jdbc:", "private-host", "orders", "db-user", "db-secret", "example.PrivateDriver");
    }
}
