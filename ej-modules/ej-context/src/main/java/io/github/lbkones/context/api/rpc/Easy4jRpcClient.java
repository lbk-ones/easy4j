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
package io.github.lbkones.context.api.rpc;

/**
 * 供不直接依赖 RPC 实现的框架模块按服务名取得同步客户端。
 * 应用启用 RPC 后通过上下文回调注册，连接和注册中心由提供实现的模块管理。
 */
public interface Easy4jRpcClient {

    /**
     * 使用当前应用的服务发现配置或直连引用创建类型化代理，调用方可在应用生命周期内复用。
     *
     * @param serviceName 逻辑服务名，不能为空
     * @param contract 双方共享的 Java 接口
     * @param <T> 远端服务契约类型
     * @return 可并发使用的单播调用代理
     * @throws IllegalArgumentException 服务名、接口或路由参数非法
     */
    <T> T reference(String serviceName, Class<T> contract);
}
