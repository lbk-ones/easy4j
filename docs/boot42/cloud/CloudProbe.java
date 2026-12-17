package io.github.lbkones.probe;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.SpringBootVersion;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.ConfigurableApplicationContext;

import java.util.List;

/**
 * 独立启动上游 Cloud Starter，区分组件自身与 Easy4j 集成层的兼容问题。
 * 入口只在本地回环地址监听，退出时关闭本次创建的上下文和 Web 服务器。
 */
@SpringBootConfiguration
@EnableAutoConfiguration
public class CloudProbe {

    /**
     * 在 Java 17 下启动当前类路径中的组件并输出实际装配的 Bean。
     * 仅允许在隔离环境以验证脚本指定的参数运行。
     *
     * @param args 隔离服务注册、远程配置、事务通信的 Spring Boot 参数
     * @throws IllegalStateException 未使用 Java 17 或缺少必需的组件时抛出
     */
    public static void main(String[] args) {
        if (Runtime.version().feature() != 17) {
            throw new IllegalStateException("请使用 Java 17 执行兼容性验证");
        }
        System.out.println("Java " + Runtime.version() + " / Boot " + SpringBootVersion.getVersion());
        try (ConfigurableApplicationContext context = SpringApplication.run(CloudProbe.class, args)) {
            /*
             * 启动成功仍可能是自动配置被条件过滤，输出关键组件供核对。
             */
            for (String name : List.of("compositeCompatibilityVerifier", "feignContext", "nacosServiceDiscovery")) {
                if (!context.containsBean(name)) {
                    throw new IllegalStateException("缺少必需的组件 " + name);
                }
                System.out.println(name);
            }
            for (String name : List.of("sentinelGatewayFilter", "globalTransactionScanner", "seataFeignRequestInterceptor")) {
                System.out.println(name + "=" + context.containsBean(name));
            }
            System.out.println("CLOUD_PROBE_OK");
        }
    }
}
