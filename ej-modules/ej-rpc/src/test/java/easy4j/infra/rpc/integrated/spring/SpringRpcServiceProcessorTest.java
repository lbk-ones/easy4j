package easy4j.infra.rpc.integrated.spring;

import easy4j.infra.rpc.integrated.spring.annotations.EnableEasy4jRpc;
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

    @EnableEasy4jRpc(basePackage = "easy4j.infra.rpc.integrated.spring")
    static class RpcTestConfig {
    }

    @RpcService(serviceName = "sample")
    static class SampleRpcService {
    }
}
