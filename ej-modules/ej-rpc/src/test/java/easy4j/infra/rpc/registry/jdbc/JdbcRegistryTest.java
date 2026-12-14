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
package easy4j.infra.rpc.registry.jdbc;

import easy4j.infra.rpc.registry.Event;
import easy4j.infra.base.starter.env.Easy4j;
import easy4j.infra.rpc.enums.RegisterType;
import easy4j.infra.rpc.integrated.spring.SpringIntegrated;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class JdbcRegistryTest {
    /**
     * 禁用建表时 JDBC 注册中心不应检查缺失的表或创建轮询线程，Nacos 不受影响。
     *
     * @throws Exception 关闭测试注册中心失败
     */
    @Test
    void skipsJdbcDiscoveryAndPollingWhenDisabled() throws Exception {
        var env = new MockEnvironment().withProperty("easy4j.disabled.db.autoddl", "true");
        var integration = new SpringIntegrated();
        assertEquals(RegisterType.NONE, integration.rpcRuntimeConfiguration(env).getRegisterType());
        env.setProperty("easy4j.rpc.register-type", "NACOS");
        assertEquals(RegisterType.NACOS, integration.rpcRuntimeConfiguration(env).getRegisterType());
        var jdbc = new JdbcOperate("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1@sa:");
        try (var ignored = Easy4j.useEnvironment(env); var registry = new JdbcRegistry(jdbc, 20)) {
            registry.start();
            assertFalse(registry.isConnected());
            assertNull(ReflectionTestUtils.getField(registry, "executor"));
        }
    }

    /**
     * 用空密码简写初始化独立 H2 注册库，验证多个客户端可以订阅同一注册路径。
     *
     * @throws Exception 注册、订阅或关闭测试客户端失败
     */
    @Test
    void initializesSchemaAndPublishesExactPathChanges() throws Exception {
        String url = "jdbc:h2:mem:rpc_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1@sa:";
        JdbcOperate jdbc = new JdbcOperate(url);
        try (JdbcRegistry reader = new JdbcRegistry(jdbc, 20); JdbcRegistry writer = new JdbcRegistry(jdbc, 20)) {
            reader.start();
            writer.start();
            var events = new LinkedBlockingQueue<Event>();
            String path = "/e4j/node/order_test";
            String key = path + "/127.0.0.1:9000";
            reader.subscribe(path, events::add);
            writer.put("/e4j/node/order-test/127.0.0.1:9001", "other", false);
            writer.put(key, "first", true);
            assertEquals(List.of("127.0.0.1:9000"), List.copyOf(reader.children(path)));
            assertEquals(Set.of("order_test", "order-test"), Set.copyOf(reader.children("/e4j/node")));
            assertEquals("first", reader.get(key));
            assertEvent(events, key, Event.Type.ADD, "first");

            writer.put(key, "second", true);
            assertEvent(events, key, Event.Type.UPDATE, "second");
            assertTrue(reader.exists(key));

            writer.delete(key);
            assertEvent(events, key, Event.Type.REMOVE, "second");
            assertFalse(reader.exists(key));

            writer.put(key, "temporary", true);
            writer.put(path + "/persistent", "policy", false);
            writer.close();
            assertNull(reader.get(key));
            assertEquals("policy", reader.get(path + "/persistent"));
        }
    }

    private static void assertEvent(LinkedBlockingQueue<Event> events, String key, Event.Type type, String value)
            throws InterruptedException {
        Event event = events.poll(5, TimeUnit.SECONDS);
        assertNotNull(event);
        assertEquals(key, event.path());
        assertEquals(type, event.type());
        assertEquals(value, event.data());
    }
}
