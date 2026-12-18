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
package io.github.lbkones.rpcmonitor.query;

import io.github.lbkones.base.properties.RpcMonitorQueryProperties;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.rpc.monitor.JdbcRpcMetricStore;
import io.github.lbkones.rpc.monitor.RpcMetricBatch;
import io.github.lbkones.rpc.monitor.RpcMonitorCollectionAutoConfiguration;
import io.github.lbkones.rpc.monitor.RpcMonitorProperties;
import io.github.lbkones.rpc.monitor.RpcObserver;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.jdbc.datasource.DelegatingDataSource;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Types;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证独立监控后台使用配置的数据源和只读凭证访问 RPC 应用写入的监控库。
 */
class RpcMonitorQueryTest {
    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(RpcMonitorQueryAutoConfiguration.class));

    /**
     * 验证未提供主数据源时，读写端均可从带特殊字符的简写连接同一个 H2 监控库。
     * 读取采集端创建的表可同时验证 URL 与凭据没有被截断。
     */
    @Test
    void connectsBothMonitorEndpointsWithShorthand() {
        String connection = "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1@writer:p@ss:word";
        contextRunner.withConfiguration(AutoConfigurations.of(RpcMonitorCollectionAutoConfiguration.class))
                .withPropertyValues("easy4j.rpc.monitor.enabled=true",
                        "easy4j.rpc.monitor.storage.url=" + connection,
                        "easy4j.rpc-monitor.query.enabled=true",
                        "easy4j.rpc-monitor.query.datasource.url=" + connection)
                .run(context -> {
                    assertThat(context).hasSingleBean(RpcObserver.class).hasSingleBean(RpcMonitorQuery.class);
                    assertThat(context.getBean(RpcMonitorQuery.class).instances().isAvailable()).isTrue();
                });
    }

    /**
     * 同时启动采集端和查询端，验证启动线程会创建监控表，首个采集窗口前即可查询空结果。
     */
    @Test
    void readsEmptyMonitoringTablesImmediatelyAfterStartup() {
        String url = "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
        JdbcDataSource source = new JdbcDataSource();
        source.setURL(url);
        source.setUser("sa");
        Thread startupThread = Thread.currentThread();
        var firstWriterConnection = new AtomicReference<Thread>();
        DataSource writer = new DelegatingDataSource(source) {
            /**
             * 记录写入端首次获取连接的线程，区分启动建表和定时采集建表。
             *
             * @return H2 写入端连接，由调用方关闭
             * @throws SQLException 测试数据源连接失败
             */
            @Override
            public Connection getConnection() throws SQLException {
                firstWriterConnection.compareAndSet(null, Thread.currentThread());
                return super.getConnection();
            }
        };

        contextRunner.withConfiguration(AutoConfigurations.of(RpcMonitorCollectionAutoConfiguration.class))
                .withBean(DataSource.class, () -> writer)
                .withPropertyValues("easy4j.rpc.monitor.enabled=true", "easy4j.rpc-monitor.query.enabled=true",
                        "easy4j.rpc-monitor.query.datasource.url=" + url + "@sa:")
                .run(context -> {
                    assertThat(context).hasSingleBean(RpcObserver.class).hasSingleBean(RpcMonitorQuery.class);
                    assertThat(firstWriterConnection.get()).isSameAs(startupThread);

                    var query = context.getBean(RpcMonitorQuery.class);
                    var instances = query.instances();
                    assertThat(instances.isAvailable()).isTrue();
                    assertThat(instances.getIntervalMillis()).isEqualTo(15_000L);
                    assertThat(instances.getInstances()).isEmpty();
                    var trend = query.trend(1, null, null, null);
                    assertThat(trend.isAvailable()).isTrue();
                    assertThat(trend.getPoints()).isEmpty();
                });
    }

    /**
     * 模拟资源使用率仍为浮点列的监控库，验证新版写入端可继续写入旧列。
     * 查询时屏蔽 RPC 自动装配和观测器类，监控端使用仅有 SELECT 权限的独立用户读取这些值。
     *
     * @throws Exception 测试库建表、授权或样本写入失败
     */
    @Test
    void readsRpcWindowsWithDedicatedReadOnlyCredentials() throws Exception {
        String url = "jdbc:h2:mem:" + UUID.randomUUID();
        JdbcDataSource writer = new JdbcDataSource();
        writer.setURL(url + ";DB_CLOSE_DELAY=-1");
        writer.setUser("sa");
        var properties = new RpcMonitorProperties();
        long now = System.currentTimeMillis();
        new JdbcRpcMetricStore(writer, properties).cleanup("demo", now);
        try (var connection = writer.getConnection(); var statement = connection.createStatement()) {
            for (String column : List.of("cpu_percent", "jvm_cpu_percent", "memory_percent", "jvm_memory_percent", "disk_percent")) {
                statement.execute("alter table rpc_monitor_instance alter column " + column + " double precision");
            }
            statement.execute("create user rpc_reader password 'test-reader-password'");
            statement.execute("grant select on rpc_monitor_window, rpc_monitor_instance to rpc_reader");
        }
        long start = Math.floorDiv(now, 15_000) * 15_000 - 15_000;
        var series = new RpcMetricBatch.Series("orders", "provider", RpcObserver.Kind.SERVER);
        var counters = new RpcMetricBatch.Counters(12, 11, 12, 1_000_000, 1, 0, 0, 0, 0, 0, 0);
        var snapshot = new RpcMetricBatch.Instance("orders", "provider", "127.0.0.1", 9080,
                now - 60_000, now, now + 45_000, RpcMetricBatch.InstanceStatus.NORMAL,
                100, 1, 10.125, 5.25, 30.375, 15.5, 40.625, List.of("easy4j"), List.of("1.0.0"));
        new JdbcRpcMetricStore(writer, properties)
                .write(new RpcMetricBatch("demo", "writer", 15_000, Map.of(start, Map.of(series, counters)), List.of(snapshot)));
        try (var connection = writer.getConnection(); var statement = connection.createStatement();
             var rows = statement.executeQuery("select cpu_percent from rpc_monitor_instance")) {
            assertThat(rows.getMetaData().getColumnType(1)).isEqualTo(Types.DOUBLE);
        }

        contextRunner.withClassLoader(new FilteredClassLoader(RpcMonitorCollectionAutoConfiguration.class, RpcObserver.class))
                .withPropertyValues(
                        "easy4j.rpc-monitor.query.enabled=true",
                        "easy4j.rpc-monitor.query.environment=demo",
                        "easy4j.rpc-monitor.query.datasource.type=jdbc",
                        "easy4j.rpc-monitor.query.datasource.url=" + url + "@rpc_reader:test-reader-password",
                        "easy4j.rpc.monitor.storage.url=jdbc:invalid:writer")
                .run(context -> {
                    assertThat(context).hasSingleBean(RpcMonitorQuery.class);
                    var query = context.getBean(RpcMonitorQuery.class);
                    assertThat(query.instances().getInstances()).satisfiesExactly(instance -> {
                        assertThat(instance.getCpuPercent()).isEqualTo(10.125);
                        assertThat(instance.getJvmCpuPercent()).isEqualTo(5.25);
                        assertThat(instance.getMemoryPercent()).isEqualTo(30.375);
                        assertThat(instance.getJvmMemoryPercent()).isEqualTo(15.5);
                        assertThat(instance.getDiskPercent()).isEqualTo(40.625);
                    });
                    var trend = query.trend(1, "orders", "provider", "SERVER");
                    assertThat(trend.getPoints()).hasSize(1);
                    assertThat(trend.getPoints().get(0).getCallCount()).isEqualTo(12);
                    assertThat(query.trend(1, "inventory", null, "SERVER").getPoints()).isEmpty();
                });
    }

    /**
     * 读取超过双精度浮点数有效位数的定点值，验证 ORM 投影不会在读取时丢失小数精度。
     */
    @Test
    void mapsDecimalValuesWithoutFloatingPointRounding() {
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + UUID.randomUUID());
        source.setUser("sa");
        var database = OrmFactory.getInternal(source, config -> config.setPrintSqlIs(false));
        var percent = new BigDecimal("10.12345678901234567890");
        var rows = database.query("SELECT CAST(? AS DECIMAL(30, 20)) AS cpu_percent",
                RpcMonitorInstanceView.class, percent);
        assertThat(rows).satisfiesExactly(row -> assertThat(row.getCpuPercent()).isEqualByComparingTo(percent));
    }

    /**
     * 查询九十天的趋势时覆盖多个读取分段。各段按相同的粒度出点，
     * 同一展示窗口内多个采集进程和原始窗口的实例数需要去重。
     *
     * @throws Exception 关系库初始化或写入样本失败
     */
    @Test
    void mergesLongRangeWindowsAndCountsDistinctInstances() throws Exception {
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        var store = new JdbcRpcMetricStore(source, new RpcMonitorProperties());
        var settings = new RpcMonitorQueryProperties();
        settings.setEnvironment("demo");
        settings.applyDefaults(new RpcMonitorProperties());
        long expectedStep = 7_200_000;
        long roundedNow = Math.floorDiv(System.currentTimeMillis(), expectedStep) * expectedStep;
        long recent = roundedNow - 2 * expectedStep;
        long earlier = roundedNow - 800 * expectedStep;
        var provider = new RpcMetricBatch.Series("orders", "provider", RpcObserver.Kind.SERVER);
        var another = new RpcMetricBatch.Series("orders", "other", RpcObserver.Kind.SERVER);
        var counters = new RpcMetricBatch.Counters(4, 3, 4, 400, 1, 0, 0, 0, 0, 0, 0);
        store.write(new RpcMetricBatch("demo", "one", 15_000,
                Map.of(earlier, Map.of(provider, counters), recent, Map.of(provider, counters)), List.of()));
        store.write(new RpcMetricBatch("demo", "two", 15_000,
                Map.of(recent + 300_000, Map.of(provider, counters, another, counters)), List.of()));

        var response = new JdbcRpcMonitorQuery(source, settings).trend(129_600, "orders", null, "SERVER");
        assertThat(response.getStepMillis()).isEqualTo(expectedStep);
        var points = response.getPoints();
        assertThat(points).hasSize(2);
        var firstPoint = points.get(0);
        var lastPoint = points.get(1);
        assertThat(firstPoint.getSlotAt()).isEqualTo(earlier);
        assertThat(lastPoint.getSlotAt()).isEqualTo(recent);
        assertThat(lastPoint.getCallCount()).isEqualTo(12L);
        assertThat(lastPoint.getReportedInstances()).isEqualTo(2);
    }

    /**
     * 显式查询开关优先于采集总开关，支持关闭查询并继续采集。
     */
    @Test
    void explicitQuerySwitchOverridesCollectionSwitch() {
        contextRunner.withPropertyValues("easy4j.rpc-monitor.query.enabled=false", "easy4j.rpc.monitor.enabled=true")
                .run(context -> assertThat(context).doesNotHaveBean(RpcMonitorQuery.class));
    }

    /**
     * 使用独立写入连接时，验证采集总开关只启用写入端，查询端通过自己的开关启用。
     */
    @Test
    void separateStorageConfigurationDoesNotEnableQueries() {
        contextRunner.withPropertyValues(
                        "easy4j.rpc.monitor.enabled=true",
                        "easy4j.rpc.monitor.storage.type=jdbc",
                        "easy4j.rpc.monitor.storage.url=jdbc:h2:mem:writer")
                .run(context -> assertThat(context).doesNotHaveBean(RpcMonitorQuery.class));
    }

    /**
     * 模拟配置文件残留已移除的平铺 JDBC 参数，验证采集和查询仍使用同一个应用数据源。
     */
    @Test
    void usesApplicationDataSourceWhenOnlyRemovedConnectionKeysAreSet() {
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        source.setUser("sa");

        contextRunner.withConfiguration(AutoConfigurations.of(RpcMonitorCollectionAutoConfiguration.class))
                .withBean(DataSource.class, () -> source)
                .withPropertyValues(
                        "easy4j.rpc.monitor.enabled=true",
                        "easy4j.rpc.monitor.jdbc-url=jdbc:invalid:writer",
                        "easy4j.rpc.monitor.username=retired-user",
                        "easy4j.rpc.monitor.password=unused")
                .run(context -> {
                    assertThat(context).hasSingleBean(RpcObserver.class).hasSingleBean(RpcMonitorQuery.class);
                    var instances = context.getBean(RpcMonitorQuery.class).instances();
                    assertThat(instances.isAvailable()).isTrue();
                    assertThat(instances.getInstances()).isEmpty();
                });
    }

    /**
     * 当部署只通过环境变量开启采集时，查询侧不能把采集开关识别为自己的开关。
     */
    @Test
    void collectionEnvironmentVariablesDoNotEnableQueries() {
        contextRunner.withInitializer(context -> context.getEnvironment().getPropertySources().addFirst(
                        new SystemEnvironmentPropertySource("test-systemEnvironment", Map.of(
                                "EASY4J_RPC_MONITOR_ENABLED", "true",
                                "EASY4J_RPC_MONITOR_STORAGE_TYPE", "jdbc",
                                "EASY4J_RPC_MONITOR_STORAGE_URL", "jdbc:h2:mem:writer"))))
                .run(context -> assertThat(context).doesNotHaveBean(RpcMonitorQuery.class));
    }

    /**
     * 旧的数据源类型名称映射到通用 JDBC 后端，连接方言不受旧配置名称影响。
     */
    @Test
    void legacyDialectNameUsesGenericJdbcBackend() {
        contextRunner.withPropertyValues(
                        "easy4j.rpc-monitor.query.enabled=true",
                        "easy4j.rpc-monitor.query.datasource.type=mysql",
                        "easy4j.rpc-monitor.query.datasource.url=jdbc:h2:mem:reader")
                .run(context -> assertThat(context).hasSingleBean(RpcMonitorQuery.class));
    }

    /**
     * 未接入的查询后端给出明确错误，需由调用方提供匹配的查询实现。
     */
    @Test
    void rejectsUnknownBackend() {
        contextRunner.withPropertyValues(
                        "easy4j.rpc-monitor.query.enabled=true",
                        "easy4j.rpc-monitor.query.datasource.type=mongodb",
                        "easy4j.rpc-monitor.query.datasource.url=jdbc:h2:mem:reader")
                .run(context -> assertThat(context).hasFailed().getFailure()
                        .hasRootCauseMessage("不支持的监控查询数据源类型，请使用 JDBC 类型或提供 RpcMonitorQuery 实现"));
    }
}
