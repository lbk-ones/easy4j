package easy4j.infra.rpc.integrated.spring;

import easy4j.infra.rpc.client.RpcProxyFactory;
import easy4j.infra.rpc.domain.FilterAttributes;
import easy4j.infra.rpc.integrated.spring.annotations.EnableEasy4jRpc;
import easy4j.infra.rpc.server.RpcServer;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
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
