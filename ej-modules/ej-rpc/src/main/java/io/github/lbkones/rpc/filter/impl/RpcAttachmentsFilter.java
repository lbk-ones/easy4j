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

import io.github.lbkones.rpc.config.CommonConstant;
import io.github.lbkones.rpc.domain.FilterAttributes;
import io.github.lbkones.rpc.domain.RpcRequest;
import io.github.lbkones.rpc.enums.ExecutorSide;
import io.github.lbkones.rpc.filter.Activate;
import io.github.lbkones.rpc.filter.RpcFilter;
import io.github.lbkones.rpc.filter.RpcFilterChain;
import io.github.lbkones.rpc.filter.RpcFilterContext;
import io.github.lbkones.pure.text.SP;

import java.util.Map;

/**
 * 偏后执行，主要执行附件逻辑，从上下文拿取附件赋值到请求体当中
 * ps:上下文的附件会覆盖请求体中原来的附件
 */
@Activate(group = ExecutorSide.CLIENT)
public class RpcAttachmentsFilter implements RpcFilter {
    @Override
    public void invoke(RpcFilterContext context, RpcFilterChain chain, ExecutorSide executorSide) {
        FilterAttributes filterAttributes = context.getFilterAttributes();
        if (filterAttributes != null) {
            if (filterAttributes.isGeneralizedInvoke()) {
                context.setAttachment(CommonConstant.IS_GENERALIZED_INVOKE, SP.TRUE);
            }
            if (filterAttributes.isBroadcast()) {
                context.setAttachment(CommonConstant.IS_BROAD_CAST, SP.TRUE);
            }
            if (filterAttributes.isBroadcastAsync()) {
                context.setAttachment(CommonConstant.IS_BROAD_CAST_ASYNC, SP.TRUE);
            }
        }
        Map<String, Object> attachment = context.getAttachment();
        if (attachment != null && !attachment.isEmpty()) {
            RpcRequest rpcRequest = context.getRpcRequest();
            rpcRequest.getAttachment().putAll(attachment);
        }
        chain.invoke(context);
    }

    @Override
    public Integer getPriority() {
        return Integer.MAX_VALUE;
    }
}
