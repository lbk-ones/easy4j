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
package io.github.lbkones.rpc.client;

import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.rpc.domain.FilterAttributes;
import io.github.lbkones.rpc.domain.RpcCallMetadata;
import io.github.lbkones.rpc.domain.RpcRequest;
import io.github.lbkones.rpc.domain.RpcResponse;
import io.github.lbkones.rpc.enums.ExecutorPhase;
import io.github.lbkones.rpc.enums.ExecutorSide;
import io.github.lbkones.rpc.enums.RpcResponseStatus;
import io.github.lbkones.rpc.exception.RpcException;
import io.github.lbkones.rpc.filter.*;
import io.github.lbkones.rpc.monitor.RpcObserver;
import io.github.lbkones.rpc.utils.Host;

/**
 * 在实际发送前后执行客户端过滤器。请求阶段完成后再解析目标地址，使过滤器补全的服务名也能用于查询直连配置。
 */
public class RpcClientWrapper extends AbstractRpcWrapper {
    /**
     * 远程调用客户端，本地路由无需初始化网络客户端。
     */
    private final RpcClient rpcClient;

    /**
     * 创建负责过滤和路由的客户端包装器。
     */
    public RpcClientWrapper(RpcClient rpcClient) {
        this.rpcClient = rpcClient;
    }

    /**
     * 按引用属性执行请求和响应过滤链。
     */
    public RpcResponse sendRequestSync(RpcRequest rpcRequest, FilterAttributes filterAttributes) {
        return sendRequestSync(rpcRequest, null, filterAttributes);
    }

    /**
     * 执行过滤链并优先使用调用方指定的网络地址。
     */
    public RpcResponse sendRequestSync(RpcRequest rpcRequest, Host host, FilterAttributes filterAttributes) {
        RpcFilterContext context = new DefaultRpcFilterContext();
        context.setExecutorSide(ExecutorSide.CLIENT);
        context.setExecutorPhase(ExecutorPhase.REQUEST_BEFORE);
        context.setRpcRequest(rpcRequest);
        context.setFilterAttributes(filterAttributes);
        RpcFilterNode firstFilterNode = getFirstFilterNode(context);
        RpcFilterChain chain = RpcFilterChain.build(firstFilterNode);
        chain.invoke(context);
        if (context.isInterrupted() && context.getRpcResponse() != null) {
            return context.getRpcResponse();
        }
        RpcResponse response;
        try {
            if (context.getException() != null) {
                throw new RpcException(context.getException());
            }
            RpcRequest request = context.getRpcRequest();
            RpcUrl url = resolveUrl(request, filterAttributes, host);
            if (url != null && url.service() != null && !url.service().isBlank()) {
                request.setServiceName(url.service());
            }
            RpcCallMetadata.apply(request, url == null ? RpcCallMetadata.version(request) : url.version(),
                    url == null ? RpcCallMetadata.serialization(request) : url.serialization());
            if (url != null && RpcUrl.INJVM.equals(url.protocol())) {
                var local = filterAttributes == null ? null : filterAttributes.getLocalServer();
                if (local == null) {
                    local = RpcClientFactory.getLocalServer();
                }
                if (local == null) {
                    throw new RpcException("No local RPC server for " + url);
                }
                var target = local;
                response = RpcObserver.measure(target.getServerConfig().getObserver(), request, request.getServiceName(),
                        null, RpcObserver.Kind.LOCAL_CLIENT, () -> target.invokeLocal(request));
            } else {
                Host target = host != null ? host : url == null ? null : url.host();
                response = target == null && rpcClient.sendRequestBroadCast(request, filterAttributes, url)
                        ? RpcResponse.success(RpcResponse.ERROR_MSG_ID)
                        : rpcClient.sendRequestSync(request, target, filterAttributes, url);
            }
        } catch (RuntimeException e) {
            response = RpcResponse.error(RpcResponse.ERROR_MSG_ID, RpcResponseStatus.CLIENT_ERROR, e)
                    .setUnknownException(e);
        }
        if (response.getCode() == RpcResponseStatus.SERVICE_VERSION_NOT_FOUND.getCode()
                || response.getCode() == RpcResponseStatus.UNSUPPORTED_SERIALIZATION.getCode()) {
            RpcRequest request = context.getRpcRequest();
            response.setMessage(response.getMessage() + " [service=" + request.getServiceName()
                    + ", version=" + RpcCallMetadata.version(request) + ", serialization="
                    + RpcCallMetadata.serialization(request) + "]");
        }
        context.setRpcResponse(response);
        context.setExecutorPhase(ExecutorPhase.RESPONSE_BEFORE);
        context.setException(null);
        chain.reset(firstFilterNode);
        chain.invoke(context);
        return context.getRpcResponse();
    }

    /**
     * 使用启动阶段生成的 URL，兼容程序化调用中的引用配置。
     *
     * @param request 过滤链处理后的请求
     * @param attributes 调用者传入的引用和广播选项，可为空
     * @param explicitHost 直接指定的目标，非空时不再补充配置地址
     * @return 引用解析结果，无明确地址时返回 null
     */
    private RpcUrl resolveUrl(RpcRequest request, FilterAttributes attributes, Host explicitHost) {
        if (attributes != null && attributes.getRpcUrl() != null) {
            return attributes.getRpcUrl();
        }
        String url = attributes == null ? null : attributes.getUrl();
        if (explicitHost == null && StrUtil.isBlank(url) && StrUtil.isNotBlank(request.getServiceName())) {
            url = rpcClient.getRpcConfig().referenceUrl(
                    request.getServiceName(), attributes == null || !attributes.isBroadcast());
        }
        return StrUtil.isBlank(url) ? null : RpcUrl.parse(url, rpcClient.getRpcConfig().getClient().getProtocol());
    }
}
