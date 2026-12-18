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
package io.github.lbkones.registry.jdbc;

import io.github.lbkones.registry.Event;
import io.github.lbkones.base.starter.env.Easy4j;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 通过 独立 JDBC 入口验证共享存储的兼容行为，独立 H2 数据库互相隔离。
 * 每个测试自行释放轮询客户端。
 */
class JdbcRegistryTest {

    /**
     * 自定义集成可接管连接生命周期。建表必须借用并归还同一管理器的连接，
     * 后续启动发现表已存在时不应再次申请建表连接。
     *
     * @throws Exception 关闭注册客户端失败
     */
    @Test
    void reusesRpcConnectionLifecycleForSchemaCreation() throws Exception {
        AtomicInteger borrowed = new AtomicInteger();
        AtomicInteger returned = new AtomicInteger();
        JdbcOperate jdbc = new JdbcOperate("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1@sa:") {
            /**
             * 标记经连接适配器借出的连接。
             *
             * @return 正常的 H2 建表连接
             */
            @Override
            public Connection getConnection() {
                borrowed.incrementAndGet();
                return super.getConnection();
            }

            /**
             * 验证正常建表后集成层仍能接管归还操作。
             *
             * @param connection 建表时取得的非空连接
             */
            @Override
            public void releaseConnection(Connection connection) {
                super.releaseConnection(connection);
                returned.incrementAndGet();
            }
        };
        try (var registry = new JdbcRegistry(jdbc, 1000)) {
            registry.start();
            registry.start();
            assertTrue(registry.isConnected());
            assertEquals(1, borrowed.get());
            assertEquals(1, returned.get());
        }
    }

    /**
     * 禁用建表时 JDBC 注册中心不应检查缺失的表或创建轮询线程。
     *
     * @throws Exception 关闭测试注册中心失败
     */
    @Test
    void skipsJdbcDiscoveryAndPollingWhenDisabled() throws Exception {
        var env = new MockEnvironment().withProperty("easy4j.disabled.db.autoddl", "true");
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

    /**
     * 在有限时间内读取订阅事件，核对路径、操作类型和内容。
     *
     * @param events 接收轮询回调的队列
     * @param key 预期的完整路径
     * @param type 预期的变更类型
     * @param value 预期的节点内容
     * @throws InterruptedException 等待事件时被中断
     */
    private static void assertEvent(LinkedBlockingQueue<Event> events, String key, Event.Type type, String value)
            throws InterruptedException {
        Event event = events.poll(5, TimeUnit.SECONDS);
        assertNotNull(event);
        assertEquals(key, event.path());
        assertEquals(type, event.type());
        assertEquals(value, event.data());
    }
}
