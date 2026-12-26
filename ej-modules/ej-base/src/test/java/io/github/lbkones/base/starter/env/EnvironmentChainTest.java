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
package io.github.lbkones.base.starter.env;

import io.github.lbkones.base.properties.EjSysProperties;
import io.github.lbkones.base.properties.NacosPropetiesParse;
import io.github.lbkones.base.properties.SpringVs;
import io.github.lbkones.base.starter.Easy4JStarter;
import io.github.lbkones.base.starter.Easy4JStarterNd;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.admin.SpringApplicationAdminJmxAutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionEvaluationReport;
import org.springframework.boot.bootstrap.DefaultBootstrapContext;
import org.springframework.boot.env.DefaultPropertiesPropertySource;
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisReactiveAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisRepositoriesAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.JndiDataSourceAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.XADataSourceAutoConfiguration;
import org.springframework.boot.logging.DeferredLogs;
import org.springframework.boot.support.EnvironmentPostProcessorsFactory;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;

import javax.sql.DataSource;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/**
 * 验证各启动入口的配置加载顺序、别名回退、自动装配和多上下文隔离。
 * 每个用例使用单独的临时配置目录，启动的应用上下文由用例关闭。
 */
public class EnvironmentChainTest {
    @Rule
    public TemporaryFolder files = new TemporaryFolder();

    /**
     * 验证启动字段遵循 Spring 宽松绑定规则，列表、映射项和驼峰写法不能绕过限制，
     * 近似前缀的业务字段与可动态调整的日志级别仍可刷新。
     */
    @Test
    public void matchesStartupPropertiesByCompleteSegments() {
        for (String key : List.of("easy4j.dataSourceUrl", "easy4j.data_source_url",
                "spring.datasource.hikari.maximumPoolSize", "spring.datasource.druid.max-active",
                "spring.quartz.jdbc.initializeSchema", "druid.log.stmt.executableSql",
                "easy4j.dynamicDataSource.pools[0].url", "spring.cloud.refresh.never-refreshable[0]")) {
            assertTrue(key, EnvironmentRefreshPolicy.isStartupOnly(key));
        }
        for (String key : List.of("spring.datasource-extra.limit", "orders.banner", "logging.level.root",
                "easy4j.schedule.print-log", "easy4j.server-port", "easy4j.server-name", "")) {
            assertFalse(key, EnvironmentRefreshPolicy.isStartupOnly(key));
        }
        assertFalse(EnvironmentRefreshPolicy.isStartupOnly(null));
    }

    /**
     * 模拟两个应用在同一进程内先后启动，只有携带原应用默认属性的副本才受刷新限制。
     * 验证可选的 Druid 日志设置与所属应用隔离，关闭后不再保留上下文引用。
     */
    @Test
    public void isolatesStartupSettingsFromRefreshCopies() {
        var copy = new StandardEnvironment();
        var filters = new MapPropertySource("filters", Map.of(SysConstant.DRUID_FILTER, "stat,log4j3"));
        try (var app = new GenericApplicationContext(); var sibling = new GenericApplicationContext()) {
            var live = app.getEnvironment();
            live.getPropertySources().addFirst(filters);
            app.refresh();
            EnvironmentResource.attach(app);
            sibling.refresh();
            EnvironmentResource.attach(sibling);

            /*
             * 即使已有应用启动，另一个应用仍能使用本身的过滤器设置。
             * 副本不得再次改写 JVM，也不能取到同进程其他应用的启动属性。
             */
            var other = sibling.getEnvironment();
            other.getPropertySources().addFirst(new MapPropertySource("filters",
                    Map.of(SysConstant.DRUID_FILTER, "stat")));
            copy.getPropertySources().addFirst(filters);
            copy.getPropertySources().addLast(live.getPropertySources().get(DefaultPropertiesPropertySource.NAME));
            assertFalse(EnvironmentRefreshPolicy.isRefresh(live));
            assertFalse(EnvironmentRefreshPolicy.isRefresh(other));
            assertTrue(EnvironmentRefreshPolicy.isRefresh(copy));
            assertSame(live, EnvironmentRefreshPolicy.refreshSource(copy).orElseThrow());
            assertEquals("true", EnvironmentRefreshPolicy.druidLogSettings(live).get("druid.log.stmt"));
            assertTrue(EnvironmentRefreshPolicy.druidLogSettings(other).isEmpty());
            assertTrue(EnvironmentRefreshPolicy.druidLogSettings(copy).isEmpty());
        }
        assertTrue(EnvironmentRefreshPolicy.refreshSource(copy).isEmpty());
    }

    /**
     * 使用与父类字段归一化后重名的端口和直接同名的服务名，复现扩展配置的两种遮蔽场景。
     */
    private static final class ExtendedProperties extends EjSysProperties {
        @SpringVs(vs = {"custom.port", "fallback.port"})
        private int serverPORT;

        private String serverName;
    }

    /**
     * 同一配置键在不同类型间保留各自的映射，调用方更改返回数组不能污染共享元数据。
     */
    @Test
    public void isolatesAliasesByConfigurationType() {
        var extension = new ExtendedProperties();
        String key = SysConstant.EASY4J_SERVER_PORT;
        /*
         * 子类端口的短横线键优先于父类，未标注映射的同名服务名则遮蔽父类声明。
         * 之后再查框架基础类型，仍应返回最初的 Spring 配置键。
         */
        String[] aliases = extension.getVs(key);
        assertArrayEquals(new String[]{"custom.port", "fallback.port"}, aliases);
        aliases[0] = "changed";
        assertArrayEquals(new String[]{"custom.port", "fallback.port"}, extension.getVs(key));
        assertNull(extension.getVs(SysConstant.EASY4J_SERVER_NAME));
        assertArrayEquals(new String[]{SysConstant.SPRING_SERVER_NAME},
                EjSysProperties.getStaticVs(SysConstant.EASY4J_SERVER_NAME));
        assertArrayEquals(new String[]{SysConstant.SPRING_SERVER_PORT}, EjSysProperties.getStaticVs(key));
    }

    /**
     * 未知键、空键和未声明映射的字段没有别名，显式注解的默认空字符串仍交给环境读取方处理。
     */
    @Test
    public void distinguishesMissingAndEmptyAliases() {
        assertNull(EjSysProperties.getStaticVs(null));
        assertNull(EjSysProperties.getStaticVs(""));
        assertNull(EjSysProperties.getStaticVs("easy4j.unknown"));
        assertNull(EjSysProperties.getStaticVs("easy4j.boot"));
        assertArrayEquals(new String[]{""}, EjSysProperties.getStaticVs(SysConstant.EASY4J_PRINT_REQUEST_LOG));
    }

    /**
     * 云配置重建环境可能出现值为布尔字符串的空键。未声明别名的端口应沿用框架默认值，
     * 已声明的标准键及 Easy4j 显式覆盖值仍按原顺序生效。
     */
    @Test
    public void ignoresEmptyAliasDuringRefresh() {
        var environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("refresh", Map.of(
                "", "true", "server.port", "8099")));
        String key = SysConstant.EASY4J_SENTINEL_DASHBOARD_RUNTIME_PORT;
        assertEquals(new EjSysProperties().getSentinelRuntimePort(),
                Easy4j.getEnvProperty(key, Integer.class, environment));
        assertEquals(Integer.valueOf(8099), Easy4j.getEnvProperty(
                SysConstant.EASY4J_SERVER_PORT, Integer.class, environment));
        environment.getPropertySources().addFirst(new MapPropertySource("explicit", Map.of(key, "8189")));
        assertEquals(Integer.valueOf(8189), Easy4j.getEnvProperty(key, Integer.class, environment));
    }

    /**
     * 使用 Boot 4 启动时的工厂实例化环境处理器，同时检查新接口的注册键和实现类。
     */
    @Test
    public void registersEnvironmentProcessorsWithBoot4() {
        var processors = EnvironmentPostProcessorsFactory.fromSpringFactories(getClass().getClassLoader())
                .getEnvironmentPostProcessors(new DeferredLogs(), new DefaultBootstrapContext())
                .stream().map(Object::getClass).toList();
        assertTrue(processors.toString(), processors.containsAll(List.of(Easy4jEnvironmentFirst.class,
                Easy4jEnvironmentFirst.ApplyConfigData.class, Easy4jEnvironmentFirst.AfterConfigData.class,
                Easy4jEnvironmentTwo.class, Easy4jEnvironmentDebug.class)));
    }

    /**
     * 普通服务应保留 JDBC，排除 Redis，并在注解默认值之上应用本地配置。
     *
     * @throws Exception 临时配置写入或应用启动失败
     */
    @Test
    public void regularStarterKeepsJdbcAndExcludesRedis() throws Exception {
        File config = files.newFolder();
        Files.writeString(config.toPath().resolve("application.properties"), """
                easy4j.server-port=9101
                spring.datasource.url=jdbc:h2:mem:starter
                """);
        try (var context = startService(RegularService.class, config)) {
            var environment = context.getEnvironment();
            assertEquals("regular-service", environment.getProperty("spring.application.name"));
            assertEquals("9101", environment.getProperty("server.port"));
            assertEquals(9101, context.getBean(EjSysProperties.class).getServerPort());
            assertNotNull(context.getBean(DataSource.class));

            /*
             * 对照当前 Boot 版本的真实类型校验装配报告，避免拼写错误的类名被当作有效排除项。
             */
            var exclusions = ConditionEvaluationReport.get(context.getBeanFactory()).getExclusions();
            assertTrue(exclusions.toString(), exclusions.containsAll(List.of(
                    DataRedisAutoConfiguration.class.getName(),
                    DataRedisReactiveAutoConfiguration.class.getName(),
                    DataRedisRepositoriesAutoConfiguration.class.getName())));
        }
    }

    /**
     * 无数据源服务在类路径存在 JDBC 和 H2 时仍须排除数据源相关自动配置，
     * 并保留业务通过 exclude 追加的 JMX 排除项。
     *
     * @throws Exception 临时目录创建或应用启动失败
     */
    @Test
    public void noDataSourceStarterExcludesJdbcEvenWithEmbeddedDriver() throws Exception {
        try (var context = startService(NoDataSourceService.class, files.newFolder())) {
            var environment = context.getEnvironment();
            assertEquals("no-datasource-service", environment.getProperty("spring.application.name"));
            assertEquals("9102", environment.getProperty("server.port"));
            assertEquals(0, context.getBeanNamesForType(DataSource.class).length);
            var exclusions = ConditionEvaluationReport.get(context.getBeanFactory()).getExclusions();
            assertTrue(exclusions.toString(), exclusions.containsAll(List.of(
                    SpringApplicationAdminJmxAutoConfiguration.class.getName(),
                    DataSourceAutoConfiguration.class.getName(),
                    DataSourceTransactionManagerAutoConfiguration.class.getName(),
                    JndiDataSourceAutoConfiguration.class.getName(),
                    XADataSourceAutoConfiguration.class.getName())));
        }
    }

    /**
     * 本地模板可以只关配置订阅，保留服务发现。没有简写时继续读取原生开关。
     *
     * @throws Exception 临时配置写入或应用启动失败
     */
    @Test
    public void nacosSwitchesAreIndependentAndOptional() throws Exception {
        File config = files.newFolder();
        var file = config.toPath().resolve("application.yaml");
        Files.writeString(file, """
                easy4j:
                  nacos-config-enable: false
                  nacos-discovery-enable: true
                """);
        try (var context = start(config)) {
            var env = context.getEnvironment();
            assertEquals("false", env.getProperty("spring.cloud.nacos.config.enabled"));
            assertEquals("true", env.getProperty("spring.cloud.nacos.discovery.enabled"));
        }
        Files.writeString(file, """
                spring:
                  cloud:
                    nacos:
                      config:
                        enabled: true
                      discovery:
                        enabled: false
                """);
        try (var context = start(config)) {
            var env = context.getEnvironment();
            assertEquals("true", env.getProperty("spring.cloud.nacos.config.enabled"));
            assertEquals("false", env.getProperty("spring.cloud.nacos.discovery.enabled"));
        }
    }

    /**
     * 独立配置中心支持 YAML 清单；带分组的项覆盖专用组。
     * SCA 保持原来的分组规则，避免升级单体客户端改变 SCA 应用读取的文档。
     *
     * @throws Exception 测试配置写入或读取失败
     */
    @Test
    public void standaloneConfigClientUsesItsOwnGroup() throws Exception {
        File config = files.newFolder();
        Files.writeString(config.toPath().resolve("bootstrap.yml"), """
                easy4j:
                  nacos-url: "localhost:8848"
                  nacos-config-group: dedicated
                  nacos-group: common
                  data-ids:
                    - database.yaml
                    - shared.properties?group=shared
                """);
        try (var context = start(config)) {
            var env = context.getEnvironment();
            var entries = NacosPropetiesParse.forConfigClient(env).getDataIds();
            assertEquals(2, entries.size());
            assertEquals("dedicated", entries.get(0).getGroup());
            assertEquals("shared", entries.get(1).getGroup());
        }
        try (var context = start(config, "--easy4j.data-ids=single.yaml")) {
            var entries = NacosPropetiesParse.build(context.getEnvironment(), true).getDataIds();
            assertEquals("common", entries.get(0).getGroup());
        }
    }

    /**
     * 同目录的 application 可以覆盖 bootstrap，显式指定文件名时不额外读取默认文件。
     * 确保启动前的预读与正式环境在开关和简写派生键上遵循相同优先级。
     *
     * @throws Exception 创建隔离配置文件或启动测试应用失败
     */
    @Test
    public void bootstrapDefaultsRespectApplicationAndCustomNames() throws Exception {
        File config = files.newFolder();
        Files.writeString(config.toPath().resolve("bootstrap.yml"), """
                easy4j:
                  server-name: boot-service
                  disabled:
                    db:
                      autoddl: true
                """);
        Files.writeString(config.toPath().resolve("application.properties"),
                "easy4j.disabled.db.autoddl=false");
        Files.writeString(config.toPath().resolve("custom.properties"), "easy4j.server-name=custom");
        try (var context = start(config)) {
            var environment = context.getEnvironment();
            assertFalse(Easy4j.isDbAutoDdlDisabled(environment));
            assertEquals("boot-service", environment.getProperty("spring.application.name"));
        }
        try (var context = start(config, "--spring.config.name=custom")) {
            var environment = context.getEnvironment();
            assertNull(environment.getProperty(SysConstant.DISABLED_DB_AUTO_DDL));
            assertEquals("custom", environment.getProperty("spring.application.name"));
        }
    }

    /**
     * 验证多个原本由模块单独绑定的配置组可从同一应用属性对象读取，
     * 同时保留既有配置键和独立的 RPC 读写设置。
     */
    @Test
    public void bindsFrameworkSettingsThroughCommonProperties() {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("centralized-config", Map.of(
                "easy4j.rpc.server.port", "19092",
                "easy4j.rpc.monitor.storage.url", "jdbc:h2:mem:writer",
                "easy4j.rpc-monitor.query.enabled", "true",
                "easy4j.rpc-monitor.query.datasource.url", "jdbc:h2:mem:reader",
                "easy4j.orm.slow-sql-time", "50",
                "easy4j.mp.multi-tenant-enabled", "true",
                "easy4j.encryption.encryption-type", "rsa-private",
                "easy4j.virtual-threads.enable", "false"
        )));
        var properties = Easy4j.getEjSysPropertiesFromEnv(environment);
        assertEquals(Integer.valueOf(19092), properties.getRpc().getServer().getPort());
        assertEquals("jdbc:h2:mem:writer", properties.getRpc().getMonitor().getStorage().getUrl());
        assertEquals("jdbc:h2:mem:reader", properties.getRpcMonitor().getQuery().getDatasource().getUrl());
        assertEquals(Long.valueOf(50), properties.getOrm().getSlowSqlTime());
        assertTrue(properties.getMp().isMultiTenantEnabled());
        assertEquals("rsa-private", properties.getEncryption().getEncryptionType());
        assertEquals(Boolean.FALSE, properties.getVirtualThreads().getEnable());
    }

    /**
     * 通过实际引导和 Config Data 重算验证连接简写中的占位符、空密码以及 Redis 默认模式。
     *
     * @throws Exception 写入临时配置或启动应用失败
     */
    @Test
    public void expandsConnectionStringsAfterResolvingPlaceholders() throws Exception {
        File config = files.newFolder();
        Files.writeString(config.toPath().resolve("application.yaml"), """
                easy4j:
                  data-source-url: "jdbc:h2:mem:ltl-example;DB_CLOSE_DELAY=-1@sa:"
                  redis-enable: true
                  redis-server-url: "cache:6380@reader:${cache.password}"
                """);
        try (var context = start(config, "--cache.password=a:b@c")) {
            var env = context.getEnvironment();
            assertEquals("jdbc:h2:mem:ltl-example;DB_CLOSE_DELAY=-1", env.getProperty(SysConstant.DB_URL_STR));
            assertEquals("sa", env.getProperty(SysConstant.DB_USER_NAME));
            assertEquals("", env.getProperty(SysConstant.DB_USER_PASSWORD));
            assertEquals("cache", env.getProperty(SysConstant.SPRING_REDIS_HOST));
            assertEquals("reader", env.getProperty(SysConstant.SPRING_REDIS_USERNAME));
            assertEquals("a:b@c", env.getProperty(SysConstant.SPRING_REDIS_PASSWORD));
        }
    }

    /**
     * 验证本地 YAML、多 Profile、配置导入和占位符的结果与 Boot 一致。
     */
    @Test
    public void matchesConfigDataForLocalYamlProfilesImportsAndPlaceholders() throws Exception {
        File config = files.newFolder();
        Files.writeString(config.toPath().resolve("application.yaml"), """
                spring:
                  config:
                    import: imported.properties
                app:
                  port: 18081
                easy4j:
                  server-port: "${app.port}"
                  marker: base
                ---
                spring:
                  config:
                    activate:
                      on-profile: inactive
                easy4j:
                  marker: inactive
                """);
        Files.writeString(config.toPath().resolve("imported.properties"), "app.imported=from-import");
        Files.writeString(config.toPath().resolve("application-west.properties"), "easy4j.marker=west");
        Files.writeString(config.toPath().resolve("application-east.properties"), "easy4j.marker=east");
        try (var context = start(config, "--spring.profiles.active=west,east", "--review.arg=a=b=c")) {
            var env = context.getEnvironment();
            assertEquals("east", env.getProperty("easy4j.marker"));
            assertEquals("18081", env.getProperty("server.port"));
            assertEquals("from-import", env.getProperty("app.imported"));
            assertEquals("a=b=c", env.getProperty("review.arg"));
        }
    }

    /**
     * 验证并存应用的环境查找与失败传播，防止后启动应用污染旧上下文。
     */
    @Test
    public void successfulContextDoesNotHideAnotherStartupsErrors() throws Exception {
        File config = files.newFolder();
        try (var first = start(config, "--review.value=one")) {
            assertEquals("one", Easy4j.getProperty("review.value"));
            var processor = new AbstractEasy4jEnvironment() {
                /**
                 * 为故意失败的测试处理器提供固定名称。
                 *
                 * @return 测试处理器的名称
                 */
                @Override public String getName() { return "easy4j-module-throwing-processor"; }
                /**
                 * 声明测试处理器没有额外注入的属性。
                 *
                 * @return 固定返回 {@code null}
                 */
                @Override public Properties getProperties() { return null; }
                /**
                 * 抛出预定的环境处理异常，验证异常能够传播给调用方。
                 *
                 * @param env 传入的属性环境
                 * @param application 本轮启动的 Spring 应用实例
                 */
                @Override
                public void handlerEnvironMent(ConfigurableEnvironment env, SpringApplication application) {
                    throw new IllegalStateException("incomplete environment");
                }
            };
            assertThrows(IllegalStateException.class,
                    () -> processor.postProcessEnvironment(new StandardEnvironment(), new SpringApplication(App.class)));
            try (var second = start(config, "--review.value=two", "--easy4j.disabled.env.inject=true")) {
                // 两个独立环境都活跃时，未绑定的静态调用必须明确报错。
                assertThrows(IllegalStateException.class, () -> Easy4j.getProperty("review.value"));
                try (var scope = Easy4j.useApplicationContext(second)) {
                    assertEquals("two", Easy4j.getProperty("review.value"));
                }
                try (var scope = Easy4j.useEnvironment(first.getEnvironment())) {
                    assertEquals("one", Easy4j.getProperty("review.value"));
                }
                assertNull(second.getEnvironment().getPropertySources().get(AbstractEasy4jEnvironment.FIRST_ENV_NAME));
            }
            assertEquals("one", Easy4j.getProperty("review.value"));
        }
    }

    /**
     * 验证文件允许在转换不合法的别名前关闭属性注入，启动注解也不能继续贡献默认值。
     *
     * @throws Exception 临时配置写入或应用启动失败
     */
    @Test
    public void fileCanDisableInjectionBeforeInvalidAliasesAreConverted() throws Exception {
        File config = files.newFolder();
        Files.writeString(config.toPath().resolve("application.properties"),
                "easy4j.disabled.env.inject=true\neasy4j.server-port=ignored");
        var app = new SpringApplication(App.class);
        app.setMainApplicationClass(NoDataSourceService.class);
        try (var context = start(app, config)) {
            var environment = context.getEnvironment();
            assertNull(environment.getProperty("server.port"));
            assertNull(environment.getPropertySources().get(Easy4j.EJ_SYS_ANNOTATION_PROPERTIES));
            assertNull(environment.getPropertySources().get(AbstractEasy4jEnvironment.FIRST_ENV_NAME));
        }
    }

    /**
     * 验证虚拟线程文件开关只改变对应 Spring 环境中的配置。
     */
    @Test
    public void fileVirtualThreadFlagDoesNotBecomeAProcessProperty() throws Exception {
        String original = System.getProperty(Easy4jThreads.ENABLE_PROPERTY);
        File enabled = files.newFolder();
        File disabled = files.newFolder();
        Files.writeString(enabled.toPath().resolve("application.properties"), "easy4j.virtual-threads.enable=true");
        Files.writeString(disabled.toPath().resolve("application.properties"), "easy4j.virtual-threads.enable=false");
        try (var first = start(enabled); var second = start(disabled)) {
            assertEquals("true", first.getEnvironment().getProperty("spring.threads.virtual.enabled"));
            assertNull(second.getEnvironment().getProperty("spring.threads.virtual.enabled"));
            assertEquals(original, System.getProperty(Easy4jThreads.ENABLE_PROPERTY));
        }
    }

    /**
     * 验证线程栈中没有 main 入口时仍能启动应用。
     */
    @Test
    public void bootsFromAThreadWithoutAMainStackFrame() throws Exception {
        File config = files.newFolder();
        CompletableFuture<String> result = new CompletableFuture<>();
        Thread thread = Easy4jThreads.newThread(() -> {
            try (var context = start(config, "--review.value=worker")) {
                result.complete(context.getEnvironment().getProperty("review.value"));
            } catch (Throwable failure) {
                result.completeExceptionally(failure);
            }
        }, "e4j-environment-test-", false);
        thread.start();
        assertEquals("worker", result.get(10, TimeUnit.SECONDS));
        thread.join(1000);
    }

    /**
     * 验证调试日志包含属性源名称且不包含敏感值。
     */
    @Test
    public void debugReportsSourceNamesWithoutReadingTheirValues() {
        var environment = new StandardEnvironment();
        environment.getPropertySources().replace(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                new SystemEnvironmentPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                        Map.of("EASY4J_BOOT_DEBUG", "true", "REVIEW_PASSWORD", "example-only")));
        assertEquals("true", environment.getProperty("easy4j.boot.debug"));
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        PrintStream previous = System.out;
        try (PrintStream capture = new PrintStream(output, false, StandardCharsets.UTF_8)) {
            System.setOut(capture);
            new Easy4jEnvironmentDebug().handlerEnvironMent(environment, new SpringApplication(App.class));
        } finally {
            System.setOut(previous);
        }
        String log = output.toString(StandardCharsets.UTF_8);
        assertTrue(log.contains(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME));
        assertFalse(log.contains("example-only"));
    }

    @Test
    public void moduleConfigLoadsOnlyTheNamedFile() throws Exception {
        var directory = files.newFolder().toPath();
        String name = "easy4j-module-test.properties";
        String legacyName = "test.properties";
        var processor = new AbstractEasy4jEnvironment() {
            @Override public String getName() { return name; }
            @Override public Properties getProperties() { return null; }
            @Override public void handlerEnvironMent(ConfigurableEnvironment env, SpringApplication app) {}

            @Override
            public Resource getResourceFromName(String filename) {
                var file = directory.resolve(filename);
                if (Files.isRegularFile(file)) {
                    return new FileSystemResource(file);
                }
                return name.equals(filename)
                        ? new ByteArrayResource("review.module=bundled".getBytes(StandardCharsets.UTF_8)) : null;
            }
        };
        var app = new SpringApplication(App.class);
        var bundled = new StandardEnvironment();
        processor.postProcessEnvironment(bundled, app);
        assertEquals("bundled", bundled.getProperty("review.module"));

        Files.writeString(directory.resolve(legacyName), "review.module=legacy");
        var legacy = new StandardEnvironment();
        processor.postProcessEnvironment(legacy, app);
        assertEquals("bundled", legacy.getProperty("review.module"));
        assertNull(legacy.getPropertySources().get(legacyName));

        Files.writeString(directory.resolve(name), "review.module=custom");
        var custom = new StandardEnvironment();
        processor.postProcessEnvironment(custom, app);
        assertEquals("custom", custom.getProperty("review.module"));
    }

    @Test
    public void bindsSystemPropertiesUsingTheirRuntimeKeys() {
        var environment = new StandardEnvironment();
        var defaults = Easy4j.getEjSysPropertiesFromEnv(environment);
        assertFalse(defaults.getBoot().isDebug());
        assertTrue(defaults.getFlyway().getChecksum().isDisabled());

        environment.getPropertySources().addFirst(new MapPropertySource("system-property-test", Map.of(
                SysConstant.EASY4J_ENV_DEBUG, true,
                SysConstant.DISABLED_DB_AUTO_DDL, true,
                SysConstant.DISABLED_ENV_INJECT, true,
                SysConstant.EASY4J_SECURITY_OLD_SCHOOL, true,
                SysConstant.EASY4J_FLYWAY_CHECKSUM_DISABLED, false,
                SysConstant.EASY4J_NACOS_NAMESPACE, "test-namespace")));

        var properties = Easy4j.getEjSysPropertiesFromEnv(environment);
        assertTrue(properties.getBoot().isDebug());
        assertTrue(properties.getDisabled().getDb().isAutoddl());
        assertTrue(properties.getDisabled().getEnv().isInject());
        assertTrue(properties.isSecurityOldSchoolEnable());
        assertFalse(properties.getFlyway().getChecksum().isDisabled());
        assertEquals("test-namespace", properties.getNacosNamespace());
        assertEquals("test-namespace", properties.getNacosNameSpace());
    }

    @Test
    public void debugPrintsTheFirstLocalConfigFileOnceWithOnlyLocalPlaceholdersResolved() throws Exception {
        File config = files.newFolder();
        String remoteLocation = "https://remote.example.invalid/application.properties";
        byte[] remote = "review.imported=remote-override\nreview.remote=remote-value".getBytes(StandardCharsets.UTF_8);
        var resources = new DefaultResourceLoader();
        resources.addProtocolResolver((location, loader) -> remoteLocation.equals(location)
                ? new ByteArrayResource(remote, remoteLocation) : null);
        var app = new SpringApplication(resources, App.class);
        String original = """
                # 本地引导配置
                spring:
                  config:
                    import:
                      - imported.properties
                      - %s
                easy4j:
                  boot:
                    debug: true
                review:
                  message: "${review.imported}"
                  remote-message: "${review.remote}"
                  fallback-message: "${review.remote:local-default}"
                """.formatted(remoteLocation).replace("\n", "\r\n");
        String expected = original.replace("${review.imported}", "imported-value")
                .replace("${review.remote:local-default}", "local-default");
        Files.writeString(config.toPath().resolve("application.yaml"), original);
        Files.writeString(config.toPath().resolve("imported.properties"), "review.imported=imported-value");

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        PrintStream previous = System.out;
        try (PrintStream capture = new PrintStream(output, false, StandardCharsets.UTF_8)) {
            System.setOut(capture);
            try (var context = start(app, config)) {
                assertEquals("remote-override", context.getEnvironment().getProperty("review.message"));
                assertEquals("remote-value", context.getEnvironment().getProperty("review.remote-message"));
            }
            String log = output.toString(StandardCharsets.UTF_8);
            assertTrue(log.contains("initial config file -> "));
            assertTrue(log.contains(expected));
            assertEquals(log.indexOf(expected), log.lastIndexOf(expected));
            assertFalse(log.contains("review.imported=imported-value"));
            assertFalse(log.contains("remote-value"));

            output.reset();
            try (var context = start(app, config, "--easy4j.boot.debug=false")) {
                assertEquals("false", context.getEnvironment().getProperty("easy4j.boot.debug"));
            }
            assertFalse(output.toString(StandardCharsets.UTF_8).contains("initial config file -> "));
        } finally {
            System.setOut(previous);
        }
    }

    /**
     * 使用真实启动注解加载应用，关闭外部服务发现、配置订阅和脚本初始化。
     *
     * @param source 使用启动注解的业务入口
     * @param config 当前用例的配置目录
     * @return 已启动的应用上下文，由调用方关闭
     */
    private ConfigurableApplicationContext startService(Class<?> source, File config) {
        var app = new SpringApplication(source);
        app.setMainApplicationClass(source);
        /*
         * 启动回调会包装标准输出，避免影响同一 JVM 后续用例的日志捕获。
         */
        PrintStream previous = System.out;
        try {
            return start(app, config, "--spring.cloud.nacos.discovery.enabled=false",
                    "--spring.cloud.nacos.config.enabled=false", "--spring.sql.init.mode=never");
        } finally {
            System.setOut(previous);
        }
    }

    /**
     * 创建使用指定配置目录的非 Web 测试应用。
     *
     * @param config 测试应用使用的配置目录
     * @param args 启动时传入的命令行参数
     * @return 启动完成的测试应用上下文
     */
    private ConfigurableApplicationContext start(File config, String... args) {
        return start(new SpringApplication(App.class), config, args);
    }

    private ConfigurableApplicationContext start(SpringApplication app, File config, String... args) {
        app.setWebApplicationType(WebApplicationType.NONE);
        app.setDefaultProperties(Map.of("spring.config.location", config.toURI().toString(),
                "spring.main.banner-mode", "off"));
        app.setLogStartupInfo(false);
        return app.run(args);
    }

    @Configuration(proxyBeanMethods = false)
    static class App {
    }

    /**
     * 普通服务入口，限定扫描范围以隔离其他测试配置。
     */
    @Easy4JStarter(scanBasePackages = "example.regular", serverName = "regular-service", serverPort = 9100)
    static class RegularService {
    }

    /**
     * 无数据源服务入口，模拟业务额外排除 JMX 管理功能。
     */
    @Easy4JStarterNd(scanBasePackages = "example.nodatasource",
            serverName = "no-datasource-service", serverPort = 9102,
            exclude = SpringApplicationAdminJmxAutoConfiguration.class)
    static class NoDataSourceService {
    }
}
