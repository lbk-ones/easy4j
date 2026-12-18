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

import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.ltltx.LocalMessage;
import io.github.lbkones.ltltx.component.LtlTransactionService;
import io.github.lbkones.pure.core.Assert;
import io.github.lbkones.pure.time.SystemClock;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.util.concurrent.TimeUnit;

/**
 * 运行基于 H2 的最小订单发件演示，等待后台投递后验证提交和回滚结果。
 */
@Slf4j
@SpringBootApplication
public class LtlExampleApplication {
    /**
     * 启动示例、执行一笔正常订单和一笔模拟回滚的订单，然后关闭容器及后台轮询。
     *
     * @param args Spring Boot 启动参数
     * @throws Exception 读取消息或等待投递失败
     */
    public static void main(String[] args) throws Exception {
        try (var app = SpringApplication.run(LtlExampleApplication.class, args)) {
            var orders = app.getBean(ExampleOrderService.class);
            var messages = app.getBean(LtlTransactionService.class);
            var orm = app.getBean(IDBAccess.class);
            String id = orders.place("order-1001", "sku-42", false);
            try {
                orders.place("order-rollback", "sku-43", true);
                throw new AssertionError("预期业务事务回滚");
            } catch (IllegalStateException failure) {
                if (!"演示订单回滚".equals(failure.getMessage())) throw failure;
            }

            long deadline = SystemClock.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (SystemClock.nanoTime() < deadline && !LocalMessage.SENT.equals(messages.findById(id).getStatus())) {
                TimeUnit.MILLISECONDS.sleep(50);
            }
            Assert.state(LocalMessage.SENT.equals(messages.findById(id).getStatus()), "后台投递未在预期时间内完成");
            /*
             * 使用同一消息再次进入处理器，验证唯一键冲突按一次已经完成的消费处理。
             */
            app.getBean(OrderProjectionHandler.class).handle(messages.findById(id));
            Assert.state(orm.queryByPrimaryKey(id, OrderProjectionHandler.Projection.class) != null,
                    "成功订单的投影未写入");
            Assert.state(orm.queryByPrimaryKey("order-rollback", ExampleOrderService.Order.class) == null,
                    "模拟回滚的订单仍然存在");
            Assert.state(orm.queryOne("select * from sys_local_message where business_key = ?",
                    LocalMessage.class, "order-rollback") == null, "模拟回滚的订单消息仍然存在");
            log.info("订单消息已投递，提交订单 order-1001，消息 ID {}，回滚订单未留存", id);
        }
    }
}
