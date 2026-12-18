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
package io.github.lbkones.rpc.integrated.spring;

import io.github.lbkones.context.Config;
import io.github.lbkones.context.Easy4jContext;
import io.github.lbkones.context.ThreadEasy4jContext;
import io.github.lbkones.context.api.rpc.Easy4jRpcClient;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证纯客户端的回调注册和上下文隔离。容器在用例结束时回收 RPC 资源。
 */
class Easy4jRpcClientTest {

    /**
     * 关闭服务监听后仍应可以从上下文取到代理，空服务名和具体类必须被拒绝。
     * 模拟嵌套调用失败，验证内层身份不会覆盖调用方。
     */
    @Test
    void registersClientAndIsolatesNestedCalls() {
        try (var app = new AnnotationConfigApplicationContext()) {
            app.getEnvironment().getPropertySources().addFirst(new MapPropertySource("rpc", Map.of(
                    "easy4j.rpc.server.disabled", "true",
                    "easy4j.rpc.register-type", "none")));
            app.register(Config.class, SpringIntegrated.class);
            app.refresh();
            var context = app.getBean(Easy4jContext.class);
            var client = context.get(Easy4jRpcClient.class);
            assertNotNull(client.reference("orders", Runnable.class));
            assertThrows(IllegalArgumentException.class, () -> client.reference(" ", Runnable.class));
            assertThrows(IllegalArgumentException.class, () -> client.reference("orders", Object.class));
            context.registerThreadHash("test", "user", "outer");
            try {
                assertThrows(IllegalStateException.class, () -> ThreadEasy4jContext.isolated(() -> {
                    assertTrue(context.getThreadHashValue("test", "user").isEmpty());
                    context.registerThreadHash("test", "user", "inner");
                    throw new IllegalStateException("模拟远程调用失败");
                }));
                assertEquals("outer", context.getThreadHashValue("test", "user").orElseThrow());
            } finally {
                context.clearThreadHash("test", "user");
            }
        }
    }
}
