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

import easy4j.infra.rpc.config.NacosRegistryConfig;
import easy4j.infra.rpc.config.E4jRpcConfig;
import easy4j.infra.rpc.enums.RegisterType;
import easy4j.infra.rpc.registry.RegistryFactory;
import easy4j.infra.rpc.server.DefaultServerNode;
import easy4j.infra.rpc.server.RpcServer;
import java.time.Duration;

import static org.awaitility.Awaitility.await;
import easy4j.infra.rpc.registry.Event;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "EASY4J_TEST_NACOS", matches = ".+")
class NacosRegistryTest {
    @Test
    void registersDiscoversAndUpdatesInstancesAcrossClients() throws Exception {
        NacosRegistryConfig config = new NacosRegistryConfig();
        config.setServerAddr(System.getenv("EASY4J_TEST_NACOS"));
        config.setGroup("EASY4J_RPC_TEST_" + UUID.randomUUID().toString().replace("-", ""));
        // 连接状态检查远慢于断言窗口，实例变更只能由 Naming 推送驱动。
        config.setCheckPeriod(60_000);
        String path = "/e4j/node/echo";
        String key = path + "/127.0.0.1:19000";
        String policy = "/e4j/service/echo/127.0.0.1:19000";
        var events = new LinkedBlockingQueue<Event>();
        var governance = new LinkedBlockingQueue<Event>();
        try (NacosRegistry reader = new NacosRegistry(config); NacosRegistry provider = new NacosRegistry(config)) {
            reader.start();
            provider.start();
            reader.subscribe(path, events::add);
            reader.subscribe("/e4j/service/echo", governance::add);
            try {
                provider.put(key, "first", true);
                assertEvent(events, Event.Type.ADD, "first");
                assertEquals(List.of("echo"), List.copyOf(reader.children("/e4j/node")));
                assertEquals(List.of("127.0.0.1:19000"), List.copyOf(reader.children(path)));
                assertEquals("first", reader.get(key));

                provider.put(key, "second", true);
                assertEvent(events, Event.Type.UPDATE, "second");
                provider.put(policy, "weight", false);
                assertEvent(governance, Event.Type.ADD, "weight");
                assertEquals("weight", reader.get(policy));

                provider.delete(key);
                assertEvent(events, Event.Type.REMOVE, "second");
                assertFalse(reader.exists(key));
                assertEquals("weight", reader.get(policy));
            } finally {
                provider.delete(policy);
            }
        }
    }

    /**
     * 验证真实推送可以更新已缓存的空服务，无需等待缓存过期或连接状态周期。
     */
    @Test
    void publishesNewNodeIntoTheConsumerCache() throws Exception {
        E4jRpcConfig config = new E4jRpcConfig();
        config.setRegisterType(RegisterType.NACOS);
        config.getServer().setPort(0);
        config.getRegistryNacos().setServerAddr(System.getenv("EASY4J_TEST_NACOS"));
        config.getRegistryNacos().setGroup("EASY4J_RPC_TEST_" + UUID.randomUUID().toString().replace("-", ""));
        config.getRegistryNacos().setCheckPeriod(60_000);
        String service = "push-cache";
        try (RpcServer server = new RpcServer(config)) {
            RegistryFactory.get(config).start();
            assertTrue(DefaultServerNode.INSTANCE.availableNodes(service, config, "easy4j").isEmpty());
            server.export(service, Probe.class, () -> "pong");
            int port = server.bind();
            await().atMost(Duration.ofSeconds(8)).untilAsserted(() ->
                    assertEquals(List.of(port), DefaultServerNode.INSTANCE.availableNodes(service, config, "easy4j")
                            .stream().map(node -> node.getHost().getPort()).toList()));
        } finally {
            RegistryFactory.close();
        }
    }

    /**
     * 用于测试真实 Nacos 节点注册的最小服务契约。
     */
    public interface Probe {
        /**
         * 返回用于标识健康实例的固定响应。
         */
        String ping();
    }

    private static void assertEvent(LinkedBlockingQueue<Event> events, Event.Type type, String value)
            throws InterruptedException {
        Event event = events.poll(10, TimeUnit.SECONDS);
        assertNotNull(event);
        assertEquals(type, event.type());
        assertEquals(value, event.data());
    }
}
