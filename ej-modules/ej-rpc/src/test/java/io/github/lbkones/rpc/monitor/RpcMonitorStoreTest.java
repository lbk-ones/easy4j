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
package io.github.lbkones.rpc.monitor;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.dbaccess.OrmInternal;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.rpc.client.RpcClient;
import org.springframework.mock.env.MockEnvironment;
import io.github.lbkones.rpc.config.E4jRpcConfig;
import io.github.lbkones.rpc.domain.RpcCallMetadata;
import io.github.lbkones.rpc.domain.RpcRequest;
import io.github.lbkones.registry.RegisterType;
import io.github.lbkones.rpc.enums.RpcResponseStatus;
import io.github.lbkones.rpc.server.RpcServer;
import io.github.lbkones.rpc.utils.Host;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.sql.SQLException;
import java.sql.Types;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 验证真实 RPC 调用经统一存储契约上报，以及 JDBC 实现的窗口重放和保留策略。
 */
class RpcMonitorStoreTest {
    /**
     * 验证禁用后即使指定独立监控库也不创建周期采集器，程序化初始化不创建表。
     * 应用显式提供非数据库存储时继续允许采集。
     *
     * @throws SQLException 无法连接测试库
     */
    @Test
    void disablesBuiltInJdbcCollectionOnly() throws SQLException {
        var source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + UUID.randomUUID());
        var runner = new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(RpcMonitorCollectionAutoConfiguration.class))
                .withPropertyValues("easy4j.rpc.monitor.enabled=true", "easy4j.disabled.db.autoddl=true");
        runner.withPropertyValues("easy4j.rpc.monitor.storage.url=" + source.getURL())
                .run(context -> assertThat(context).doesNotHaveBean(RpcMonitorCollector.class));
        runner.withBean(RpcMetricStore.class, () -> batch -> {})
                .run(context -> assertThat(context).hasSingleBean(RpcMonitorCollector.class));
        var env = new MockEnvironment().withProperty("easy4j.disabled.db.autoddl", "true");
        try (var keeper = source.getConnection(); var ignored = Easy4j.useEnvironment(env)) {
            new JdbcRpcMetricStore(source, new RpcMonitorProperties()).initializeSchema();
            try (var tables = keeper.getMetaData().getTables(null, "PUBLIC", "RPC_MONITOR_%", null)) {
                assertFalse(tables.next());
            }
        }
    }

    /**
     * 向同一服务发起 Easy4j 与 HTTP 调用，核验双端计数、快照和通信层探活过滤。
     *
     * @throws Exception RPC 建连、反射、数据库操作或测试等待中断
     */
    @Test
    void recordsBothProtocolPathsAndExcludesEcho() throws Exception {
        RpcMonitorProperties properties = new RpcMonitorProperties();
        properties.setInterval(Duration.ofSeconds(1));
        List<RpcMetricBatch> reports = new CopyOnWriteArrayList<>();
        RpcMetricStore store = reports::add;
        E4jRpcConfig config = new E4jRpcConfig();
        config.setRegisterType(RegisterType.NONE);
        config.getServer().setServerName("monitor-test");
        config.getServer().setPort(0);
        config.getServer().setProtocols(List.of("easy4j", "http"));
        try (RpcMonitorCollector collector = new RpcMonitorCollector(store, properties, "test-client")) {
            config.setObserver(collector);
            try (RpcServer server = new RpcServer(config); RpcClient client = new RpcClient(config)) {
                server.export("monitor-test", Echo.class, () -> "ok");
                int port = server.bind();
                var easy4j = new Host("easy4j://127.0.0.1:" + port);
                var http = new Host("http://127.0.0.1:" + port);
                var request = RpcRequest.of(Echo.class.getMethod("echo"), null, "monitor-test");
                assertEquals("ok", client.sendRequestSync(request, easy4j).getResult());
                assertEquals("ok", client.sendRequestSync(request, http).getResult());
                RpcCallMetadata.apply(request, "9.0.0", null);
                assertEquals(RpcResponseStatus.SERVICE_VERSION_NOT_FOUND.getCode(), client.sendRequestSync(request, http).getCode());
                var probe = new RpcRequest();
                probe.setServiceName("monitor-test");
                probe.serverHandler(RpcCallMetadata.ECHO);
                assertEquals(200, client.sendRequestSync(probe, easy4j).getCode());

                long deadline = System.nanoTime() + Duration.ofSeconds(12).toNanos();
                do {
                    Thread.sleep(100);
                } while (calls(reports, RpcObserver.Kind.CLIENT, false) < 3 && System.nanoTime() < deadline);
                assertEquals(3, calls(reports, RpcObserver.Kind.SERVER, false));
                assertEquals(2, calls(reports, RpcObserver.Kind.SERVER, true));
                assertEquals(3, calls(reports, RpcObserver.Kind.CLIENT, false));
                assertEquals(2, calls(reports, RpcObserver.Kind.CLIENT, true));
                assertEquals(3, calls(reports, RpcObserver.Kind.ATTEMPT, false));
                assertTrue(reports.stream().flatMap(report -> report.snapshots().stream())
                        .anyMatch(snapshot -> snapshot.port() == port && snapshot.protocols().contains("http")));
            }
        }
    }

    /**
     * 重放已提交窗口，验证分钟汇总和值不重复，并用短保留策略验证各层独立清理。
     *
     * @throws Exception H2 写入或查询失败
     */
    @Test
    void replaysWindowAndRetainsCoarserHistory() throws Exception {
        RpcMonitorProperties properties = new RpcMonitorProperties();
        properties.setRetention(Duration.ofMinutes(5));
        properties.setMinuteRetention(Duration.ofMinutes(30));
        properties.setFiveMinuteRetention(Duration.ofHours(2));
        properties.validate();
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        JdbcRpcMetricStore store = new JdbcRpcMetricStore(source, properties);
        long start = RpcMetricBatch.align(System.currentTimeMillis() - 12 * 60_000, 60_000);
        var series = new RpcMetricBatch.Series("orders", "provider-1", RpcObserver.Kind.SERVER);
        var counters = new RpcMetricBatch.Counters(38, 35, 38, 43_000_000, 0, 0, 0, 0, 3, 0, 0);
        var windows = Map.of(start, Map.of(series, counters), start + 15_000, Map.of(series, counters));
        var batch = new RpcMetricBatch("test", "test-writer", 15_000, windows, List.of());
        store.write(batch);
        assertEquals(Map.of(0, 76L, 1, 76L, 2, 76L), callsByTier(source));
        store = new JdbcRpcMetricStore(source, properties);
        store.write(batch);
        store.write(new RpcMetricBatch("test", "test-writer", 15_000, Map.of(start, Map.of()), List.of()));
        assertEquals(Map.of(0, 38L, 1, 38L, 2, 38L), callsByTier(source));
        store.cleanup("test", System.currentTimeMillis());

        assertEquals(Map.of(1, 38L, 2, 38L), callsByTier(source));
        store.cleanup("test", System.currentTimeMillis() + Duration.ofHours(3).toMillis());
        assertTrue(callsByTier(source).isEmpty());
    }

    /**
     * 从空库写入包含小数、负值和零的资源快照，校验自动建表的列类型和实际落库精度。
     *
     * @throws SQLException H2 建表、写入或查询失败
     */
    @Test
    void createsDecimalColumnsAndPreservesInstancePercentages() throws SQLException {
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        long now = System.currentTimeMillis();
        var snapshot = new RpcMetricBatch.Instance("orders", "provider", "localhost", 9080, now, now, now + 45_000,
                RpcMetricBatch.InstanceStatus.NORMAL, 100, 0,
                0.10000000000000002, -100, 38.27, 99.99999999999999, 0, List.of(), List.of());
        new JdbcRpcMetricStore(source, new RpcMonitorProperties())
                .write(new RpcMetricBatch("test", "test-writer", 15_000, Map.of(), List.of(snapshot)));

        try (var connection = source.getConnection(); var statement = connection.createStatement();
             var rows = statement.executeQuery("""
                     select cpu_percent, jvm_cpu_percent, memory_percent, jvm_memory_percent, disk_percent
                     from rpc_monitor_instance
                     """)) {
            var columns = rows.getMetaData();
            for (int index = 1; index <= columns.getColumnCount(); index++) {
                assertThat(columns.getColumnType(index)).isIn(Types.DECIMAL, Types.NUMERIC);
                assertEquals(24, columns.getPrecision(index));
                assertEquals(18, columns.getScale(index));
            }
            assertTrue(rows.next());
            assertThat(rows.getBigDecimal("cpu_percent")).isEqualByComparingTo("0.10000000000000002");
            assertThat(rows.getBigDecimal("jvm_cpu_percent")).isEqualByComparingTo("-100");
            assertThat(rows.getBigDecimal("memory_percent")).isEqualByComparingTo("38.27");
            assertThat(rows.getBigDecimal("jvm_memory_percent")).isEqualByComparingTo("99.99999999999999");
            assertThat(rows.getBigDecimal("disk_percent")).isZero();
        }
    }

    /**
     * 写入快照被数据库约束拒绝时，已执行的原始窗口和汇总批量操作也必须回滚。
     * 恢复后重试同一批次，验证三个层级都能写入且重复执行时计数保持一致。
     *
     * @throws SQLException H2 准备或查询失败
     */
    @Test
    void rollsBackAllWindowTiersWhenSnapshotBatchFails() throws SQLException {
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        JdbcRpcMetricStore store = new JdbcRpcMetricStore(source, new RpcMonitorProperties());
        long now = System.currentTimeMillis();
        long start = RpcMetricBatch.align(now, 15_000) - 15_000;
        var series = new RpcMetricBatch.Series("orders", "provider", RpcObserver.Kind.SERVER);
        var counters = new RpcMetricBatch.Counters(3, 3, 3, 300, 0, 0, 0, 0, 0, 0, 0);
        store.cleanup("test", now);
        try (var connection = source.getConnection(); var statement = connection.createStatement()) {
            statement.execute("alter table rpc_monitor_instance add constraint monitor_weight check (node_weight < 100)");
        }
        var snapshot = new RpcMetricBatch.Instance("orders", "provider", "localhost", 9080, now, now, now + 45_000,
                RpcMetricBatch.InstanceStatus.NORMAL, 100, 0, 0, 0, 0, 0, 0, List.of(), List.of());
        var batch = new RpcMetricBatch("test", "test-writer", 15_000, Map.of(start, Map.of(series, counters)), List.of(snapshot));
        assertThrows(SQLException.class, () -> store.write(batch));
        assertTrue(callsByTier(source).isEmpty());

        try (var connection = source.getConnection(); var statement = connection.createStatement()) {
            statement.execute("alter table rpc_monitor_instance drop constraint monitor_weight");
        }
        store.write(batch);
        store.write(batch);
        assertEquals(Map.of(0, 3L, 1, 3L, 2, 3L), callsByTier(source));
    }

    /**
     * 显式指定监控库或关闭采集时不能污染主库。恢复主库采集后，两张表都必须在迁移前存在。
     *
     * @throws SQLException 无法维持用例的内存数据库连接
     */
    @Test
    void preparesOnlyLocalMonitorTablesBeforeMigration() throws SQLException {
        var source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + UUID.randomUUID());
        var orm = OrmFactory.getInternal(source, config -> config.setInTransaction(false));
        var env = new MockEnvironment().withProperty("easy4j.rpc.monitor.enabled", "true")
                .withProperty("easy4j.rpc.monitor.storage.url", "jdbc:h2:mem:outside");
        String query = "select table_name from information_schema.tables where table_name like 'RPC_MONITOR_%'";
        try (var keeper = source.getConnection(); var ignored = Easy4j.useEnvironment(env)) {
            OrmInternal.exeAll(source);
            assertTrue(orm.queryMapListBySql(query, false).isEmpty());
            env.setProperty("easy4j.rpc.monitor.storage.url", "");
            env.setProperty("easy4j.rpc.monitor.collect", "false");
            OrmInternal.exeAll(source);
            assertTrue(orm.queryMapListBySql(query, false).isEmpty());
            env.setProperty("easy4j.rpc.monitor.collect", "true");
            OrmInternal.exeAll(source);
            assertEquals(2, orm.queryMapListBySql(query, false).size());
        }
    }

    /**
     * 仅提供自定义存储 Bean，验证 Spring 配置可以装配默认采集器而无需 JDBC 数据源。
     */
    @Test
    void autoconfiguresCollectionWithCustomStorage() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(RpcMonitorCollectionAutoConfiguration.class))
                .withPropertyValues("easy4j.rpc.monitor.enabled=true", "easy4j.rpc.monitor.storage.type=custom")
                .withBean(RpcMetricStore.class, () -> batch -> {})
                .run(context -> {
                    assertThat(context).hasSingleBean(RpcObserver.class);
                    assertThat(context.getBean(RpcObserver.class)).isInstanceOf(RpcMonitorCollector.class);
                });
    }

    /**
     * 从各批次中累加指定调用口径的记录，避免依赖时钟是否跨越窗口。
     *
     * @param reports 存储实现已经接收的批次
     * @param kind 待核验的调用口径
     * @param onlySuccessful 是否只统计成功结果
     * @return 指定口径的完成数或成功数
     */
    private static long calls(List<RpcMetricBatch> reports, RpcObserver.Kind kind, boolean onlySuccessful) {
        return reports.stream().flatMap(report -> report.windows().values().stream())
                .flatMap(window -> window.entrySet().stream())
                .filter(row -> row.getKey().kind() == kind && row.getKey().service().equals("monitor-test"))
                .map(Map.Entry::getValue)
                .mapToLong(counters -> onlySuccessful ? counters.successes() : counters.calls()).sum();
    }

    /**
     * 直接检查 JDBC 写入的各级窗口，查询端的部署不影响本用例。
     *
     * @param source 当前用例的数据源
     * @return 每级窗口累计的调用数
     * @throws SQLException 读取测试库失败
     */
    private static Map<Integer, Long> callsByTier(JdbcDataSource source) throws SQLException {
        Map<Integer, Long> calls = new HashMap<>();
        try (var connection = source.getConnection(); var statement = connection.createStatement();
             var rows = statement.executeQuery("select tier, sum(call_count) from rpc_monitor_window group by tier")) {
            while (rows.next()) {
                calls.put(rows.getInt(1), rows.getLong(2));
            }
        }
        return calls;
    }

    /**
     * 用于通过真实二进制和 HTTP 客户端访问的最小业务契约。
     */
    public interface Echo {
        /**
         * 返回当前服务的固定应答。
         *
         * @return 固定测试文本
         */
        String echo();
    }
}
