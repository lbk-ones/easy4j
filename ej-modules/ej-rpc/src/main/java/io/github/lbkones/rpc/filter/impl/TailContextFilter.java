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

import io.github.lbkones.rpc.domain.RpcRequest;
import io.github.lbkones.rpc.domain.RpcResponse;
import io.github.lbkones.rpc.enums.ExecutorPhase;
import io.github.lbkones.rpc.enums.ExecutorSide;
import io.github.lbkones.rpc.enums.RpcResponseStatus;
import io.github.lbkones.rpc.filter.Activate;
import io.github.lbkones.rpc.filter.RpcFilter;
import io.github.lbkones.rpc.filter.RpcFilterChain;
import io.github.lbkones.rpc.filter.RpcFilterContext;

import static io.github.lbkones.rpc.domain.RpcResponse.ERROR_MSG_ID;

/**
 * 最后一个过滤器
 * 校验 rpcRequest是否为空，不允许为空
 */
@Activate(group = ExecutorSide.ALL)
public class TailContextFilter implements RpcFilter {
    @Override
    public void invoke(RpcFilterContext context, RpcFilterChain chain, ExecutorSide executorSide) {
        RpcRequest rpcRequest = context.getRpcRequest();
        if (rpcRequest == null) {
            context.setRpcResponse(RpcResponse.error(ERROR_MSG_ID, RpcResponseStatus.PARAM_MISSING, "rpcRequest is not null"));
            // interrupted
            context.interrupted();
        }
        // will be skip
        chain.invoke(context);
    }

    @Override
    public void onResponse(RpcFilterContext context, RpcResponse rpcResponse, ExecutorSide executorSide) {

        if (rpcResponse != null) {
            int code = rpcResponse.getCode();
            RpcResponseStatus byCode = RpcResponseStatus.getByCode(code);
            if (!byCode.isSuccess()) {

            }
        }

    }
}
