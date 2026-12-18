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

import io.github.lbkones.registry.Event;
import io.github.lbkones.registry.RegisterType;
import io.github.lbkones.registry.RegistryConfig;
import io.github.lbkones.registry.RegistryFactory;
import io.github.lbkones.registry.RegistryNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * 使用显式提供的真实 Naming 地址和随机业务组验证注册中心。
 * 两个客户端独立持有连接，测试结束时注销持久策略并释放订阅和连接。
 */
@EnabledIfEnvironmentVariable(named = "EASY4J_TEST_NACOS", matches = ".+")
class NacosRegistryTest {
    /**
     * 在真实 Naming 服务上验证中心能按名称发现 Worker，持久策略可停发、恢复，
     * 客户端退出后及时注销临时实例。用例独享随机分组，退出前清理停发标记。
     */
    @Test
    void discoversWorkerAndUpdatesPolicy() {
        RegistryConfig config = new RegistryConfig();
        config.setRegisterType(RegisterType.NACOS);
        config.getRegistryNacos().setServerAddr(System.getenv("EASY4J_TEST_NACOS"));
        config.getRegistryNacos().setGroup("EASY4J_JOB_TEST_" + UUID.randomUUID().toString().replace("-", ""));
        try (var center = RegistryFactory.createNodeRegistry(config, null, "jobs", 60000)) {
            center.start();
            try (var worker = RegistryFactory.createNodeRegistry(config, null, "jobs", 60000)) {
                worker.start();
                worker.heartbeat(new RegistryNode("node-1", "127.0.0.1", 19001,
                        Set.of("daily"), Map.of("active", "1")));
                await().until(() -> center.discover("daily").size() == 1);
                try {
                    center.setEnabled("node-1", false);
                    await().until(() -> center.nodes().stream().anyMatch(node -> !node.isEnabled()));
                    assertEquals(List.of(), center.discover("daily"));
                } finally {
                    center.setEnabled("node-1", true);
                }
                await().until(() -> center.discover("daily").size() == 1);
            }
            await().until(() -> center.nodes().isEmpty());
        }
    }

    /**
     * 验证跨客户端的临时节点、持久策略和变更推送，以及注销操作之间的隔离。
     *
     * @throws Exception 连接、事件等待或关闭客户端失败
     */
    @Test
    void registersDiscoversAndUpdatesInstancesAcrossClients() throws Exception {
        NacosRegistryConfig config = new NacosRegistryConfig();
        config.setServerAddr(System.getenv("EASY4J_TEST_NACOS"));
        config.setGroup("EASY4J_RPC_TEST_" + UUID.randomUUID().toString().replace("-", ""));
        /*
         * 连接状态检查远慢于断言窗口，实例变更只能由 Naming 推送驱动。
         */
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
     * 在限定时间内校验下一条变更通知，防止事件丢失时阻塞整个测试。
     *
     * @param events 供本次断言消费的事件队列
     * @param type 期望的变更类型
     * @param value 期望的注册值，删除时为原注册值
     * @throws InterruptedException 等待通知时被中断
     */
    private static void assertEvent(LinkedBlockingQueue<Event> events, Event.Type type, String value)
            throws InterruptedException {
        Event event = events.poll(10, TimeUnit.SECONDS);
        assertNotNull(event);
        assertEquals(type, event.type());
        assertEquals(value, event.data());
    }
}
