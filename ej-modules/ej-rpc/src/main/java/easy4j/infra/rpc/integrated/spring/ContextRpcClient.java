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
package easy4j.infra.rpc.integrated.spring;

import easy4j.infra.context.AutoRegisterContext;
import easy4j.infra.context.Easy4jContext;
import easy4j.infra.context.api.rpc.Easy4jRpcClient;
import easy4j.infra.rpc.client.RpcUrl;
import easy4j.infra.rpc.client.RpcUrlClient;
import easy4j.infra.rpc.integrated.IntegratedFactory;
import io.github.lbkones.pure.text.StrUtil;

/**
 * 在 Spring 刷新回调中发布无状态客户端。引用创建时才读取当前 RPC 配置，
 * 避免上下文注册顺序影响服务发现。代理使用现有连接池，关闭由 SpringIntegrated 负责。
 */
public final class ContextRpcClient implements AutoRegisterContext, Easy4jRpcClient {

    /**
     * 将客户端按类型登记到应用上下文。
     *
     * @param context 当前应用共享的能力注册表
     */
    @Override
    public void registerToContext(Easy4jContext context) {
        context.register(this);
    }

    /**
     * 复用字段代理的服务引用配置和 URL 解析规则。单播接口禁止通过配置意外广播请求。
     *
     * @param serviceName 逻辑服务名，对应 easy4j.rpc.reference 下的键
     * @param contract 远程服务接口
     * @param <T> 远程服务类型
     * @return 与普通 RPC 调用共享传输和过滤链的代理
     * @throws IllegalArgumentException 传入非接口、空服务名或配置广播时抛出
     */
    @Override
    public <T> T reference(String serviceName, Class<T> contract) {
        if (StrUtil.isBlank(serviceName) || contract == null || !contract.isInterface()) {
            throw new IllegalArgumentException("必须指定 RPC 服务名和接口类型");
        }
        var config = IntegratedFactory.getConfig();
        var reference = config.getReference().get(serviceName);
        var url = RpcUrl.resolve(reference == null ? null : reference.getUrl(), "",
                config.getClient().getProtocol(), serviceName, null, null, 0, null, false, false);
        if (url.broadcast()) {
            throw new IllegalArgumentException("上下文单播调用不允许配置广播");
        }
        return RpcUrlClient.createProxy(contract, url.toString());
    }
}
