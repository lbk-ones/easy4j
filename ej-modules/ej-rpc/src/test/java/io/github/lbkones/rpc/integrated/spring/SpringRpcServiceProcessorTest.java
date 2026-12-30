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

import io.github.lbkones.registry.RegisterType;
import io.github.lbkones.rpc.client.RpcClientFactory;
import io.github.lbkones.rpc.client.RpcProxyFactory;
import io.github.lbkones.rpc.client.RpcUrlClient;
import io.github.lbkones.rpc.config.E4jRpcConfig;
import io.github.lbkones.rpc.domain.FilterAttributes;
import io.github.lbkones.rpc.domain.RpcRequest;
import io.github.lbkones.rpc.enums.RpcResponseStatus;
import io.github.lbkones.rpc.integrated.spring.annotations.EnableEasy4jRpc;
import io.github.lbkones.rpc.integrated.spring.annotations.RpcProxy;
import io.github.lbkones.rpc.integrated.spring.annotations.RpcService;
import io.github.lbkones.rpc.server.RpcServer;
import io.github.lbkones.rpc.utils.Host;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.type.AnnotationMetadata;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 验证服务扫描、缺省注册选择及注入代理的实际路由。测试独立启动和关闭容器，
 * 网络用例申请临时端口，避免占用运行中的业务端口。
 */
class SpringRpcServiceProcessorTest {
    /**
     * 在同一应用中多次读取请求使用的 RPC 配置，验证替换配置源后能读到新的直连、注册和建表设置。
     * 无关的全局开关故意填入非法值，只有 RPC 自身的错误才应阻止本次读取。
     */
    @Test
    void readsOnlyCurrentRpcAndRegistrationSettingsAtRuntime() {
        try (var context = new AnnotationConfigApplicationContext(SpringE4jRpcConfig.class)) {
            var config = context.getBean(SpringE4jRpcConfig.class);
            var sources = context.getEnvironment().getPropertySources();
            sources.addFirst(new MapPropertySource("unrelated", Map.of("easy4j.dev", "invalid")));
            sources.addFirst(new MapPropertySource("rpc", Map.of(
                    "easy4j.data-source-url", "jdbc:h2:mem:rpc",
                    "easy4j.rpc.client.host", "localhost",
                    "easy4j.rpc.client.port", "8801")));
            var first = config.getConfig();
            assertEquals(RegisterType.JDBC, first.getRegisterType());
            assertEquals("localhost:8801", first.referenceUrl("orders", true));

            /*
             * 显式关闭建表后 JDBC 退回直连，同时使用新的端口，已返回的配置不受影响。
             */
            sources.replace("rpc", new MapPropertySource("rpc", Map.of(
                    "easy4j.rpc.register-type", "jdbc",
                    "easy4j.disabled.db.autoddl", "true",
                    "easy4j.rpc.client.host", "localhost",
                    "easy4j.rpc.client.port", "8802")));
            var second = config.getConfig();
            assertEquals(RegisterType.NONE, second.getRegisterType());
            assertEquals("localhost:8802", second.referenceUrl("orders", true));
            assertEquals("localhost:8801", first.referenceUrl("orders", true));

            /*
             * 切换注册配置时仍要合并公共地址和 RPC 专用组，不启动实际的注册客户端。
             */
            sources.replace("rpc", new MapPropertySource("rpc", Map.of(
                    "easy4j.rpc.register-type", "nacos",
                    "easy4j.nacos-url", "localhost:8848",
                    "easy4j.rpc.registry-nacos.group", "orders")));
            var nacos = config.getConfig().getRegistryNacos();
            assertEquals("localhost:8848", nacos.getServerAddr());
            assertEquals("orders", nacos.getGroup());

            sources.replace("rpc", new MapPropertySource("rpc", Map.of("easy4j.rpc.client.port", "invalid")));
            assertThrows(BindException.class, config::getConfig);
        }
    }

    /**
     * 没有数据源且没有声明注册类型时可直接启动。使用系统分配的监听端口，
     * 避免和开发机上已启动的默认 RPC 服务冲突。
     */
    @Test
    void startsWithoutARegistryWhenNoDatabaseIsConfigured() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("rpc", Map.of(
                    "easy4j.rpc.server.port", "0")));
            context.register(RpcTestConfig.class);
            context.registerBean(LocalConsumer.class);
            context.refresh();
            assertEquals(RegisterType.NONE, context.getBean(E4jRpcConfigSpring.class).getRegisterType());
            assertEquals("local", context.getBean(LocalConsumer.class).echo.echo("local"));
        }
    }

    /**
     * 显式指定 JDBC 时即使没有数据库也必须保留原来的启动失败行为，
     * 这里在构建注册中心前直接验证从 Spring 环境读取的运行配置。
     */
    @Test
    void retainsExplicitJdbcChoiceWithoutDataSource() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("rpc", Map.of(
                    "easy4j.rpc.register-type", "jdbc")));
            context.refresh();
            var integration = new SpringIntegrated();
            integration.setApplicationContext(context);
            var config = integration.rpcRuntimeConfiguration(context.getEnvironment());
            assertEquals(RegisterType.JDBC, config.getRegisterType());
        }
    }

    /**
     * 注册了自定义 DataSource 且没有单独配置连接串时仍应按缺省 JDBC 模式运行。
     * 数据源故意不提供 URL，验证配置探测只检查 Bean 定义，不提前建立连接。
     */
    @Test
    void keepsJdbcDiscoveryForApplicationDataSource() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean(DriverManagerDataSource.class);
            context.refresh();
            var integration = new SpringIntegrated();
            integration.setApplicationContext(context);
            assertEquals(RegisterType.JDBC,
                    integration.rpcRuntimeConfiguration(context.getEnvironment()).getRegisterType());
        }
    }

    /**
     * 纯客户端只配置统一直连地址，通过字段和上下文两种方式访问独立 Netty 监听器。
     * 监听器不接管宿主注册中心，测试结束后由本方法关闭。
     */
    @Test
    void connectsToSharedHostThroughSpringAndContextClients() {
        var config = new E4jRpcConfig();
        config.setRegisterType(RegisterType.NONE);
        config.getServer().setPort(0);
        config.getServer().setBindAddress("127.0.0.1");
        try (var server = RpcServer.isolated(config);
             var context = new AnnotationConfigApplicationContext()) {
            server.export("spring-echo", EchoContract.class, new EchoProvider());
            int port = server.bind();
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("rpc", Map.of(
                    "easy4j.rpc.server.disabled", "true",
                    "easy4j.rpc.client.host", "127.0.0.1",
                    "easy4j.rpc.client.port", Integer.toString(port))));
            context.register(RpcTestConfig.class);
            context.registerBean(LocalConsumer.class);
            context.refresh();
            assertEquals("field", context.getBean(LocalConsumer.class).echo.echo("field"));
            var proxy = context.getBean(ContextRpcClient.class).reference("spring-echo", EchoContract.class);
            assertEquals("context", proxy.echo("context"));
        }
    }

    @Test
    void registrarReadsDisabledServerFromActiveProfileProperties() throws Exception {
        // 模拟 Spring 已加载 application-rpc.yml 后进入 Bean 定义注册阶段。
        StandardEnvironment environment = new StandardEnvironment();
        environment.setActiveProfiles("rpc");
        var yaml = new ByteArrayResource("easy4j:\n  rpc:\n    server:\n      disabled: true\n".getBytes(StandardCharsets.UTF_8));
        environment.getPropertySources().addFirst(new YamlPropertySourceLoader().load("application-rpc.yml", yaml).get(0));
        SpringRpcServiceProcessor processor = new SpringRpcServiceProcessor();
        processor.setEnvironment(environment);
        DefaultListableBeanFactory registry = new DefaultListableBeanFactory();

        // 确认测试服务本来可被扫描，避免空扫描导致测试误通过。
        var scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RpcService.class, true, true));
        assertTrue(scanner.findCandidateComponents("io.github.lbkones.rpc.integrated.spring").stream()
                .anyMatch(definition -> SampleRpcService.class.getName().equals(definition.getBeanClassName())));

        processor.registerBeanDefinitions(AnnotationMetadata.introspect(RpcTestConfig.class), registry);

        assertFalse(registry.containsBeanDefinition("sampleRpcService"));
    }

    @Test
    void exposesOnlyExportedSpringContractsAcrossBothProtocols() throws Exception {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("rpc", Map.of(
                    "easy4j.rpc.register-type", "none",
                    "easy4j.rpc.server.server-name", "application",
                    "easy4j.rpc.server.port", "0",
                    "easy4j.rpc.server.protocols[0]", "http",
                    "easy4j.rpc.server.protocols[1]", "easy4j")));
            context.register(RpcTestConfig.class);
            context.registerBean(InternalService.class);
            context.refresh();

            SpringIntegrated integration = context.getBean(SpringIntegrated.class);
            RpcServer server = (RpcServer) ReflectionTestUtils.getField(integration, "server");
            EchoContract echo = RpcProxyFactory.getProxy(EchoContract.class, new FilterAttributes()
                    .setServiceName("spring-echo").setUrl("http://127.0.0.1:" + server.getBoundPort()));
            assertEquals("Spring", echo.echo("Spring"));
            var binary = new Host("easy4j://127.0.0.1:" + server.getBoundPort());
            EchoContract binaryEcho = RpcProxyFactory.getProxy(EchoContract.class, new FilterAttributes()
                    .setServiceName("spring-echo").setUrl(binary.toString()));
            assertEquals("Spring", binaryEcho.echo("Spring"));

            var client = RpcClientFactory.getClient();
            var unexported = RpcRequest.of(
                    InternalService.class.getMethod("read"), null, "application");
            assertEquals(RpcResponseStatus.RESOURCE_NOT_FOUND.getCode(),
                    client.sendRequestSync(unexported, binary).getCode());
            assertFalse(context.getBean(InternalService.class).called);

            unexported.serverHandler("missing-handler");
            assertEquals(RpcResponseStatus.SERVER_HANDLER_NOT_FOUND_ERROR.getCode(),
                    client.sendRequestSync(unexported, binary).getCode());
            assertFalse(context.getBean(InternalService.class).called);
        }
    }

    public static class InternalService {
        private boolean called;

        public String read() {
            called = true;
            return "internal";
        }
    }

    @Test
    void supportsDirectClientOnlyContextWithoutListenerOrRegistry() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("rpc", Map.of(
                    "easy4j.rpc.register-type", "none",
                    "easy4j.rpc.server.disabled", "true")));
            context.register(RpcTestConfig.class);
            context.refresh();
            assertNull(ReflectionTestUtils.getField(context.getBean(SpringIntegrated.class), "server"));
            assertTrue(context.getBeansOfType(EchoContract.class).isEmpty());
        }
    }

    /**
     * 验证本地导出通过 RPC 代理执行，并支持同一进程的探活。
     */
    @Test
    void injectsInjvmProxyForExactLocalExport() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("rpc", Map.of(
                    "easy4j.rpc.register-type", "none",
                    "easy4j.rpc.server.port", "0")));
            context.register(RpcTestConfig.class);
            context.registerBean(LocalConsumer.class);
            context.refresh();

            EchoContract proxy = context.getBean(LocalConsumer.class).echo;
            assertTrue(Proxy.isProxyClass(proxy.getClass()));
            assertEquals("local", proxy.echo("local"));
            assertEquals("easy4j.echo:spring-echo:1.0.0",
                    RpcUrlClient.echo("injvm:///spring-echo").getResult());
        }
    }

    /**
     * 验证协议声明冲突在 Spring 启动期间定位到代理字段。
     */
    @Test
    void rejectsDuplicateProtocolAtStartup() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("rpc", Map.of(
                    "easy4j.rpc.register-type", "none", "easy4j.rpc.server.disabled", "true")));
            context.register(RpcTestConfig.class);
            context.registerBean(ConflictingConsumer.class);
            var failure = assertThrows(BeansException.class, context::refresh);
            assertTrue(failure.getMostSpecificCause().getMessage().contains("protocol and URL scheme"));
        }
    }

    /**
     * 引用当前 Spring 应用已经导出的契约。
     */
    static class LocalConsumer {
        /**
         * 本地 RPC 引用。
         */
        @RpcProxy("spring-echo")
        private EchoContract echo;
    }

    /**
     * 用于验证错误配置在创建 Bean 时即被发现。
     */
    static class ConflictingConsumer {
        /**
         * 同时声明协议和 URL scheme 的非法引用。
         */
        @RpcProxy(protocol = "http", url = "http://127.0.0.1:9898")
        private EchoContract echo;
    }

    @RpcService(serviceName = "spring-echo")
    public interface EchoContract {
        String echo(String value);
    }

    public static class EchoProvider implements EchoContract {
        public String echo(String value) {
            return value;
        }
    }

    @EnableEasy4jRpc(basePackage = "io.github.lbkones.rpc.integrated.spring")
    static class RpcTestConfig {
    }

    @RpcService(serviceName = "sample")
    static class SampleRpcService {
    }
}
