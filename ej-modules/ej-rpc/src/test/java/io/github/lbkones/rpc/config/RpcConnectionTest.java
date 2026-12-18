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
package io.github.lbkones.rpc.config;

import io.github.lbkones.base.properties.RpcProperties;
import io.github.lbkones.registry.RegisterType;
import io.github.lbkones.rpc.integrated.spring.SpringIntegrated;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证绑定配置与程序化更新在 RPC 注册中心生效时使用相同的连接规则。
 * 测试只检查配置快照，不创建网络客户端。
 */
class RpcConnectionTest {

    /**
     * 服务端和客户端共享默认端口。应用显式指定客户端端口只影响统一直连，
     * 服务特有的 URL 和要求广播的路由仍保持原来的优先级。
     */
    @Test
    void defaultsToOnePortAndPreservesServiceReferences() {
        var env = new MockEnvironment().withProperty("easy4j.rpc.client.host", "node");
        var integration = new SpringIntegrated();
        var config = integration.rpcRuntimeConfiguration(env);
        assertEquals(9898, config.getServer().getPort());
        assertEquals(config.getServer().getPort(), config.getClient().getPort());
        assertEquals("node:9898", config.referenceUrl("stock", true));
        assertNull(config.referenceUrl("stock", false));
        env.setProperty("easy4j.rpc.client.port", "9899");
        env.setProperty("easy4j.rpc.reference.orders.url", "http://orders:9900");
        config = integration.rpcRuntimeConfiguration(env);
        assertEquals("node:9899", config.referenceUrl("stock", true));
        assertEquals("http://orders:9900", config.referenceUrl("orders", true));
        assertEquals(9898, config.getServer().getPort());
    }

    /**
     * 已经在 Easy4j 启动时声明的连接可以直接供 RPC 使用。
     * 显式发现地址覆盖公共地址，模块可独立修改命名空间、分组或单个凭据。
     */
    @Test
    void inheritsStartupNamingAndRespectsOverrides() {
        var env = new MockEnvironment()
                .withProperty("easy4j.rpc.register-type", "nacos")
                .withProperty("easy4j.nacos-url", "common:8848@admin:secret")
                .withProperty("easy4j.nacos-namespace", "shared");
        var integration = new SpringIntegrated();
        var common = integration.rpcRuntimeConfiguration(env).getRegistryNacos();
        assertEquals("common:8848", common.resolveConnection().url());
        assertEquals("admin", common.resolveConnection().username());
        assertEquals("secret", common.resolveConnection().password());
        assertEquals("shared", common.getNamespace());
        assertEquals("EASY4J_RPC", common.getGroup());

        env.setProperty("easy4j.nacos-discovery-url", "naming:8848@rpc:naming-secret");
        env.setProperty("easy4j.nacos-discovery-namespace", "discovery");
        env.setProperty("easy4j.nacos-discovery-group", "discovery-group");
        var discovery = integration.rpcRuntimeConfiguration(env).getRegistryNacos();
        assertEquals("naming:8848", discovery.resolveConnection().url());
        assertEquals("rpc", discovery.resolveConnection().username());
        assertEquals("naming-secret", discovery.resolveConnection().password());
        assertEquals("discovery", discovery.getNamespace());
        assertEquals("discovery-group", discovery.getGroup());

        env.setProperty("easy4j.rpc.registry-nacos.username", "user");
        env.setProperty("easy4j.rpc.registry-nacos.namespace", "project");
        env.setProperty("easy4j.rpc.registry-nacos.group", "EASY4J_RPC");
        var module = integration.rpcRuntimeConfiguration(env).getRegistryNacos();
        assertEquals("user", module.resolveConnection().username());
        assertEquals("naming-secret", module.resolveConnection().password());
        assertEquals("project", module.getNamespace());
        assertEquals("EASY4J_RPC", module.getGroup());
        assertEquals("rpc", discovery.resolveConnection().username());
    }

    /**
     * 仅提供配置中心时继承它的连接。模块改用独立集群后不应携带启动凭据，
     * 新地址内联的空密码也不能被其他配置替换。
     */
    @Test
    void usesConfigOnlyConnectionWithoutSendingCredentialsToAnotherCluster() {
        var env = new MockEnvironment()
                .withProperty("easy4j.rpc.register-type", "nacos")
                .withProperty("easy4j.nacos-config-url", "config:8848@user:secret")
                .withProperty("easy4j.nacos-config-namespace", "project")
                .withProperty("easy4j.nacos-group", "team");
        var integration = new SpringIntegrated();
        var inherited = integration.rpcRuntimeConfiguration(env).getRegistryNacos();
        assertEquals("config:8848", inherited.resolveConnection().url());
        assertEquals("secret", inherited.resolveConnection().password());
        assertEquals("project", inherited.getNamespace());
        assertEquals("team", inherited.getGroup());
        env.setProperty("easy4j.rpc.registry-nacos.server-addr", "another:8848");
        var alternate = integration.rpcRuntimeConfiguration(env).getRegistryNacos();
        assertNull(alternate.resolveConnection().username());
        assertNull(alternate.resolveConnection().password());
        env.setProperty("easy4j.rpc.registry-nacos.server-addr", "config:8848@override:");
        var override = integration.rpcRuntimeConfiguration(env).getRegistryNacos();
        assertEquals("override", override.resolveConnection().username());
        assertEquals("", override.resolveConnection().password());
    }

    /**
     * 禁止建表时 RPC 关闭 JDBC 发现，显式选用 Nacos 的应用仍能注册。
     */
    @Test
    void disablesOnlyJdbcDiscoveryWhenAutoDdlIsDisabled() {
        var env = new MockEnvironment().withProperty("easy4j.disabled.db.autoddl", "true");
        var integration = new SpringIntegrated();
        assertEquals(RegisterType.NONE, integration.rpcRuntimeConfiguration(env).getRegisterType());
        env.setProperty("easy4j.rpc.register-type", "NACOS");
        assertEquals(RegisterType.NACOS, integration.rpcRuntimeConfiguration(env).getRegisterType());
    }

    /**
     * 切换地址后不得保留上个简写中的账号；没有内联凭据时使用旧版分项。
     */
    @Test
    void resolvesCurrentJdbcAndNacosCredentials() {
        RpcProperties properties = new RpcProperties();
        properties.setRegistryJdbcUrl("jdbc:oracle:thin:@//db:1521/app@writer:a:b@c");
        properties.setRegistryJdbcUsername("legacy");
        properties.setRegistryJdbcPassword("old");
        properties.getRegistryNacos().setServerAddr("one:8848,two:8848@nacos:a:b@c");
        E4jRpcConfig config = new E4jRpcConfig(properties);
        assertEquals("jdbc:oracle:thin:@//db:1521/app", config.getRegistryJdbcUrl());
        assertEquals("writer", config.getRegistryJdbcUsername());
        assertEquals("a:b@c", config.getRegistryJdbcPassword());
        config.setRegistryJdbcUrl("jdbc:h2:mem:test@sa:");
        assertEquals("", config.getRegistryJdbcPassword());
        config.setRegistryJdbcUrl("jdbc:h2:mem:legacy");
        assertEquals("legacy", config.getRegistryJdbcUsername());
        assertEquals("old", config.getRegistryJdbcPassword());

        var nacos = config.getRegistryNacos();
        var registry = nacos.resolveConnection();
        assertEquals("one:8848,two:8848", registry.url());
        assertEquals("nacos", registry.username());
        assertEquals("a:b@c", registry.password());
        nacos.setServerAddr("new:8848");
        assertNull(nacos.resolveConnection().password());
    }
}
