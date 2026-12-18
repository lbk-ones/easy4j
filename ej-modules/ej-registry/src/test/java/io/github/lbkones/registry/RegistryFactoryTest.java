package io.github.lbkones.registry;

import io.github.lbkones.registry.jdbc.JdbcRegistry;
import io.github.lbkones.registry.nacos.NacosRegistry;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockConstruction;

/**
 * 从独立应用入口验证注册工厂的资源边界、后端选择和实例策略。
 * 每个 JDBC 用例使用私有 H2 库，工厂负责关闭订阅线程，Nacos 只创建实例。
 */
class RegistryFactoryTest {

    /**
     * 两个工厂在相同路径分别读写，验证各自使用独立的注册库。
     * 配置专用地址的工厂不得借用外部连接，未指定地址的工厂可沿用宿主数据源。
     *
     * @throws IOException 关闭注册后端失败
     */
    @Test
    void isolatesFactoriesAndPrefersExplicitJdbcUrl() throws IOException {
        RegistryConfig config = new RegistryConfig();
        config.setRegistryJdbcUrl("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1@sa:");
        JdbcDataSource shared = new JdbcDataSource();
        shared.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        try (RegistryFactory first = new RegistryFactory(); RegistryFactory second = new RegistryFactory()) {
            Registry dedicated = first.get(config, () -> fail("已指定专用注册库，不应借用宿主连接"));
            Registry fallback = second.get(new RegistryConfig(), () -> shared);
            dedicated.start();
            fallback.start();
            assertSame(dedicated, first.get(config));
            assertNotSame(dedicated, fallback);
            String key = RegisterInfoType.NODE.wrap("orders", new RegistryAddress("127.0.0.1", 9000));
            dedicated.put(key, "dedicated", true);
            fallback.put(key, "shared", true);
            assertEquals("dedicated", dedicated.get(key));
            assertEquals("shared", fallback.get(key));
        }
    }

    /**
     * 由两个公开入口获得的客户端都能同时操作路径和业务节点。注销发布方后，
     * 临时记录必须一起回收，独立的持久策略仍由观察端读取并管理。
     *
     * @throws IOException 关闭共享注册工厂失败
     */
    @Test
    void sharesOneLifecycleForPathsAndNamedNodes() throws IOException {
        RegistryConfig config = new RegistryConfig();
        config.setRegistryJdbcUrl("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1@sa:");
        String key = RegisterInfoType.NODE.wrap("orders", new RegistryAddress("127.0.0.1", 9000));
        RegistryNode worker = new RegistryNode("worker", "127.0.0.1", 9010, Set.of("orders"), null);
        try (RegistryFactory factory = new RegistryFactory();
             Registry observer = RegistryFactory.createNodeRegistry(
                     config, null, RegistryConfig.DEFAULT_NODE_NAMESPACE, RegistryConfig.DEFAULT_NODE_TTL_MILLIS
             )) {
            Registry publisher = factory.get(config);
            assertInstanceOf(JdbcRegistry.class, observer);
            publisher.start();
            observer.start();
            publisher.put(key, "rpc", true);
            publisher.heartbeat(worker);
            assertEquals("rpc", observer.get(key));
            assertEquals("worker", observer.discover("orders").get(0).getNodeId());

            observer.setEnabled("worker", false);
            assertFalse(publisher.nodes().get(0).isEnabled());
            assertEquals("rpc", publisher.get(key));
            factory.close();
            assertNull(observer.get(key));
            assertTrue(observer.nodes().isEmpty());
            assertThrows(IllegalStateException.class, () -> publisher.heartbeat(worker));
            assertThrows(IllegalStateException.class, () -> publisher.put(key, "late", true));

            observer.heartbeat(worker);
            assertTrue(observer.discover("orders").isEmpty());
            observer.setEnabled("worker", true);
            assertEquals(1, observer.discover("orders").size());
        }
    }

    /**
     * 禁用注册时拒绝创建实例，已使用 JDBC 的工厂必须先关闭才能切换到 Nacos。
     * 未调用启动方法前，创建 Nacos 客户端不能依赖可用的网络服务。
     *
     * @throws IOException 释放当前后端失败
     */
    @Test
    void requiresCloseBeforeSwitchingBackend() throws IOException {
        RegistryConfig config = new RegistryConfig();
        try (RegistryFactory factory = new RegistryFactory()) {
            config.setRegisterType(RegisterType.NONE);
            assertThrows(RegistryException.class, () -> factory.get(config));
            config.setRegisterType(RegisterType.JDBC);
            config.setRegistryJdbcUrl("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1@sa:");
            factory.get(config).start();
            config.setRegisterType(RegisterType.NACOS);
            assertThrows(RegistryException.class, () -> factory.get(config));
            factory.close();
            Registry nacos = factory.get(config);
            assertInstanceOf(NacosRegistry.class, nacos);
            assertFalse(nacos.isConnected());
        }
    }

    /**
     * 只有已登记的节点才能写入策略。修改查询结果不能污染工厂缓存，
     * 重开后临时节点应已清除，持久策略仍能从原注册库恢复。
     *
     * @throws IOException 关闭或重新创建注册后端失败
     */
    @Test
    void returnsIndependentPolicyCopiesAndReopensJdbc() throws IOException {
        RegistryConfig config = new RegistryConfig();
        config.setRegistryJdbcUrl("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1@sa:");
        String name = "invoices";
        RegistryAddress host = new RegistryAddress("127.0.0.1", 9100);
        String node = RegisterInfoType.NODE.wrap(name, host);
        try (RegistryFactory factory = new RegistryFactory()) {
            Registry registry = factory.get(config);
            registry.start();
            ServiceControl policies = factory.getServiceControl();
            assertFalse(policies.control(name, host, policy -> policy.setWeight(12)));
            registry.put(node, "online", true);
            assertTrue(policies.control(name, host, policy -> policy.setWeight(12)));
            assertTrue(registry.exists(RegisterInfoType.SERVICE.wrap(name, host)));
            ServiceManagement copy = policies.lookup(name, host).orElseThrow();
            copy.setWeight(99);
            assertEquals(12, policies.lookup(name, host).orElseThrow().getWeight());

            factory.close();
            Registry reopened = factory.get(config);
            assertNotSame(registry, reopened);
            reopened.start();
            assertFalse(reopened.exists(node));
            assertEquals(12, factory.getServiceControl().lookup(name, host).orElseThrow().getWeight());
        }
    }

    /**
     * 模拟后端关闭时的订阅回调。工厂不能带锁调用后端，也不能在旧连接释放期间发放新客户端。
     * 即使后端抛出异常，下一轮也应能使用独立的实例和策略缓存。
     *
     * @throws IOException 测试结束时释放新客户端失败
     */
    @Test
    void detachesBeforeClosingAndRecoversFromCloseFailure() throws IOException {
        RegistryConfig config = new RegistryConfig();
        config.setRegistryJdbcUrl("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1@sa:");
        try (RegistryFactory factory = new RegistryFactory()) {
            ServiceControl previous;
            try (var construction = mockConstruction(JdbcRegistry.class)) {
                factory.get(config);
                previous = factory.getServiceControl();
                doAnswer(invocation -> {
                    assertFalse(Thread.holdsLock(factory));
                    assertThrows(RegistryException.class, () -> factory.get(config));
                    assertThrows(RegistryException.class, factory::getServiceControl);
                    throw new RegistryException("模拟后端关闭失败");
                }).when(construction.constructed().get(0)).close();
                assertThrows(IOException.class, factory::close);
            }
            factory.get(config).start();
            assertNotSame(previous, factory.getServiceControl());
        }
    }
}
