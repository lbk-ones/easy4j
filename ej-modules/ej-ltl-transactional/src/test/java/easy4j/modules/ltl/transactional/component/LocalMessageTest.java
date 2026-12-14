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
package easy4j.modules.ltl.transactional.component;

import easy4j.infra.base.properties.LtlProperties;
import easy4j.infra.base.starter.env.Easy4j;
import easy4j.infra.dbaccess.OrmInternal;
import org.springframework.mock.env.MockEnvironment;
import easy4j.infra.common.exception.EasyException;
import easy4j.infra.dbaccess.annotations.JdbcColumn;
import easy4j.infra.dbaccess.annotations.JdbcTable;
import easy4j.infra.dbaccess.orm.IDBAccess;
import easy4j.infra.dbaccess.orm.OrmFactory;
import easy4j.modules.ltl.transactional.LocalMessage;
import easy4j.modules.ltl.transactional.LocalMessageHandler;
import easy4j.modules.ltl.transactional.Config;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import javax.sql.DataSource;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static easy4j.modules.ltl.transactional.LocalMessage.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * 使用真实数据库及 Easy4j ORM 验证本地消息的入队、重试、并行领取和过期接管。
 */
class LocalMessageTest {
    private EmbeddedDatabase database;
    private IDBAccess orm;
    private TransactionTemplate transactions;
    private LtlProperties settings;
    private AtomicLong time;

    /**
     * 为每个用例创建独立数据库和可控制的毫秒时钟。
     */
    @BeforeEach
    void createDatabase() {
        database = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2).generateUniqueName(true).build();
        orm = OrmFactory.getInternal(database, config -> config.setInTransaction(true));
        transactions = new TransactionTemplate(new DataSourceTransactionManager(database));
        settings = new LtlProperties();
        settings.setRetryDelay(Duration.ofMillis(100));
        settings.setMaxRetryDelay(Duration.ofMillis(300));
        settings.setLeaseDuration(Duration.ofSeconds(1));
        time = new AtomicLong(1_700_000_000_000L);
    }

    /**
     * 关闭各用例独占的内存库。
     */
    @AfterEach
    void closeDatabase() {
        database.shutdown();
    }

    /**
     * 部署方预先建表后仍禁止自动轮询，显式启动生命周期也不能绕过全局配置。
     * 仅关闭模块建表时仍可在已部署的表上正常启动投递器。
     *
     * @throws Exception 初始化内存库的消息表失败
     */
    @Test
    void globalSwitchControlsPollingIndependentlyOfSchemaInitialization() throws Exception {
        var env = new MockEnvironment().withProperty("easy4j.disabled.db.autoddl", "true");
        try (var ignored = Easy4j.useEnvironment(env)) {
            var service = new LtlTransactionService(database, settings, true);
            assertThrows(IllegalStateException.class, service::afterPropertiesSet);
        }
        LocalMessageSchema.initialize(database, orm, true);
        var runner = new ApplicationContextRunner()
                .withUserConfiguration(Config.class)
                .withBean(DataSource.class, () -> database)
                .withPropertyValues("easy4j.ltl.enable=true", "easy4j.ltl.initialize-schema=false");
        runner.withPropertyValues("easy4j.disabled.db.autoddl=true").run(context -> {
            var dispatcher = context.getBean(LocalMessageDispatcher.class);
            assertFalse(dispatcher.isAutoStartup());
            dispatcher.start();
            assertFalse(dispatcher.isRunning());
            assertEquals(0, dispatcher.dispatchOnce());
        });
        runner.run(context -> assertTrue(context.getBean(LocalMessageDispatcher.class).isRunning()));
    }

    /**
     * 迁移前只为启用且允许建表的消息模块执行方言脚本，正常启动时应能复用其表和索引。
     *
     * @throws Exception 本地消息结构校验失败
     */
    @Test
    void preparesMessageTableOnlyWhenRequested() throws Exception {
        var env = new MockEnvironment().withProperty("easy4j.ltl.enable", "true")
                .withProperty("easy4j.ltl.initialize-schema", "false");
        try (var ignored = Easy4j.useEnvironment(env)) {
            OrmInternal.exeAll(database);
            String query = "select table_name from information_schema.tables where table_name = 'SYS_LOCAL_MESSAGE'";
            assertTrue(orm.queryMapListBySql(query, false).isEmpty());
            env.setProperty("easy4j.ltl.initialize-schema", "true");
            OrmInternal.exeAll(database);
            assertEquals(1, orm.queryMapListBySql(query, false).size());
            LocalMessageSchema.initialize(database, orm, false);
        }
    }

    /**
     * 业务与消息共用提交和回滚。没有事务或使用其他数据源的事务时拒绝发布。
     *
     * @throws Exception 初始化数据源或查询消息失败
     */
    @Test
    void publishesInTheBusinessTransactionAndRollsBackTogether() throws Exception {
        var service = service();
        orm.runScript(null, "create table ltl_test_order (id integer primary key)", null, true);
        assertThrows(IllegalStateException.class, () -> service.publish("orders", "a", Map.of()));

        String rolledBack = transactions.execute(status -> {
            saveOrder(1);
            String id = service.publish("orders", "1", Map.of("id", 1));
            status.setRollbackOnly();
            return id;
        });
        assertNull(service.findById(rolledBack));
        assertNull(orm.queryByPrimaryKey(1, TestOrder.class));

        String committed = transactions.execute(status -> {
            saveOrder(2);
            String id = service.publish("orders", "2", Map.of("id", 2));
            assertEquals(PENDING, service.findById(id).getStatus());
            assertTrue(service.candidates().isEmpty());
            return id;
        });
        assertNotNull(orm.queryByPrimaryKey(2, TestOrder.class));
        assertEquals(PENDING, service.findById(committed).getStatus());
        EmbeddedDatabase other = new EmbeddedDatabaseBuilder()
                .setType(EmbeddedDatabaseType.H2).generateUniqueName(true).build();
        try {
            var otherTransaction = new TransactionTemplate(new DataSourceTransactionManager(other));
            otherTransaction.executeWithoutResult(status ->
                    assertThrows(IllegalStateException.class, () -> service.publish("orders", "3", null)));
        } finally {
            other.shutdown();
        }
    }

    /**
     * 验证重试等待时间、上限、死信、人工恢复和成功记录清理。
     *
     * @throws Exception 初始化或读取数据库失败
     */
    @Test
    void retriesWithCappedBackoffAndRequeuesDeadMessages() throws Exception {
        settings.setMaxRetries(3);
        var service = service();
        var delivered = new AtomicInteger();
        var dispatcher = new LocalMessageDispatcher(service, settings, List.of(handler(message -> {
            if (delivered.incrementAndGet() <= 4) throw new IllegalStateException("暂不可用");
        })));
        String id = publish(service);
        assertEquals(1, dispatcher.dispatchOnce());
        assertEquals(time.get() + 100, service.findById(id).getNextAttemptAt());
        time.addAndGet(99);
        assertEquals(0, dispatcher.dispatchOnce());
        time.incrementAndGet();
        assertEquals(1, dispatcher.dispatchOnce());
        assertEquals(time.get() + 200, service.findById(id).getNextAttemptAt());
        time.addAndGet(200);
        assertEquals(1, dispatcher.dispatchOnce());
        assertEquals(time.get() + 300, service.findById(id).getNextAttemptAt());
        time.addAndGet(300);
        assertEquals(1, dispatcher.dispatchOnce());
        assertEquals(DEAD, service.findDead(1).get(0).getStatus());
        assertEquals(4, service.findById(id).getDeliveryAttempts());
        assertTrue(service.findById(id).getErrorMessage().contains("暂不可用"));
        assertThrows(EasyException.class, () -> service.retryDead(null));
        assertEquals(DEAD, service.findById(id).getStatus());
        assertTrue(service.retryDead(id));
        assertFalse(service.retryDead(id));

        assertEquals(1, dispatcher.dispatchOnce());
        assertEquals(SENT, service.findById(id).getStatus());
        assertEquals(1, service.findById(id).getDeliveryAttempts());
        assertEquals(0, service.purgeSentBefore(Instant.ofEpochMilli(time.get()), 1));
        assertEquals(1, service.purgeSentBefore(Instant.ofEpochMilli(time.get()).plusNanos(1), 1));
        assertNull(service.findById(id));
    }

    /**
     * 模拟节点领取后退出和旧节点迟到的回执，验证令牌围栏及最后一次租约的过期处理。
     *
     * @throws Exception 初始化或读取数据库失败
     */
    @Test
    void recoversExpiredClaimsAndRejectsStaleCompletion() throws Exception {
        settings.setMaxRetries(1);
        var first = service();
        var second = service();
        String id = publish(first);
        assertNotNull(first.claim(id, "old"));
        assertNull(second.claim(id, "second"));
        time.addAndGet(settings.getLeaseDuration().toMillis());
        LocalMessage reclaimed = second.claim(id, "second");
        assertNotNull(reclaimed);
        assertEquals(2, reclaimed.getDeliveryAttempts());
        assertFalse(first.complete(id, "old", 1, 1, null));
        assertTrue(second.complete(id, "second", 2, 1, null));
        assertEquals(SENT, first.findById(id).getStatus());

        String abandoned = publish(first);
        assertNotNull(first.claim(abandoned, "expired-1"));
        time.addAndGet(settings.getLeaseDuration().toMillis());
        assertNotNull(second.claim(abandoned, "expired-2"));
        time.addAndGet(settings.getLeaseDuration().toMillis());
        assertNull(first.claim(abandoned, "exhausted"));
        assertEquals(DEAD, first.findById(abandoned).getStatus());
    }

    /**
     * 两个投递器共用数据库时，仍处于有效租期的记录只有一个处理器执行。
     *
     * @throws Exception 查询、初始化或线程同步失败
     */
    @Test
    void dispatchersCompeteThroughTheDatabase() throws Exception {
        var first = service();
        var second = service();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var calls = new AtomicInteger();
        var handler = handler(message -> {
            calls.incrementAndGet();
            entered.countDown();
            if (!release.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("等待超时");
        });
        var firstWorker = new LocalMessageDispatcher(first, settings, List.of(handler));
        var secondWorker = new LocalMessageDispatcher(second, settings, List.of(handler));
        String id = publish(first);
        var executor = Easy4jThreads.newSingleThreadExecutor("ltl-race-test-", true);
        try {
            var result = executor.submit(firstWorker::dispatchOnce);
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            assertEquals(0, secondWorker.dispatchOnce());
            release.countDown();
            assertEquals(1, result.get(5, TimeUnit.SECONDS));
            assertEquals(1, calls.get());
            assertEquals(SENT, first.findById(id).getStatus());
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    /**
     * 禁用自动 DDL 时要求管理员提前安装表。开启自动初始化后只领取到本轮配置允许的条数。
     *
     * @throws Exception 建表或读取数据失败
     */
    @Test
    void supportsManualSchemaAndBoundsEachPoll() throws Exception {
        settings.setBatchSize(1);
        var externallyManaged = new LtlTransactionService(database, settings, false, time::get);
        assertThrows(IllegalStateException.class, externallyManaged::afterPropertiesSet);
        service();
        externallyManaged.afterPropertiesSet();
        String first = publish(externallyManaged);
        time.incrementAndGet();
        String second = publish(externallyManaged);
        var ids = new java.util.ArrayList<String>();
        var dispatcher = new LocalMessageDispatcher(externallyManaged, settings,
                List.of(handler(message -> ids.add(message.getMsgId()))));
        assertEquals(1, dispatcher.dispatchOnce());
        assertEquals(List.of(first), ids);
        assertEquals(1, dispatcher.dispatchOnce());
        assertEquals(List.of(first, second), ids);
    }

    /**
     * 通过测试 ORM 写入一条用于断言回滚的业务记录。
     *
     * @param id 订单主键
     */
    private void saveOrder(int id) {
        var order = new TestOrder();
        order.setId(id);
        orm.save(order, TestOrder.class);
    }

    /**
     * 映射事务测试所用的业务表。
     */
    @JdbcTable(name = "ltl_test_order")
    @lombok.Data
    static class TestOrder {
        @JdbcColumn(isPrimaryKey = true)
        private Integer id;
    }

    /**
     * 使用独立服务对象模拟不同实例，并验证重复初始化可以正常完成。
     *
     * @return 当前用例所用的消息服务
     * @throws Exception 无法验证或初始化模式
     */
    private LtlTransactionService service() throws Exception {
        var result = new LtlTransactionService(database, settings, true, time::get);
        result.afterPropertiesSet();
        return result;
    }

    /**
     * 使用同一业务事务管理器发布一条订单事件。
     *
     * @param service 待使用的消息服务
     * @return 消息 ID
     */
    private String publish(LtlTransactionService service) {
        return transactions.execute(status -> service.publish("orders", "order", Map.of("id", 1)));
    }

    /**
     * 将测试逻辑包装为订单主题的应用处理器。
     *
     * @param delivery 测试中实际执行的处理逻辑
     * @return 订单主题处理器
     */
    private LocalMessageHandler handler(Delivery delivery) {
        return new LocalMessageHandler() {
            /**
             * 返回测试用订单主题。
             *
             * @return 订单主题
             */
            @Override
            public String topic() {
                return "orders";
            }

            /**
             * 调用当前用例提供的业务逻辑。
             *
             * @param message 待验证的消息
             * @throws Exception 模拟或遇到的处理失败
             */
            @Override
            public void handle(LocalMessage message) throws Exception {
                delivery.handle(message);
            }
        };
    }

    /**
     * 允许测试处理器模拟受检异常和阻塞。
     */
    @FunctionalInterface
    private interface Delivery {
        /**
         * 运行当前测试的消息处理逻辑。
         *
         * @param message 当前投递的消息
         * @throws Exception 模拟或遇到的处理失败
         */
        void handle(LocalMessage message) throws Exception;
    }
}
