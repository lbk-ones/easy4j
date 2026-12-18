package io.github.lbkones.registry.jdbc;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.registry.Registry;
import io.github.lbkones.registry.RegistryConfig;
import io.github.lbkones.registry.RegistryFactory;
import io.github.lbkones.registry.RegistryNode;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.time.SystemClock;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;

import javax.sql.DataSource;
import java.sql.Timestamp;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 以隔离的 H2 注册库模拟调度方和多个工作进程，验证公开接口与 RPC 原有注册表兼容。
 * 每个用例使用独立数据库，注册客户端通过自动关闭块回收临时节点。
 */
class JdbcNodeRegistryTest {

    private final DataSource source = OrmFactory.getTempDataSource(
            "jdbc:h2:mem:registry_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1@sa:", null, null
    );
    private final JdbcTemplate jdbc = new JdbcTemplate(source);

    /**
     * 多个处理器共用一次心跳，服务名必须完整匹配。独立命名空间互不可见，
     * 即使名字包含路径和 SQL 通配符，也不能串库或影响原有 RPC 的订阅路径。
     */
    @Test
    void indexesServicesAndIsolatesNamespaces() {
        try (Registry center = RegistryFactory.createNodeRegistry(new RegistryConfig(), source, "jobs/_%", 15_000);
             Registry worker = RegistryFactory.createNodeRegistry(new RegistryConfig(), source, "jobs/_%", 15_000);
             Registry other = RegistryFactory.createNodeRegistry(new RegistryConfig(), source, "jobs/a", 15_000);
             JdbcRegistryStore rpc = new JdbcRegistryStore(() -> source)) {
            center.start();
            worker.start();
            other.start();
            rpc.put("/e4j/node/order/127.0.0.1:9898", "rpc-node", true);

            Set<String> services = new HashSet<>(Set.of("order", "report"));
            Map<String, String> metrics = new HashMap<>(Map.of("running", "3"));
            RegistryNode node = new RegistryNode("work/01", "127.0.0.1", 9010, services, metrics);
            services.clear();
            metrics.clear();
            worker.heartbeat(node);
            assertTrue(other.nodes().isEmpty());
            assertTrue(center.discover("Order").isEmpty());
            assertTrue(center.discover("ord").isEmpty());
            assertEquals("work/01", center.discover("order").get(0).getNodeId());
            assertEquals("3", center.discover("report").get(0).getMetadata().get("running"));
            assertThrows(UnsupportedOperationException.class, () -> center.discover("report").clear());
            assertTrue(center.nodes().get(0).getHeartbeatTime() > 0);
            assertEquals(2, jdbc.queryForObject("select count(*) from sys_e4j_jdbc_reg_data", Integer.class));

            worker.heartbeat(new RegistryNode("work/01", "127.0.0.1", 9010, Set.of("order"), null));
            assertEquals(1, center.nodes().size());
            assertTrue(center.discover("report").isEmpty());
            worker.close();
            assertTrue(center.nodes().isEmpty());
            assertEquals("rpc-node", rpc.get("/e4j/node/order/127.0.0.1:9898"));
        }
    }

    /**
     * 停发策略独立于心跳，验证并发上报时管理决定不会丢失，旧进程延迟退出也不会删除新会话。
     *
     * @throws Exception 并发心跳失败或线程池不能及时退出
     */
    @Test
    void preservesPauseAcrossHeartbeatsAndRestarts() throws Exception {
        try (Registry center = RegistryFactory.createNodeRegistry(new RegistryConfig(), source, "jobs", 15_000);
             Registry first = RegistryFactory.createNodeRegistry(new RegistryConfig(), source, "jobs", 15_000);
             Registry next = RegistryFactory.createNodeRegistry(new RegistryConfig(), source, "jobs", 15_000)) {
            center.start();
            first.start();
            next.start();
            RegistryNode current = new RegistryNode("node", "127.0.0.1", 9010, Set.of("report"), null);
            first.heartbeat(current);
            assertEquals(1, center.discover("report").size());
            var pool = Easy4jThreads.newSingleThreadExecutor("registry-test-", true);
            try {
                var renew = pool.submit(() -> {
                    for (int i = 0; i < 10; i++) {
                        first.heartbeat(current);
                    }
                });
                center.setEnabled("node", false);
                renew.get(10, TimeUnit.SECONDS);
            } finally {
                pool.shutdownNow();
                assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
            }
            assertFalse(center.nodes().get(0).isEnabled());
            assertTrue(center.discover("report").isEmpty());

            next.heartbeat(new RegistryNode("node", "127.0.0.1", 9110, Set.of("report"), null));
            first.close();
            RegistryNode replacement = center.nodes().get(0);
            assertEquals(9110, replacement.getPort());
            assertFalse(replacement.isEnabled());
            center.setEnabled("node", true);
            assertTrue(center.discover("report").get(0).isEnabled());
            next.close();
            assertEquals(0, jdbc.queryForObject("select count(*) from sys_e4j_jdbc_reg_data", Integer.class));
        }
    }

    /**
     * 模拟异常终止且数据残留的进程。清理只针对本命名空间的过期临时行，保留持久停发标识。
     */
    @Test
    void filtersDeadWorkersAndReclaimsOnlyScopedLeases() {
        try (Registry first = RegistryFactory.createNodeRegistry(new RegistryConfig(), source, "jobs", 15_000);
             Registry other = RegistryFactory.createNodeRegistry(new RegistryConfig(), source, "different", 15_000)) {
            first.start();
            other.start();
            RegistryNode node = new RegistryNode("node", "127.0.0.1", 9010, Set.of("order"), null);
            first.heartbeat(node);
            other.heartbeat(node);
            first.setEnabled("node", false);
            long expiredAt = SystemClock.now() - 60_000;
            RegistryNode expired = new RegistryNode(
                    "node", "127.0.0.1", 9010, Set.of("order"), null, expiredAt, true
            );
            jdbc.update("update sys_e4j_jdbc_reg_data set data_value = ?, last_update_date = ? where data_type = ?",
                    JacksonUtil.toJson(expired), new Timestamp(expiredAt), "0");
            assertTrue(first.nodes().isEmpty());
            assertEquals(2, jdbc.queryForObject("select count(*) from sys_e4j_jdbc_reg_data", Integer.class));

            first.heartbeat(node);
            assertFalse(first.nodes().get(0).isEnabled());
        }
    }

    /**
     * 启动前和关闭后均拒绝操作，全局禁用自动建表时不访问注册库。
     *
     * @throws Exception 释放测试环境绑定失败
     */
    @Test
    void respectsDisabledAutoDdlAndRejectsLateHeartbeats() throws Exception {
        var environment = new MockEnvironment().withProperty("easy4j.disabled.db.autoddl", "true");
        try (var ignored = Easy4j.useEnvironment(environment);
             Registry registry = RegistryFactory.createNodeRegistry(new RegistryConfig(), source, "jobs", 15_000)) {
            assertThrows(IllegalStateException.class, registry::nodes);
            registry.start();
            assertThrows(IllegalStateException.class, () -> registry.discover("report"));
            assertEquals(0, jdbc.queryForObject(
                    "select count(*) from information_schema.tables where table_name = 'SYS_E4J_JDBC_REG_DATA'",
                    Integer.class
            ));
            registry.close();
            assertThrows(IllegalStateException.class, registry::start);
            RegistryNode node = new RegistryNode("node", "127.0.0.1", 9010, Set.of("report"), null);
            assertThrows(IllegalStateException.class, () -> registry.heartbeat(node));
        }
    }

    /**
     * 非法的声明在访问数据库之前就应失败，避免发布无法路由的节点。
     */
    @Test
    void rejectsInvalidAddressesAndMissingServices() {
        assertThrows(IllegalArgumentException.class,
                () -> RegistryFactory.createNodeRegistry(new RegistryConfig(), source, " ", 10));
        assertThrows(IllegalArgumentException.class,
                () -> RegistryFactory.createNodeRegistry(new RegistryConfig(), source, "jobs", 0));
        assertThrows(IllegalArgumentException.class,
                () -> new RegistryNode("node", "127.0.0.1", 0, Set.of("test"), null));
        assertThrows(IllegalArgumentException.class,
                () -> new RegistryNode("node", "127.0.0.1", 9010, Set.of(), null));
        assertThrows(IllegalArgumentException.class,
                () -> new RegistryNode("node", "127.0.0.1", 9010, Set.of(" "), null));
    }
}
