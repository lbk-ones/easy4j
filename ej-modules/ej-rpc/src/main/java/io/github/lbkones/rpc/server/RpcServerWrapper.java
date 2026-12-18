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
package io.github.lbkones.rpc.server;

import io.github.lbkones.rpc.config.CommonConstant;
import io.github.lbkones.rpc.domain.FilterAttributes;
import io.github.lbkones.rpc.domain.RpcRequest;
import io.github.lbkones.rpc.domain.RpcResponse;
import io.github.lbkones.rpc.domain.Transport;
import io.github.lbkones.rpc.enums.ExecutorPhase;
import io.github.lbkones.rpc.enums.ExecutorSide;
import io.github.lbkones.rpc.enums.RpcResponseStatus;
import io.github.lbkones.rpc.filter.*;
import io.github.lbkones.pure.text.SP;

/**
 * 在服务端调用前后运行过滤链，统一普通契约和内置处理器的响应流程。
 *
 * @author bokun
 * @since 2.0.1
 */
public class RpcServerWrapper extends AbstractRpcWrapper {

    /**
     * 当前调用的请求和响应过滤链。
     */
    RpcFilterChain rpcFilterChain;
    /**
     * 持有请求、传输帧和最终执行业务方法的信息。
     */
    final ServerMethodInvoke serverMethodInvoke;
    /**
     * 请求进入过滤器前已确定的扩展处理器分发标志。
     */
    private final boolean handlerRequest;

    /**
     * 保留给内置 RPC 处理器的执行入口。
     */
    private final ServerHandler builtinHandler;


    /**
     * 创建普通服务端调用包装器。
     */
    public RpcServerWrapper(ServerMethodInvoke serverMethodInvoke) {
        this(serverMethodInvoke, null);
    }

    /**
     * 创建带内置处理器的服务端过滤链。
     */
    RpcServerWrapper(ServerMethodInvoke serverMethodInvoke, ServerHandler builtinHandler) {
        this.serverMethodInvoke = serverMethodInvoke;
        this.builtinHandler = builtinHandler;
        // 在执行过滤器前确定分发方式，避免附件修改后切换调用入口。
        this.handlerRequest = serverMethodInvoke.getRequest().mayBeHandler();
    }

    /**
     * 依次执行请求过滤、服务端分发及响应过滤。
     */
    public RpcResponse invoke() {
        RpcRequest request = serverMethodInvoke.getRequest();
        Transport transport = serverMethodInvoke.getTransport();
        RpcFilterContext rpcContext = new DefaultRpcFilterContext();
        rpcContext.setExecutorSide(ExecutorSide.SERVER);
        rpcContext.setExecutorPhase(ExecutorPhase.REQUEST_BEFORE);
        rpcContext.setRpcRequest(request);
        FilterAttributes filterAttributes = new FilterAttributes();
        filterAttributes.setServiceName(request.getServiceName());
        boolean generalizedInvoke = SP.TRUE.equals(request.getAttachment().get(CommonConstant.IS_GENERALIZED_INVOKE));
        filterAttributes.setGeneralizedInvoke(generalizedInvoke);
        filterAttributes.setTransport(transport);
        rpcContext.setFilterAttributes(filterAttributes);
        RpcFilterNode firstFilterNode = getFirstFilterNode(rpcContext);
        this.rpcFilterChain = RpcFilterChain.build(firstFilterNode);
        this.rpcFilterChain.invoke(rpcContext);
        if (rpcContext.isInterrupted() && rpcContext.getRpcResponse() != null) {
            // 链路中断，返回错误响应
            return rpcContext.getRpcResponse();
        }
        Throwable exception = rpcContext.getException();
        RpcResponse invoke;
        if (exception == null) {
            invoke = builtinHandler == null
                    ? new ServerMethodInvokeWrapper(serverMethodInvoke, handlerRequest).invoke()
                    : builtinHandler.handler(request, transport);
        } else {
            invoke = RpcResponse.error(RpcResponse.ERROR_MSG_ID, RpcResponseStatus.SERVER_ERROR);
            invoke.setUnknownException(exception);
        }
        // reset
        rpcContext.setRpcResponse(invoke);
        rpcContext.setExecutorPhase(ExecutorPhase.RESPONSE_BEFORE);
        rpcContext.setException(null);
        this.rpcFilterChain.reset(firstFilterNode);
        this.rpcFilterChain.invoke(rpcContext);
        return rpcContext.getRpcResponse();
    }
}
