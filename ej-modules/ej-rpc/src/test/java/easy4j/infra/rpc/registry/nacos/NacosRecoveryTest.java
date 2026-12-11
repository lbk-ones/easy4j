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
package easy4j.infra.rpc.registry.nacos;

import com.alibaba.nacos.api.naming.NamingService;
import com.alibaba.nacos.api.naming.listener.EventListener;
import com.alibaba.nacos.api.naming.pojo.Instance;
import easy4j.infra.rpc.config.NacosRegistryConfig;
import easy4j.infra.rpc.registry.ConnectionState;
import easy4j.infra.rpc.registry.RegistrySnapshot;
import easy4j.infra.rpc.registry.SubscribeListener;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 验证 Nacos 断线补拉及原生订阅生命周期。
 */
class NacosRecoveryTest {
    /**
     * 模拟断线期间节点变化，恢复连接后消费者重新获得完整快照。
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
     * 生成带有效 RPC 元数据的健康实例。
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
