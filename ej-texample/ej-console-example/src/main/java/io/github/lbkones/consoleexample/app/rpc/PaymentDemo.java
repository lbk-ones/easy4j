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
 * 支付 RPC 示例，提供混合成功和失败的 HTTP 调用序列。
 */
@RpcService(serviceName = "payment-demo")
public class PaymentDemo implements PaymentDemoApi {
    /**
     * 模拟支付状态查询，周期性产生服务端调用异常。
     *
     * @param sequence 本次演示交易号
     * @return 演示支付状态
     * @throws IllegalStateException 演示拒绝条件命中
     */
    @Override
    public String check(int sequence) {
        if (sequence % 7 == 0) {
            throw new IllegalStateException("演示支付未通过审核");
        }
        return "已支付";
    }
}

/**
 * 支付演示的 RPC 契约。
 */
interface PaymentDemoApi {
    /**
     * 查询演示支付状态。
     *
     * @param sequence 演示交易号
     * @return 当前支付状态
     */
    String check(int sequence);
}
