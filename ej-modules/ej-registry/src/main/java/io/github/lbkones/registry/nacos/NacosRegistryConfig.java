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
package io.github.lbkones.registry.nacos;

import io.github.lbkones.base.properties.RpcProperties;
import io.github.lbkones.pure.net.ConnectionString;
import lombok.Data;
import lombok.ToString;

/**
 * Nacos Naming 注册中心的运行配置。默认值复用统一属性 easy4j.rpc.registry-nacos，
 * 独立模块也可在启动前单独设置地址、命名空间和业务分组。启动后不应并发修改。
 */
@Data
public class NacosRegistryConfig {
    /**
     * 使用统一默认值创建 Nacos 注册中心配置。
     */
    public NacosRegistryConfig() {
        this(new RpcProperties.Nacos());
    }

    /**
     * 复制注册中心连接和发现设置。
     *
     * @param properties 统一绑定的非空 Nacos 配置，构造时复制，之后互不影响
     */
    public NacosRegistryConfig(RpcProperties.Nacos properties) {
        serverAddr = properties.getServerAddr();
        namespace = properties.getNamespace();
        group = properties.getGroup();
        username = properties.getUsername();
        password = properties.getPassword();
        checkPeriod = properties.getCheckPeriod();
        connectTimeout = properties.getConnectTimeout();
    }

    /**
     * Nacos 服务地址，支持多个节点共用一组 @用户名:密码。
     */
    @ToString.Exclude
    private String serverAddr;

    /**
     * 在连接创建时取得当前配置快照，使配置绑定和程序化设置具有一致的优先级。
     *
     * @return 去掉认证后缀的地址和合并旧分项后的凭据
     * @throws IllegalArgumentException 仅提供凭据而未提供服务地址
     */
    public ConnectionString resolveConnection() {
        return ConnectionString.parse(serverAddr).withDefaults(username, password);
    }

    /**
     * Nacos 命名空间 ID。未配置时使用 SDK 的默认命名空间。
     */
    private String namespace;
    /**
     * 节点发现分组，治理策略使用同名分组加 _POLICY 后缀。
     */
    private String group;
    /**
     * 启用 Nacos 鉴权时使用的用户名。
     */
    private String username;
    /**
     * 启用 Nacos 鉴权时使用的密码。
     */
    @ToString.Exclude
    private String password;
    /**
     * Naming 连接状态检查间隔，单位为毫秒。
     */
    private long checkPeriod;
    /**
     * 启动时等待 Naming 客户端连接可用的最长时间，单位为毫秒。
     */
    private long connectTimeout;
}
