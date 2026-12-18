package io.github.lbkones.registry.jdbc;

import io.github.lbkones.registry.RegisterInfoType;
import io.github.lbkones.registry.RegistryAddress;
import io.github.lbkones.registry.RegistryConfig;
import io.github.lbkones.registry.RegistryFactory;
import io.github.lbkones.registry.RegistryNode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 使用显式指定的真实注册库测试路径、节点和持久化策略共表。
 * 空库由生产入口自动建表，每次使用随机命名空间，退出时注销本次会话。
 */
class JdbcDatabaseRegistryTest {

    private static final String HANDLER = "order.sync";
    private static final String WORKER = "worker-a";
    private static final String HOST = "127.0.0.1";
    private static final int PORT = 19001;
    private static final long LEASE_MILLIS = 60000;
    private static final int PAYLOAD_LENGTH = 10000;

    /**
     * 从两个注册工厂客户端核对大字段、路径边界、心跳、停发及注销。
     *
     * @param prefix 指定数据库测试连接的环境变量前缀，未配置时跳过
     * @throws Exception 注册连接不可用或客户端未能关闭
     */
    @ParameterizedTest
    @ValueSource(strings = {"EASY4J_TEST_MYSQL", "EASY4J_TEST_POSTGRES"})
    void sharesRegistryBetweenClients(String prefix) throws Exception {
        String url = System.getenv(prefix + "_URL");
        assumeTrue(url != null && !url.isBlank());
        var source = new JdbcOperate(url, System.getenv(prefix + "_USER"),
                System.getenv(prefix + "_PASSWORD")).getDataSource();
        RegistryConfig config = new RegistryConfig();
        String namespace = "test_" + UUID.randomUUID();
        String path = RegisterInfoType.NODE.wrap(namespace, null);
        String key = RegisterInfoType.NODE.wrap(namespace, new RegistryAddress(HOST, PORT));
        String value = "注册".repeat(PAYLOAD_LENGTH);
        try (var factory = new RegistryFactory();
             var center = RegistryFactory.createNodeRegistry(config, source, namespace, LEASE_MILLIS)) {
            center.start();
            var reader = factory.get(config, () -> source);
            reader.start();
            try (var provider = new RegistryFactory();
                 var worker = RegistryFactory.createNodeRegistry(config, source, namespace, LEASE_MILLIS)) {
                var writer = provider.get(config, () -> source);
                writer.start();
                writer.put(key, value, true);
                assertEquals(value, reader.entries(path).get(key));
                writer.put(key, "更新", true);
                assertEquals("更新", reader.get(key));
                worker.start();
                worker.heartbeat(new RegistryNode(WORKER, HOST, PORT, Set.of(HANDLER), Map.of()));
                assertEquals(WORKER, center.discover(HANDLER).get(0).getNodeId());
                try {
                    center.setEnabled(WORKER, false);
                    assertTrue(center.discover(HANDLER).isEmpty());
                    assertFalse(center.nodes().get(0).isEnabled());
                } finally {
                    center.setEnabled(WORKER, true);
                }
                assertEquals(1, center.discover(HANDLER).size());
            }
            assertTrue(center.nodes().isEmpty());
            assertFalse(reader.exists(key));
        }
    }
}
