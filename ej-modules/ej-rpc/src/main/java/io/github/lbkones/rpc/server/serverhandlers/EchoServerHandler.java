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
package io.github.lbkones.rpc.server.serverhandlers;

import io.github.lbkones.rpc.domain.RpcCallMetadata;
import io.github.lbkones.rpc.domain.RpcRequest;
import io.github.lbkones.rpc.domain.RpcResponse;
import io.github.lbkones.rpc.domain.Transport;
import io.github.lbkones.rpc.enums.RpcResponseStatus;
import io.github.lbkones.rpc.server.RpcServer;
import io.github.lbkones.rpc.server.ServerHandler;

/**
 * 校验指定服务版本的存活状态，并声明当前节点具有调用元数据能力。
 */
public final class EchoServerHandler implements ServerHandler {
    /**
     * 探活成功响应前缀，用于识别支持当前调用格式的节点。
     */
    public static final String ACK = "easy4j.echo:";

    /**
     * 需要检查的服务导出目录。
     */
    private final RpcServer server;

    /**
     * 绑定当前 RPC 服务端。
     */
    public EchoServerHandler(RpcServer server) {
        this.server = server;
    }

    /**
     * 只处理框架保留的探测请求。
     */
    @Override
    public boolean support(RpcRequest request, Transport transport) {
        return request.matchHandler(RpcCallMetadata.ECHO);
    }

    /**
     * 检查服务名和版本，探测过程不执行任何业务方法。
     */
    @Override
    public RpcResponse handler(RpcRequest request, Transport transport) {
        String service = request.getServiceName();
        if (service == null || service.isBlank()) {
            service = server.getServerConfig().getServer().getServerName();
        }
        String version = RpcCallMetadata.version(request);
        if (!server.hasService(service)) {
            return RpcResponse.error(transport.getMsgId(), RpcResponseStatus.RESOURCE_NOT_FOUND,
                    "Unknown RPC service: " + service);
        }
        if (!server.versions(service).contains(version)) {
            return RpcResponse.error(transport.getMsgId(), RpcResponseStatus.SERVICE_VERSION_NOT_FOUND,
                    "RPC service " + service + " does not export version " + version);
        }
        return RpcResponse.success(transport.getMsgId(), ACK + service + ":" + version);
    }
}
