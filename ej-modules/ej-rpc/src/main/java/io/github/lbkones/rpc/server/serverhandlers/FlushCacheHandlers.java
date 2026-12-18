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

import io.github.lbkones.rpc.config.CommonConstant;
import io.github.lbkones.rpc.domain.RpcRequest;
import io.github.lbkones.rpc.domain.RpcResponse;
import io.github.lbkones.rpc.domain.Transport;
import io.github.lbkones.rpc.enums.RpcResponseStatus;
import io.github.lbkones.registry.RegisterInfoType;
import io.github.lbkones.rpc.integrated.IntegratedFactory;
import io.github.lbkones.registry.ServiceManagement;
import io.github.lbkones.rpc.server.ServerHandler;
import io.github.lbkones.rpc.utils.Host;
import lombok.extern.slf4j.Slf4j;

/**
 * 刷新缓存
 *
 * @since 2.0.1
 */
@Slf4j
public class FlushCacheHandlers implements ServerHandler {

    @Override
    public boolean support(RpcRequest request, Transport transport) {
        return request.matchHandler(CommonConstant.SERVER_FLUSH_CACHE);
    }

    @Override
    public RpcResponse handler(RpcRequest request, Transport transport) {
        try {
            ServiceManagement parametersIndex = request.takeParameterByIndex(0, ServiceManagement.class);
            if (parametersIndex != null) {
                String host = parametersIndex.getHost();
                int port = parametersIndex.getPort();
                String key = RegisterInfoType.SERVICE.wrap(parametersIndex.getServiceName(), new Host(host, port));
                IntegratedFactory.getServiceControl().setCache(key, parametersIndex);
            }
            return RpcResponse.success(transport.getMsgId());
        } catch (Exception e) {
            log.error("server side flush cache handler appear error ", e);
            return RpcResponse.error(transport.getMsgId(), RpcResponseStatus.BUSINESS_ERROR, "cache flush error!" + e.getMessage());
        }

    }
}
