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
package easy4j.infra.rpc.config;

import easy4j.infra.base.properties.RpcProperties;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证绑定配置与程序化更新在 RPC 注册中心生效时使用相同的连接规则。
 * 测试只检查配置快照，不创建网络客户端。
 */
class RpcConnectionTest {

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
