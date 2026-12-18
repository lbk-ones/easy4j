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
package io.github.lbkones.consoleexample.app.rpc;

import io.github.lbkones.rpc.integrated.spring.annotations.RpcService;

/**
 * 订单查询示例，提供稳定成功的 Easy4j 二进制调用基线。
 */
@RpcService(serviceName = "order-demo")
public class OrderDemo implements OrderDemoApi {
    /**
     * 返回指定订单的演示状态。
     *
     * @param orderId 已生成的演示订单号
     * @return 带订单号的状态描述
     */
    @Override
    public String status(int orderId) {
        return "已确认 " + orderId;
    }
}

/**
 * 订单演示的 RPC 契约。
 */
interface OrderDemoApi {
    /**
     * 查询订单状态。
     *
     * @param orderId 已生成的演示订单号
     * @return 当前状态
     */
    String status(int orderId);
}
