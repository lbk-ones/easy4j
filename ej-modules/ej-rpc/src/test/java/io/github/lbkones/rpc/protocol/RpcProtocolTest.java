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
package io.github.lbkones.rpc.protocol;

import com.sun.net.httpserver.HttpServer;
import io.github.lbkones.registry.RegisterInfoType;
import io.github.lbkones.registry.RegisterType;
import io.github.lbkones.registry.RetryType;
import io.github.lbkones.rpc.client.RpcClient;
import io.github.lbkones.rpc.client.RpcClientFactory;
import io.github.lbkones.rpc.client.RpcClientWrapper;
import io.github.lbkones.rpc.client.RpcProxyFactory;
import io.github.lbkones.rpc.client.RpcUrl;
import io.github.lbkones.rpc.config.E4jRpcConfig;
import io.github.lbkones.rpc.domain.FilterAttributes;
import io.github.lbkones.rpc.domain.RpcCallMetadata;
import io.github.lbkones.rpc.domain.RpcRequest;
import io.github.lbkones.rpc.domain.RpcResponse;
import io.github.lbkones.rpc.enums.RpcResponseStatus;
import io.github.lbkones.rpc.enums.SerializableType;
import io.github.lbkones.rpc.exception.RpcException;
import io.github.lbkones.rpc.exception.RpcNotSentException;
import io.github.lbkones.rpc.exception.RpcOutcomeUnknownException;
import io.github.lbkones.rpc.exception.RpcTimeoutException;
import io.github.lbkones.rpc.heart.NodeHeartbeatManager;
import io.github.lbkones.rpc.integrated.IntegratedFactory;
import io.github.lbkones.rpc.integrated.config.AbstractRpcConfig;
import io.github.lbkones.rpc.server.DefaultServerNode;
import io.github.lbkones.rpc.server.RpcServer;
import io.github.lbkones.rpc.utils.Host;
import io.netty.channel.Channel;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

/**
 * 通过回环网络验证导出契约、直连地址与服务发现。
 * 每个测试负责释放自己绑定的端口、网络线程和连接。
 */
class RpcProtocolTest {

    /**
     * 先启动宿主，再在同一进程启动独立直连端点。
     * 验证两者都能处理已导出的调用，专用端口不覆盖历史接口，也不接受宿主的命令。
     *
     * @throws Exception 获取测试方法或等待连接关闭时失败
     */
    @Test
    void isolatesInternalListenerFromHostService() throws Exception {
        E4jRpcConfig hostConfig = config();
        hostConfig.setSerializableType(SerializableType.JACKSON);
        try (RpcServer host = new RpcServer(hostConfig); RpcClient client = new RpcClient(hostConfig)) {
            host.export("host", Echo.class, new EchoService());
            int mainPort = host.bind();
            long startup = RpcServer.getStartTime();
            Host primary = new Host("easy4j://127.0.0.1:" + mainPort);
            var ping = Echo.class.getMethod("ping");
            assertEquals("pong", client.sendRequestSync(RpcRequest.of(ping, null, "host"), primary).getResult());
            var mainChannel = client.getChannel(primary);

            Channel internalChannel;
            try (RpcServer internal = RpcServer.isolated(config())) {
                internal.export("internal", Echo.class, new EchoService());
                int internalPort = internal.bind();
                assertNotEquals(mainPort, internalPort);
                assertEquals(mainPort, NodeHeartbeatManager.port);
                assertEquals(startup, RpcServer.getStartTime());

                Host direct = new Host("easy4j://127.0.0.1:" + internalPort);
                assertEquals("pong", client.sendRequestSync(RpcRequest.of(ping, null, "internal"), direct).getResult());
                internalChannel = client.getChannel(direct);
                RpcRequest command = new RpcRequest();
                command.setServiceName("internal");
                command.serverHandler("unknown-command");
                assertEquals(RpcResponseStatus.UNSUPPORTED_OPERATION.getCode(),
                        client.sendRequestSync(command, direct).getCode());
                assertEquals(RpcResponseStatus.UNSUPPORTED_OPERATION.getCode(), internal.invokeLocal(command).getCode());
            }

            /*
             * 专用端口的连接应随它的事件循环释放，宿主已有连接继续工作。
             */
            assertTrue(internalChannel.closeFuture().await(5, TimeUnit.SECONDS));
            assertTrue(mainChannel.isActive());
            assertEquals(mainPort, NodeHeartbeatManager.port);
            assertEquals("pong", client.sendRequestSync(RpcRequest.of(ping, null, "host"), primary).getResult());
        }
    }

    /**
     * 专用服务绑定时需要明确使用直连，以免误接管宿主的注册中心。
     */
    @Test
    void requiresDirectModeForIsolatedListener() {
        E4jRpcConfig config = config();
        config.setRegisterType(RegisterType.JDBC);
        try (RpcServer isolated = RpcServer.isolated(config)) {
            assertThrows(RpcException.class, isolated::bind);
            assertEquals(0, isolated.getBoundPort());
        }
    }

    /**
     * 注册表仍保留故障节点时，同一次调用可以切换到备用实例。
     */
    @Test
    void failsOverFromUnreachableInstanceBeforeRegistryRemovesIt() throws Exception {
        E4jRpcConfig config = config();
        config.setRegisterType(RegisterType.JDBC);
        config.setRetryType(RetryType.BLOCK);
        config.setRegistryJdbcUrl("jdbc:h2:mem:failover_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1@sa:");
        config.setRegistryJdbcCheckPeriod(1000);
        config.setSerializableType(SerializableType.JACKSON);
        config.getServer().setProtocols(List.of("easy4j"));
        try (RpcServer server = new RpcServer(config); RpcClient client = new RpcClient(config)) {
            server.export("failover-echo", Echo.class, new EchoService());
            int port = server.bind();
            var registry = IntegratedFactory.getRegistry(config);
            String path = "/e4j/node/failover-echo";
            String value = registry.entries(path).values().iterator().next();
            // 使用确定排在存活节点之前的拒绝连接地址，保持两个节点都在快照中。
            String unavailable = path + "/0.0.0.0:1";
            registry.put(unavailable, value, true);
            assertEquals(2, DefaultServerNode.INSTANCE.availableNodes("failover-echo", config, "easy4j").size());
            RpcRequest request = RpcRequest.of(Echo.class.getMethod("ping"), null, "failover-echo");
            assertEquals("pong", client.sendRequestSync(request).getResult());
            assertTrue(registry.exists(unavailable));
            assertEquals("pong", client.sendRequestSync(request).getResult());
            assertTrue(port > 0);
        } finally {
            IntegratedFactory.closeRegistry();
        }
    }

    @Test
    void routesVersionedCallsAndReturnsStructuredErrorsAcrossTransports() throws Exception {
        E4jRpcConfig config = config();
        config.getServer().setProtocols(List.of("easy4j", "http"));
        config.getServer().setSerializations(List.of(SerializableType.KRYO, SerializableType.JACKSON));
        try (RpcServer server = new RpcServer(config); RpcClient client = new RpcClient(config)) {
            server.export("echo", "1.0.0", Echo.class, new EchoService());
            server.export("echo", "2.0.0", Echo.class, new EchoService());
            int port = server.bind();
            var binary = new Host("easy4j://127.0.0.1:" + port);
            var http = new Host("http://127.0.0.1:" + port);
            var method = Echo.class.getMethod("ping");
            RpcRequest request = RpcRequest.of(method, null, "echo");
            RpcCallMetadata.apply(request, "2.0.0", SerializableType.JACKSON);
            assertEquals("pong", client.sendRequestSync(request, binary).getResult());
            assertEquals("pong", client.sendRequestSync(request, http).getResult());

            RpcCallMetadata.apply(request, "2.0.0", SerializableType.KRYO);
            assertEquals("pong", client.sendRequestSync(request, binary).getResult());

            RpcCallMetadata.apply(request, "9.0.0", SerializableType.JACKSON);
            assertEquals(RpcResponseStatus.SERVICE_VERSION_NOT_FOUND.getCode(), client.sendRequestSync(request, binary).getCode());
            assertEquals(RpcResponseStatus.SERVICE_VERSION_NOT_FOUND.getCode(), client.sendRequestSync(request, http).getCode());

            RpcCallMetadata.apply(request, "2.0.0", SerializableType.HESSION);
            assertEquals(RpcResponseStatus.UNSUPPORTED_SERIALIZATION.getCode(), client.sendRequestSync(request, binary).getCode());

            RpcRequest echo = new RpcRequest();
            echo.setServiceName("echo");
            echo.serverHandler(RpcCallMetadata.ECHO);
            RpcCallMetadata.apply(echo, "2.0.0", SerializableType.JACKSON);
            assertEquals("easy4j.echo:echo:2.0.0", client.sendRequestSync(echo, binary).getResult());
            assertEquals("easy4j.echo:echo:2.0.0", client.sendRequestSync(echo, http).getResult());
            assertTrue(!"unknown".equals(RpcCallMetadata.packageVersion()));
        }
    }

    /**
     * 验证直连和发现共享同一个 URL 语法及启动校验规则。
     */
    @Test
    void validatesAndNormalizesReferenceUrls() {
        var url = RpcUrl.parse(
                "http://[::1]:9898/rpc?service=order&version=2.0.0&serialization=jackson", "easy4j");
        var normalized = RpcUrl.parse(url.toString(), "easy4j");
        assertEquals(url, normalized);
        assertEquals("http", normalized.protocol());
        assertEquals("2.0.0", normalized.version());
        assertThrows(IllegalArgumentException.class, () -> RpcUrl.resolve(
                "http://127.0.0.1:9898", "http", "easy4j", "order", null, null, 0, null, false, false));
        assertThrows(IllegalArgumentException.class, () -> RpcUrl.parse(
                "easy4j:///order?version=1.0.0&version=2.0.0", "easy4j"));
    }

    @Test
    void servesBothProtocolsAndPreservesProxyTypes() throws Exception {
        E4jRpcConfig config = config();
        config.setSerializableType(SerializableType.JACKSON);
        AbstractRpcConfig integration = new AbstractRpcConfig() {
            @Override
            public E4jRpcConfig getConfig() {
                return config;
            }

            @Override
            public String defaultGet(String key) {
                return null;
            }
        };
        IntegratedFactory.register(integration);
        try (RpcServer server = new RpcServer(config)) {
            server.export("echo", Echo.class, new EchoService());
            int port = server.bind();
            for (String scheme : List.of("", "easy4j://", "http://")) {
                Echo proxy = RpcProxyFactory.getProxy(Echo.class, new FilterAttributes()
                        .setServiceName("echo").setUrl(scheme + "127.0.0.1:" + port));
                assertEquals("string:hi", proxy.echo("hi"));
                assertEquals("int:5", proxy.echo(5));
                assertEquals(List.of(new Dto(9007199254740993L)), proxy.copy(List.of(new Dto(9007199254740993L))));
                assertEquals("pong", proxy.ping());
            }
            RpcRequest notExported = RpcRequest.of(Pattern.class.getMethod("pattern"), null, "echo");
            Host http = new Host("http://127.0.0.1:" + port);
            assertEquals(RpcResponseStatus.RESOURCE_NOT_FOUND.getCode(),
                    RpcClientFactory.getClient().sendRequestSync(notExported, http).getCode());
            RpcRequest ping = RpcRequest.of(Echo.class.getMethod("ping"), null, "echo");
            assertTrue(RpcClientFactory.getClient().sendRequestASync(ping, http).await(5, TimeUnit.SECONDS));
        } finally {
            RpcClientFactory.close();
            IntegratedFactory.unregister(integration);
        }
    }

    @Test
    void easy4jUsesDefaultSerializerAndReportsTimeouts() throws Exception {
        E4jRpcConfig config = config();
        config.getClient().setInvokeTimeOutMillis(50L);
        try (RpcServer server = new RpcServer(config); RpcClient client = new RpcClient(config)) {
            server.export("echo", Echo.class, new EchoService());
            int port = server.bind();
            RpcRequest ping = RpcRequest.of(Echo.class.getMethod("ping"), null, "echo");
            RpcRequest slow = RpcRequest.of(Echo.class.getMethod("slow"), null, "echo");
            for (String scheme : List.of("easy4j://", "http://")) {
                Host host = new Host(scheme + "127.0.0.1:" + port);
                assertThrows(RpcTimeoutException.class, () -> client.sendRequestSync(slow, host));
            }
            config.getClient().setInvokeTimeOutMillis(5000L);
            assertEquals("pong", client.sendRequestSync(ping, new Host("127.0.0.1", port)).getResult());
        }
    }

    @Test
    void discoveredCallsSelectProvidersByProtocolAndRemoveClosedNodes() throws Exception {
        E4jRpcConfig config = config();
        config.setRegisterType(RegisterType.JDBC);
        config.setRegistryJdbcUrl("jdbc:h2:mem:rpc_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1@sa:");
        config.setRegistryJdbcCheckPeriod(40);
        config.getServer().setHeartInfoReportFixRateMilli(200L);
        config.getServer().setHeartDeathFixRateMilli(6000L);
        config.setSerializableType(SerializableType.JACKSON);
        RpcRequest ping = RpcRequest.of(Echo.class.getMethod("ping"), null, "echo");
        try (RpcServer binary = new RpcServer(config); RpcServer http = new RpcServer(config);
             RpcClient client = new RpcClient(config)) {
            config.getServer().setProtocols(List.of("easy4j"));
            binary.export("echo", Echo.class, new EchoService());
            int binaryPort = binary.bind();

            config.getServer().setProtocols(List.of("http"));
            http.export("echo", Echo.class, new EchoService());
            int httpPort = http.bind();

            await().atMost(Duration.ofSeconds(8)).untilAsserted(() -> {
                assertEquals(List.of(binaryPort), DefaultServerNode.INSTANCE.availableNodes("echo", config, "easy4j")
                        .stream().map(n -> n.getHost().getPort()).toList());
                assertEquals(List.of(httpPort), DefaultServerNode.INSTANCE.availableNodes("echo", config, "http")
                        .stream().map(n -> n.getHost().getPort()).toList());
            });
            assertEquals("pong", client.sendRequestSync(ping).getResult());
            config.getClient().setProtocol("http");
            assertEquals("pong", client.sendRequestSync(ping).getResult());
            Host provider = DefaultServerNode.INSTANCE.availableNodes("echo", config, "http").get(0).getHost();
            String policy = RegisterInfoType.SERVICE.wrap("echo", provider);
            IntegratedFactory.getRegistry(config).put(policy, "{\"disabled\":true}", false);
            await().atMost(Duration.ofSeconds(5))
                    .until(() -> DefaultServerNode.INSTANCE.availableNodes("echo", config, "http").isEmpty());

            IntegratedFactory.getRegistry(config).delete(policy);
            await().atMost(Duration.ofSeconds(5))
                    .until(() -> DefaultServerNode.INSTANCE.availableNodes("echo", config, "http").size() == 1);
            http.close();
            await().atMost(Duration.ofSeconds(5))
                    .until(() -> DefaultServerNode.INSTANCE.availableNodes("echo", config, "http").isEmpty());
        } finally {
            IntegratedFactory.closeRegistry();
        }
    }

    @Test
    void loadsThirdPartyProtocolFromServiceLoader() throws Exception {
        E4jRpcConfig config = config();
        config.getServer().setProtocols(List.of("test-http"));
        try (RpcServer server = new RpcServer(config); RpcClient client = new RpcClient(config)) {
            server.export("echo", Echo.class, new EchoService());
            int port = server.bind();
            RpcRequest request = RpcRequest.of(Echo.class.getMethod("ping"), null, "echo");
            assertEquals("pong", client.sendRequestSync(request, new Host("test-http://127.0.0.1:" + port)).getResult());
        }
    }

    public static class CustomProtocol extends HttpRpcProtocol {
        private static final List<Long> budgets = new ArrayList<>();

        @Override
        public RpcResponse invoke(RpcClient client, RpcRequest request, Host host, long timeoutMillis) {
            if ("simulateUnsent".equals(request.getMethodName())) {
                budgets.add(timeoutMillis);
                try {
                    Thread.sleep(40);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
                throw new RpcNotSentException("simulated connect failure", null);
            }
            return super.invoke(client, request, host, timeoutMillis);
        }

        @Override
        public String name() {
            return "test-http";
        }
    }

    @Test
    void doesNotReplayHttpRequestAfterServerClosesWithoutResponse() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var calls = new AtomicInteger();
        server.createContext("/rpc", exchange -> {
            exchange.getRequestBody().readAllBytes();
            calls.incrementAndGet();
            exchange.close();
        });
        server.start();
        try {
            for (var retry : List.of(RetryType.BLOCK, RetryType.ASYNC)) {
                E4jRpcConfig config = config();
                config.setRetryType(retry);
                calls.set(0);
                try (RpcClient client = new RpcClient(config)) {
                    Host host = new Host("http://127.0.0.1:" + server.getAddress().getPort());
                    RpcRequest request = RpcRequest.of(Echo.class.getMethod("ping"), null, "echo");
                    assertThrows(RpcOutcomeUnknownException.class,
                            () -> client.sendRequestSync(request, host));
                    assertEquals(1, calls.get());
                    var sent = client.sendRequestASync(request, host);
                    assertTrue(sent.await(5, TimeUnit.SECONDS));
                    assertInstanceOf(RpcOutcomeUnknownException.class, sent.cause());
                    assertEquals(2, calls.get());
                    var wrapper = new RpcClientWrapper(client);
                    assertThrows(RpcOutcomeUnknownException.class,
                            () -> wrapper.sendRequestSync(request, host, new FilterAttributes()));
                    assertEquals(3, calls.get());
                }
            }
        } finally {
            server.stop(0);
        }
    }

    @Test
    void blockedRetriesShareTheRemainingBudget() {
        E4jRpcConfig config = config();
        config.setRetryType(RetryType.BLOCK);
        config.setInvokeRetryMaxCount(10);
        config.getClient().setInvokeTimeOutMillis(110L);
        CustomProtocol.budgets.clear();
        try (RpcClient client = new RpcClient(config)) {
            RpcRequest request = new RpcRequest();
            request.setMethodName("simulateUnsent");
            assertThrows(RpcTimeoutException.class,
                    () -> client.sendRequestSync(request, new Host("test-http://127.0.0.1:9898")));
            assertTrue(CustomProtocol.budgets.size() >= 2);
            assertTrue(CustomProtocol.budgets.size() <= 3);
            assertTrue(CustomProtocol.budgets.get(1) < CustomProtocol.budgets.get(0));
        }
    }

    private static E4jRpcConfig config() {
        E4jRpcConfig config = new E4jRpcConfig();
        config.setRegisterType(RegisterType.NONE);
        config.getServer().setServerName("echo");
        config.getServer().setPort(0);
        config.getServer().setProtocols(List.of("easy4j", "http"));
        return config;
    }

    public interface Echo {
        String echo(String input);
        String echo(int input);
        List<Dto> copy(List<Dto> input);
        String ping();
        String slow();
    }

    public record Dto(long id) {}

    private static class EchoService implements Echo {
        public String echo(String input) {
            return "string:" + input;
        }

        public String echo(int input) {
            return "int:" + input;
        }

        public List<Dto> copy(List<Dto> input) {
            return input;
        }

        public String ping() {
            return "pong";
        }

        public String slow() {
            try {
                Thread.sleep(250);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return "late";
        }
    }
}
