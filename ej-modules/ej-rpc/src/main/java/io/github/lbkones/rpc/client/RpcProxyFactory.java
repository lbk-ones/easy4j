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
import io.github.lbkones.rpc.domain.RpcRequest;
import io.github.lbkones.rpc.domain.RpcResponse;
import io.github.lbkones.rpc.serializable.SerializableFactory;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/**
 * 将 Java 接口方法转换为 RPC 请求。代理为每次调用单独创建过滤器属性，避免并发调用覆盖方法和参数。
 * JSON 响应按接口声明的泛型返回类型转换；泛化调用返回完整的 RPC 响应。
 */
public class RpcProxyFactory {
    /**
     * 为指定契约创建多线程安全的 RPC 动态代理。
     */
    public static <T> T getProxy(Class<T> api, FilterAttributes defaults) {
        Object proxy = Proxy.newProxyInstance(api.getClassLoader(), new Class<?>[]{api}, (instance, method, args) -> {
            if (method.getDeclaringClass() == Object.class) {
                return objectMethod(api, instance, method, args);
            }
            FilterAttributes attributes = new FilterAttributes()
                    .setServiceName(defaults.getServiceName())
                    .setUrl(defaults.getUrl())
                    .setRpcUrl(defaults.getRpcUrl())
                    .setLocalServer(defaults.getLocalServer())
                    .setTimeOut(defaults.getTimeOut())
                    .setBroadcast(defaults.isBroadcast())
                    .setBroadcastAsync(defaults.isBroadcastAsync())
                    .setInvokeRetryMaxCount(defaults.getInvokeRetryMaxCount())
                    .setGeneralizedInvoke(defaults.isGeneralizedInvoke())
                    .setProxy(instance)
                    .setProxyMethod(method)
                    .setProxyMethodArgs(args);
            RpcRequest request = RpcRequest.of(method, args, attributes.getServiceName());
            RpcClient client = attributes.getRpcUrl() != null && RpcUrl.INJVM.equals(attributes.getRpcUrl().protocol())
                    ? null : RpcClientFactory.getClient();
            RpcResponse response = new RpcClientWrapper(client).sendRequestSync(request, attributes);
            return response.isJsonResult()
                    ? SerializableFactory.convertJson(response.getResult(), method.getGenericReturnType())
                    : response.getResult();
        });
        return api.cast(proxy);
    }

    /**
     * 创建通过请求对象执行调用的泛化代理。
     */
    public static GeneralizedInvoke getGeneralizedProxy() {
        return (GeneralizedInvoke) Proxy.newProxyInstance(GeneralizedInvoke.class.getClassLoader(),
                new Class<?>[]{GeneralizedInvoke.class}, (proxy, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return objectMethod(GeneralizedInvoke.class, proxy, method, args);
                    }
                    RpcRequest request = (RpcRequest) args[0];
                    FilterAttributes attributes = new FilterAttributes()
                            .setServiceName(request == null ? null : request.getServiceName())
                            .setGeneralizedInvoke(true)
                            .setProxy(proxy)
                            .setProxyMethod(method)
                            .setProxyMethodArgs(args);
                    return new RpcClientWrapper(RpcClientFactory.getClient()).sendRequestSync(request, attributes);
                });
    }

    /**
     * 在本地处理代理的 Object 方法。
     */
    private static Object objectMethod(Class<?> api, Object proxy, Method method, Object[] args) {
        return switch (method.getName()) {
            case "toString" -> "RPCProxy[" + api.getName() + "]";
            case "hashCode" -> System.identityHashCode(proxy);
            case "equals" -> proxy == args[0];
            default -> throw new IllegalStateException("Unsupported proxy method " + method);
        };
    }
}
