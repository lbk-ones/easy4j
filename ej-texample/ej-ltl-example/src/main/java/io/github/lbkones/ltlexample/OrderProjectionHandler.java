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

import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.dbaccess.annotations.JdbcColumn;
import io.github.lbkones.dbaccess.annotations.JdbcTable;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.ltltx.LocalMessage;
import io.github.lbkones.ltltx.LocalMessageHandler;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

/**
 * 演示将消息 ID 用作投影主键，重复投递沿用已写入的投影记录。
 */
@Component
class OrderProjectionHandler implements LocalMessageHandler {
    static final String TOPIC = "order.created.v1";
    private final IDBAccess orm;

    /**
     * 接收用于更新订单投影的 ORM。
     *
     * @param orm 示例业务数据源的 Easy4j ORM
     */
    OrderProjectionHandler(IDBAccess orm) {
        this.orm = orm;
    }

    /**
     * 声明与订单生产方共享的主题。
     *
     * @return 订单创建主题
     */
    @Override
    public String topic() {
        return TOPIC;
    }

    /**
     * 按约定的事件结构读取消息，并按消息 ID 幂等写入投影。
     *
     * @param message 订单创建事件及其消息 ID
     */
    @Override
    public void handle(LocalMessage message) {
        var event = JacksonUtil.toObject(message.getContent(), ExampleOrderService.OrderCreated.class);
        var row = new Projection();
        row.setMsgId(message.getMsgId());
        row.setOrderId(event.orderId());
        row.setSku(event.sku());
        try {
            orm.save(row, Projection.class);
        } catch (DuplicateKeyException alreadyProjected) {
            /*
             * 投影表只有消息 ID 主键。唯一键冲突意味着这条消息已经产生了相同的投影。
             */
        }
    }

    /**
     * 消费者写入的订单投影，消息 ID 是唯一约束。
     */
    @JdbcTable(name = "example_order_projection")
    @lombok.Data
    public static class Projection {
        @JdbcColumn(name = "msg_id", isPrimaryKey = true)
        private String msgId;
        private String orderId;
        private String sku;
    }
}
