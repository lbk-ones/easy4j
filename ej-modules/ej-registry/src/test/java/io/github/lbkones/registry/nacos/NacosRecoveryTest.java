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
package io.github.lbkones.registry.nacos;

import com.alibaba.nacos.api.naming.NamingService;
import com.alibaba.nacos.api.naming.listener.EventListener;
import com.alibaba.nacos.api.naming.pojo.Instance;
import io.github.lbkones.base.properties.RpcProperties;
import io.github.lbkones.registry.ConnectionState;
import io.github.lbkones.registry.RegistryException;
import io.github.lbkones.registry.RegistrySnapshot;
import io.github.lbkones.registry.SubscribeListener;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 以模拟 Naming 客户端验证共享配置、路径映射、断线补拉及原生订阅生命周期。
 * 测试无需外部服务，关闭注册中心时释放通知线程并关闭模拟连接。
 */
class NacosRecoveryTest {

    /**
     * 拷贝统一配置时保留历史连接简写的优先级。修改原配置不应影响本客户端的分组和地址。
     */
    @Test
    void snapshotsConnectionSettingsAndPreservesDefaults() {
        RpcProperties.Nacos properties = new RpcProperties.Nacos();
        properties.setServerAddr("first:8848,second:8848@reader:example");
        properties.setUsername("fallback");
        NacosRegistryConfig config = new NacosRegistryConfig(properties);
        properties.setGroup("changed");
        properties.setServerAddr("changed:8848");
        assertEquals("EASY4J_RPC", config.getGroup());
        assertEquals(5000, config.getCheckPeriod());
        assertEquals(10000, config.getConnectTimeout());
        assertEquals("first:8848,second:8848", config.resolveConnection().url());
        assertEquals("reader", config.resolveConnection().username());
    }

    /**
     * 通过非 RPC 的服务名和历史 IPv6 地址读写，验证临时节点与持久策略进入不同分组，
     * 停用节点不进入发现结果，错误路径或生命周期标志在调用 SDK 前被拒绝。
     *
     * @throws Exception 模拟客户端调用或释放失败
     */
    @Test
    void mapsRegistryAddressesAndSeparatesPersistentPolicies() throws Exception {
        NacosRegistryConfig config = new NacosRegistryConfig();
        config.setGroup("jobs");
        NamingService naming = mock(NamingService.class);
        when(naming.getServerStatus()).thenReturn("UP");
        Instance healthy = instance(9010);
        healthy.setIp("2001:db8::1");
        Instance paused = instance(9011);
        paused.setEnabled(false);
        when(naming.selectInstances("report", "jobs", true, false)).thenReturn(List.of(healthy, paused));
        String key = "/e4j/node/report/2001:db8::1:9010";
        String policy = "/e4j/service/report/[2001:db8::1]:9010";
        try (NacosRegistry registry = new NacosRegistry(config, naming)) {
            registry.start();
            registry.put(key, "node", true);
            registry.put(policy, "weight", false);
            ArgumentCaptor<Instance> captured = ArgumentCaptor.forClass(Instance.class);
            verify(naming).registerInstance(eq("report"), eq("jobs"), captured.capture());
            assertTrue(captured.getValue().isEphemeral());
            assertEquals("2001:db8::1", captured.getValue().getIp());
            assertEquals("node", captured.getValue().getMetadata().get("easy4j.rpc.value"));
            verify(naming).registerInstance(eq("report"), eq("jobs_POLICY"), captured.capture());
            assertFalse(captured.getValue().isEphemeral());
            assertEquals("weight", captured.getValue().getMetadata().get("easy4j.rpc.value"));
            assertEquals("node", registry.get(key));
            assertEquals(List.of("[2001:db8::1]:9010"), List.copyOf(registry.children("/e4j/node/report/")));
            assertThrows(RegistryException.class, () -> registry.put(key, "invalid", false));
            assertThrows(RegistryException.class, () -> registry.put(policy, "invalid", true));
            assertThrows(RegistryException.class, () -> registry.put("/e4j/nodes/report", "invalid", true));
            assertThrows(RegistryException.class, () -> registry.put("/e4j/node//127.0.0.1:9011", "invalid", true));
        }
        verify(naming).shutDown();
    }

    /**
     * 模拟断线期间节点变化，恢复连接后消费者重新获得完整快照。
     *
     * @throws Exception Naming 测试连接、事件等待或关闭失败
     */
    @Test
    void reloadsAfterReconnectAndSharesNativeSubscription() throws Exception {
        NacosRegistryConfig config = new NacosRegistryConfig();
        config.setCheckPeriod(20);
        NamingService naming = mock(NamingService.class);
        AtomicBoolean connected = new AtomicBoolean(true);
        AtomicReference<List<Instance>> instances = new AtomicReference<>(List.of(instance(19001)));
        when(naming.getServerStatus()).thenAnswer(ignored -> connected.get() ? "UP" : "DOWN");
        when(naming.selectInstances("echo", config.getGroup(), true, false)).thenAnswer(ignored -> instances.get());
        String path = "/e4j/node/echo";
        var states = new LinkedBlockingQueue<ConnectionState>();
        var snapshots = new LinkedBlockingQueue<RegistrySnapshot>();

        try (var registry = new NacosRegistry(config, naming)) {
            registry.addConnectionStateListener(states::add);
            registry.start();
            assertEquals(ConnectionState.CONNECTED, states.poll(2, TimeUnit.SECONDS));
            Consumer<RegistrySnapshot> watch = snapshots::add;
            registry.subscribeSnapshot(path, watch);
            SubscribeListener listener = ignored -> {};
            registry.subscribe(path, listener);
            RegistrySnapshot first = snapshots.poll(2, TimeUnit.SECONDS);
            assertNotNull(first);
            assertEquals(RegistrySnapshot.Source.INITIAL, first.source());
            assertEquals(List.of(path + "/127.0.0.1:19001"), List.copyOf(first.values().keySet()));
            verify(naming, times(1)).subscribe(eq("echo"), eq(config.getGroup()), any(EventListener.class));

            connected.set(false);
            assertEquals(ConnectionState.DISCONNECTED, states.poll(2, TimeUnit.SECONDS));
            instances.set(List.of(instance(19002)));
            connected.set(true);
            assertEquals(ConnectionState.RECONNECTED, states.poll(2, TimeUnit.SECONDS));
            RegistrySnapshot recovered = snapshots.poll(2, TimeUnit.SECONDS);
            assertNotNull(recovered);
            assertEquals(RegistrySnapshot.Source.RECONNECT, recovered.source());
            assertEquals(List.of(path + "/127.0.0.1:19002"), List.copyOf(recovered.values().keySet()));

            registry.unsubscribe(path, listener);
            registry.unsubscribeSnapshot(path, watch);
            assertFalse(registry.isSubscribe(path));
            verify(naming, times(1)).unsubscribe(eq("echo"), eq(config.getGroup()), any(EventListener.class));
        }
    }

    /**
     * 生成带兼容注册元数据的健康实例。
     *
     * @param port 用于区分重连前后实例的有效端口
     * @return 就绪并允许接收请求的实例
     */
    private Instance instance(int port) {
        Instance instance = new Instance();
        instance.setIp("127.0.0.1");
        instance.setPort(port);
        instance.setEnabled(true);
        instance.setHealthy(true);
        instance.addMetadata("easy4j.rpc.value", "node");
        return instance;
    }
}
