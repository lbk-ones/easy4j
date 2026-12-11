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
package easy4j.infra.rpc.shutdown;

import easy4j.infra.rpc.config.E4jRpcConfig;
import easy4j.infra.rpc.integrated.spring.annotations.EnableEasy4jRpc;
import easy4j.infra.rpc.registry.RegistryFactory;
import easy4j.infra.rpc.registry.jdbc.JdbcOperate;
import easy4j.infra.rpc.registry.jdbc.JdbcRegistry;
import easy4j.infra.rpc.server.RpcServer;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 使用独立 JVM 验证正常退出时 RPC 停机钩子会注销实际写入的 JDBC 节点。
 */
class RpcShutdownTest {
    /**
     * 子进程注册的服务名。
     */
    private static final String SERVICE = "rpc-shutdown-test";

    /**
     * 本轮测试的文件数据库和注册成功凭据目录。
     */
    @TempDir
    Path directory;

    /**
     * 验证独立服务端和没有注册 Spring 停机钩子的容器都能自动注销。
     */
    @ParameterizedTest
    @ValueSource(strings = {"standalone", "spring"})
    void removesRegisteredNodeWhenJvmExits(String mode) throws Exception {
        String jdbcUrl = "jdbc:h2:file:" + directory.resolve("registry").toAbsolutePath().toString().replace('\\', '/');
        Path registeredKey = directory.resolve("registered-key");
        String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        Process process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", classpath, Provider.class.getName(), mode, jdbcUrl, registeredKey.toString())
                .redirectErrorStream(true).redirectOutput(directory.resolve("provider.log").toFile()).start();
        try {
            assertTrue(process.waitFor(30, TimeUnit.SECONDS), "RPC shutdown did not complete");
            assertEquals(0, process.exitValue(), () -> readLog(directory.resolve("provider.log")));
            String key = Files.readString(registeredKey);
            try (JdbcRegistry registry = new JdbcRegistry(new JdbcOperate(jdbcUrl, "sa", ""), 100)) {
                assertFalse(registry.exists(key), "RPC shutdown left the JDBC node registered");
            }
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
                process.waitFor(5, TimeUnit.SECONDS);
            }
        }
    }

    /**
     * 读取子进程诊断信息，仅在失败时展示。
     */
    private static String readLog(Path log) {
        try {
            return Files.readString(log);
        } catch (IOException e) {
            return e.getMessage();
        }
    }

    /**
     * 启动实际 RPC 提供方，并通过 JVM 退出触发停机钩子。
     */
    public static class Provider {
        /**
         * 在注册成功后直接触发 JVM 退出，模拟启动方未显式关闭。
         */
        public static void main(String[] args) throws Exception {
            String url = args[1];
            if ("spring".equals(args[0])) {
                var context = new AnnotationConfigApplicationContext();
                context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("rpc-test", Map.of(
                        "easy4j.rpc.server.server-name", SERVICE,
                        "easy4j.rpc.server.port", "0",
                        "easy4j.rpc.registry-jdbc-url", url,
                        "easy4j.rpc.registry-jdbc-username", "sa",
                        "easy4j.rpc.registry-jdbc-password", "")));
                context.register(ProviderConfig.class);
                context.refresh();
            } else {
                E4jRpcConfig config = new E4jRpcConfig();
                config.setRegistryJdbcUrl(url);
                config.setRegistryJdbcUsername("sa");
                config.setRegistryJdbcPassword("");
                config.getServer().setServerName(SERVICE);
                config.getServer().setPort(0);
                new RpcServer(config).bind();
            }
            String key = RegistryFactory.get().entries("/e4j/node/" + SERVICE).keySet().iterator().next();
            Files.writeString(Path.of(args[2]), key);
            System.exit(0);
        }
    }

    /**
     * 启用 Spring RPC 集成，容器自身不注册 JVM 停机回调。
     */
    @EnableEasy4jRpc(basePackage = "easy4j.infra.rpc.shutdown")
    static class ProviderConfig {
    }
}
