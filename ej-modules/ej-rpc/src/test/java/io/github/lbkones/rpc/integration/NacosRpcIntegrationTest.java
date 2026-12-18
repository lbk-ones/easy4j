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
package io.github.lbkones.rpc.integration;

import io.github.lbkones.rpc.config.E4jRpcConfig;
import io.github.lbkones.rpc.integrated.IntegratedFactory;
import io.github.lbkones.rpc.integrated.spring.SpringIntegrated;
import io.github.lbkones.rpc.server.DefaultServerNode;
import io.github.lbkones.rpc.server.RpcServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.mock.env.MockEnvironment;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 验证 RPC 集成层在共享 Nacos 注册中心上的真实推送，使用独立分组避免影响业务服务。
 * 测试完成后先关闭提供方，再释放集成层持有的发现缓存及注册连接。
 */
@EnabledIfEnvironmentVariable(named = "EASY4J_TEST_NACOS", matches = ".+")
class NacosRpcIntegrationTest {

    /**
     * 验证真实推送可以更新已缓存的空服务，无需等待缓存过期或连接状态周期。
     *
     * @throws Exception 启动、等待服务发现或关闭注册客户端失败
     */
    @Test
    void publishesNewNodeIntoTheConsumerCache() throws Exception {
        /*
         * 仅使用启动阶段的公共地址和发现组，确保 RPC 能真实连接继承的 Naming 服务。
         */
        var env = new MockEnvironment()
                .withProperty("easy4j.nacos-url", System.getenv("EASY4J_TEST_NACOS"))
                .withProperty("easy4j.nacos-discovery-group", "EASY4J_RPC_TEST_" + UUID.randomUUID().toString().replace("-", ""))
                .withProperty("easy4j.rpc.register-type", "nacos")
                .withProperty("easy4j.rpc.server.port", "0")
                .withProperty("easy4j.rpc.registry-nacos.check-period", "60000");
        E4jRpcConfig config = new SpringIntegrated().rpcRuntimeConfiguration(env);
        String service = "push-cache";
        try (RpcServer server = new RpcServer(config)) {
            IntegratedFactory.getRegistry(config).start();
            assertTrue(DefaultServerNode.INSTANCE.availableNodes(service, config, "easy4j").isEmpty());
            server.export(service, Probe.class, () -> "pong");
            int port = server.bind();
            await().atMost(Duration.ofSeconds(8)).untilAsserted(() ->
                    assertEquals(List.of(port), DefaultServerNode.INSTANCE.availableNodes(service, config, "easy4j")
                            .stream().map(node -> node.getHost().getPort()).toList()));
        } finally {
            IntegratedFactory.closeRegistry();
        }
    }

    /**
     * 用于测试真实 Nacos 节点注册的最小服务契约。
     */
    public interface Probe {
        /**
         * 返回用于标识健康实例的固定响应。
         *
         * @return 本用例约定的响应内容
         */
        String ping();
    }
}
