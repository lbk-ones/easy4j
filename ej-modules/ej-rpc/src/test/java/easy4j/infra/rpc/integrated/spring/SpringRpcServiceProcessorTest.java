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

import easy4j.infra.rpc.client.RpcProxyFactory;
import easy4j.infra.rpc.domain.FilterAttributes;
import easy4j.infra.rpc.integrated.spring.annotations.EnableEasy4jRpc;
import easy4j.infra.rpc.server.RpcServer;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import java.lang.reflect.Proxy;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import easy4j.infra.rpc.integrated.spring.annotations.RpcService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.type.AnnotationMetadata;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpringRpcServiceProcessorTest {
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
        assertTrue(scanner.findCandidateComponents("easy4j.infra.rpc.integrated.spring").stream()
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
            var binary = new easy4j.infra.rpc.utils.Host("easy4j://127.0.0.1:" + server.getBoundPort());
            EchoContract binaryEcho = RpcProxyFactory.getProxy(EchoContract.class, new FilterAttributes()
                    .setServiceName("spring-echo").setUrl(binary.toString()));
            assertEquals("Spring", binaryEcho.echo("Spring"));

            var client = easy4j.infra.rpc.client.RpcClientFactory.getClient();
            var unexported = easy4j.infra.rpc.domain.RpcRequest.of(
                    InternalService.class.getMethod("read"), null, "application");
            assertEquals(easy4j.infra.rpc.enums.RpcResponseStatus.RESOURCE_NOT_FOUND.getCode(),
                    client.sendRequestSync(unexported, binary).getCode());
            org.junit.jupiter.api.Assertions.assertFalse(context.getBean(InternalService.class).called);

            unexported.serverHandler("missing-handler");
            assertEquals(easy4j.infra.rpc.enums.RpcResponseStatus.SERVER_HANDLER_NOT_FOUND_ERROR.getCode(),
                    client.sendRequestSync(unexported, binary).getCode());
            org.junit.jupiter.api.Assertions.assertFalse(context.getBean(InternalService.class).called);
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
                    easy4j.infra.rpc.client.RpcUrlClient.echo("injvm:///spring-echo").getResult());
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
            var failure = org.junit.jupiter.api.Assertions.assertThrows(org.springframework.beans.BeansException.class, context::refresh);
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
        @easy4j.infra.rpc.integrated.spring.annotations.RpcProxy("spring-echo")
        private EchoContract echo;
    }

    /**
     * 用于验证错误配置在创建 Bean 时即被发现。
     */
    static class ConflictingConsumer {
        /**
         * 同时声明协议和 URL scheme 的非法引用。
         */
        @easy4j.infra.rpc.integrated.spring.annotations.RpcProxy(protocol = "http", url = "http://127.0.0.1:9898")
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

    @EnableEasy4jRpc(basePackage = "easy4j.infra.rpc.integrated.spring")
    static class RpcTestConfig {
    }

    @RpcService(serviceName = "sample")
    static class SampleRpcService {
    }
}
