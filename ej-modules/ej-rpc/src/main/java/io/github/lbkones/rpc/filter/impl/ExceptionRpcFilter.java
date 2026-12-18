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
package io.github.lbkones.rpc.filter.impl;

import io.github.lbkones.rpc.domain.RpcResponse;
import io.github.lbkones.rpc.enums.ExecutorSide;
import io.github.lbkones.rpc.enums.RpcResponseStatus;
import io.github.lbkones.rpc.exception.RpcException;
import io.github.lbkones.rpc.filter.Activate;
import io.github.lbkones.rpc.filter.RpcFilter;
import io.github.lbkones.rpc.filter.RpcFilterChain;
import io.github.lbkones.rpc.filter.RpcFilterContext;

/**
 * 只处理客户端的异常，因为服务端异常自己处理完会发送会客户端
 * 如果过滤链被提前中断那么这里就不会被回调
 */
@Activate(group = ExecutorSide.CLIENT)
public class ExceptionRpcFilter implements RpcFilter {

    @Override
    public void invoke(RpcFilterContext context, RpcFilterChain chain, ExecutorSide executorSide) {
        chain.invoke(context);
    }

    /**
     * 调用结果如果错误
     * 几种错误:
     * 1、RpcFilter出现的异常
     * 2、RpcFilter执行完之后调用时的异常
     * 3、rpc客户端调用返回的服务端异常
     * 先处理前面的两种错误，然后再处理第三种错误
     *
     * @param context      上下问
     * @param rpcResponse  返回结果 可能为null
     * @param executorSide 执行端
     */
    @Override
    public void onResponse(RpcFilterContext context, RpcResponse rpcResponse, ExecutorSide executorSide) {
        if (rpcResponse != null) {
            Throwable unknownException = rpcResponse.getUnknownException();
            if (unknownException instanceof RpcException) {
                throw (RpcException) unknownException;
            }
            if (unknownException != null) {
                throw new RpcException(unknownException);
            }
            int code = rpcResponse.getCode();
            RpcResponseStatus byCode = RpcResponseStatus.getByCode(code);
            if (!byCode.isSuccess()) {
                throw new RpcException(rpcResponse.getMessage()).setMsgId(rpcResponse.getMsgId());
            }
        }
    }

    @Override
    public Integer getPriority() {
        return Integer.MAX_VALUE;
    }
}
