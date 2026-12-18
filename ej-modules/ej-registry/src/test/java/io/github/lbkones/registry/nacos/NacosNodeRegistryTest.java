package io.github.lbkones.registry.nacos;

import com.alibaba.nacos.api.naming.NamingFactory;
import com.alibaba.nacos.api.naming.NamingService;
import com.alibaba.nacos.api.naming.pojo.Instance;
import io.github.lbkones.registry.Registry;
import io.github.lbkones.registry.RegisterType;
import io.github.lbkones.registry.RegistryConfig;
import io.github.lbkones.registry.RegistryFactory;
import io.github.lbkones.registry.RegistryNode;
import io.github.lbkones.pure.crypto.DigestUtil;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * 从真实注册工厂创建节点客户端，只在 SDK 连接处模拟 Naming 服务。
 * 验证节点状态和管理策略隔离，中心关闭不会注销其他客户端的工作实例。
 */
class NacosNodeRegistryTest {

    /**
     * 使用同一组实例模拟上报、服务发现、暂停、换端口重启、恢复和注销。
     *
     * @throws Exception 模拟 SDK 接口或客户端关闭失败
     */
    @Test
    void routesByHandlerAndKeepsPauseAcrossWorkerReplacement() throws Exception {
        RegistryConfig config = new RegistryConfig();
        config.setRegisterType(RegisterType.NACOS);
        config.getRegistryNacos().setGroup("JOB");
        config.getRegistryNacos().setServerAddr("localhost:8848");
        String service = "e4j-nodes-" + DigestUtil.sha256Hex("orders");
        List<Instance> live = new CopyOnWriteArrayList<>();
        List<Instance> policies = new CopyOnWriteArrayList<>();
        NamingService naming = mock(NamingService.class);
        when(naming.getServerStatus()).thenReturn("UP");
        when(naming.selectInstances(service, "JOB", true, false)).thenReturn(live);
        when(naming.getAllInstances(service, "JOB_POLICY", false)).thenReturn(policies);
        doAnswer(call -> {
            Instance instance = call.getArgument(2);
            boolean heartbeat = "JOB".equals(call.getArgument(1));
            assertEquals(heartbeat, instance.isEphemeral());
            List<Instance> records = heartbeat ? live : policies;
            records.removeIf(previous -> previous.getPort() == instance.getPort());
            records.add(instance);
            return null;
        }).when(naming).registerInstance(eq(service), any(String.class), any(Instance.class));
        doAnswer(call -> {
            Instance instance = call.getArgument(2);
            List<Instance> records = instance.isEphemeral() ? live : policies;
            records.removeIf(previous -> previous.getPort() == instance.getPort());
            return null;
        }).when(naming).deregisterInstance(eq(service), any(String.class), any(Instance.class));

        try (var sdk = mockStatic(NamingFactory.class);
             Registry center = RegistryFactory.createNodeRegistry(config, null, "orders", 15000);
             Registry other = RegistryFactory.createNodeRegistry(config, null, "other", 15000)) {
            sdk.when(() -> NamingFactory.createNamingService(any(Properties.class))).thenReturn(naming);
            assertInstanceOf(NacosRegistry.class, center);
            center.start();
            other.start();
            try (var worker = RegistryFactory.createNodeRegistry(config, null, "orders", 15000)) {
                worker.start();
                worker.heartbeat(new RegistryNode("worker", "127.0.0.1", 9021,
                        Set.of("orders.daily", "orders.retry"), Map.of("active", "2")));
                /*
                 * 通过同一个注册客户端按路径观察心跳，验证两种操作使用同一 Naming 连接。
                 */
                assertTrue(center.exists("/e4j/node/" + service + "/127.0.0.1:9021"));
                assertEquals("2", center.discover("orders.daily").get(0).getMetadata().get("active"));
                assertEquals(1, center.discover("orders.retry").size());
                assertTrue(other.nodes().isEmpty());
                center.setEnabled("worker", false);
                assertTrue(center.discover("orders.daily").isEmpty());
                assertFalse(center.nodes().get(0).isEnabled());
            }
            assertTrue(live.isEmpty());
            assertEquals(1, policies.size());
            try (var replacement = RegistryFactory.createNodeRegistry(config, null, "orders", 15000)) {
                replacement.start();
                replacement.heartbeat(new RegistryNode("worker", "127.0.0.1", 9022,
                        Set.of("orders.retry"), Map.of()));
                assertFalse(center.nodes().get(0).isEnabled());
                center.setEnabled("worker", true);
                assertEquals(9022, center.discover("orders.retry").get(0).getPort());
                assertTrue(center.discover("orders.daily").isEmpty());
            }
            assertTrue(policies.isEmpty());
            assertTrue(center.nodes().isEmpty());
        }
        verify(naming, times(4)).shutDown();
    }
}
