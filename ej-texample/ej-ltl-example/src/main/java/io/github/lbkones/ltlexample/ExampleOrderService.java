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
package io.github.lbkones.ltlexample;

import io.github.lbkones.dbaccess.annotations.JdbcColumn;
import io.github.lbkones.dbaccess.annotations.JdbcTable;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.ltltx.component.LtlTransactionService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 演示订单的业务写入与本地消息发件使用同一个 JDBC 事务。
 */
@Service
public class ExampleOrderService {
    private final IDBAccess orm;
    private final LtlTransactionService messages;

    /**
     * 注入业务 JDBC 入口和事务发件服务。
     *
     * @param orm 参与当前事务的 Easy4j ORM
     * @param messages 使用同一数据源的消息服务
     */
    public ExampleOrderService(IDBAccess orm, LtlTransactionService messages) {
        this.orm = orm;
        this.messages = messages;
    }

    /**
     * 创建订单并发出事件，示例可以人为触发回滚以验证消息也被撤回。
     *
     * @param orderId 非空订单业务主键
     * @param sku 非空商品编码
     * @param rollback 是否模拟业务异常
     * @return 持久化消息的稳定 ID
     */
    @Transactional
    public String place(String orderId, String sku, boolean rollback) {
        Order order = new Order();
        order.orderId = orderId;
        order.sku = sku;
        orm.save(order, Order.class);
        String id = messages.publish(OrderProjectionHandler.TOPIC, orderId, new OrderCreated(orderId, sku));
        if (rollback) throw new IllegalStateException("演示订单回滚");
        return id;
    }

    /**
     * 在生产者和消费者之间传递的订单事件。
     *
     * @param orderId 订单业务主键
     * @param sku 商品编码
     */
    public record OrderCreated(String orderId, String sku) {
    }

    /**
     * 映射示例订单，主键由业务提供。
     */
    @JdbcTable(name = "example_order")
    @lombok.Data
    public static class Order {
        @JdbcColumn(name = "order_id", isPrimaryKey = true)
        private String orderId;
        private String sku;
    }
}
