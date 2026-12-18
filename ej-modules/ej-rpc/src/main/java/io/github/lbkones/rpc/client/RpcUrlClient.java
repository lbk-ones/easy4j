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

import io.github.lbkones.rpc.domain.FilterAttributes;
import io.github.lbkones.rpc.domain.RpcCallMetadata;
import io.github.lbkones.rpc.domain.RpcRequest;
import io.github.lbkones.rpc.domain.RpcResponse;
import io.github.lbkones.rpc.integrated.IntegratedFactory;

/**
 * 使用同一 RPC URL 格式创建代理、发起泛化调用或探测服务。
 */
public final class RpcUrlClient {
    private RpcUrlClient() {
    }

    /**
     * 创建指定接口的类型化代理。
     */
    public static <T> T createProxy(Class<T> api, String url) {
        return RpcProxyFactory.getProxy(api, attributes(url));
    }

    /**
     * 根据 URL 调用指定的接口方法，保留完整响应。
     */
    public static RpcResponse invoke(String url, RpcRequest request) {
        FilterAttributes attributes = attributes(url);
        RpcClient client = RpcUrl.INJVM.equals(attributes.getRpcUrl().protocol()) ? null : RpcClientFactory.getClient();
        return new RpcClientWrapper(client).sendRequestSync(request, attributes);
    }

    /**
     * 探测 URL 指定的服务和版本，返回远端的结构化结果。
     */
    public static RpcResponse echo(String url) {
        RpcRequest request = new RpcRequest();
        request.serverHandler(RpcCallMetadata.ECHO);
        return invoke(url, request);
    }

    /**
     * 解析并共享代理和调用工具使用的路由参数。
     */
    private static FilterAttributes attributes(String text) {
        RpcUrl url = RpcUrl.parse(text, IntegratedFactory.getConfig().getClient().getProtocol());
        return new FilterAttributes().setRpcUrl(url).setUrl(url.toString()).setServiceName(url.service())
                .setTimeOut(url.timeoutMillis()).setInvokeRetryMaxCount(url.retryMaxCount())
                .setBroadcast(url.broadcast()).setBroadcastAsync(url.broadcastAsync());
    }
}
