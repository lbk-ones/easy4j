package io.github.lbkones.scopenfeign.fallback;

import io.github.lbkones.scopenfeign.Easy4jOpenFeignFallbackFactory;
import io.github.lbkones.scopenfeign.EnableEasy4jOpenFeign;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.cloud.openfeign.FeignAutoConfiguration;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.cloud.openfeign.FeignClientFactory;
import org.springframework.context.annotation.Configuration;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * 验证使用 Spring Cloud 自带的 Feign 工厂时，多个客户端不会共享错误的降级接口。
 * 每次测试独立创建父容器，退出回调时一并关闭各客户端子容器。
 */
class FeignFallbackConfigurationTest {

    /**
     * 仅扫描本测试的两个客户端，不启动实际的 HTTP 服务。
     */
    @Configuration(proxyBeanMethods = false)
    @EnableEasy4jOpenFeign
    static class Clients {
    }

    /**
     * 有独立 contextId 的客户端按该标识绑定。
     */
    @FeignClient(name = "shop", contextId = "orders", fallbackFactory = Easy4jOpenFeignFallbackFactory.class)
    interface Orders {
    }

    /**
     * 未声明 contextId 的客户端按服务名绑定。
     */
    @FeignClient(name = "inventory", fallbackFactory = Easy4jOpenFeignFallbackFactory.class)
    interface Inventory {
    }

    /**
     * 同时注册两份通用工厂，验证框架按类型查询时能够返回当前客户端对应的单例和降级代理。
     */
    @Test
    void resolvesEachClientByContextIdOrName() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(FeignAutoConfiguration.class))
                .withUserConfiguration(Clients.class)
                .run(context -> {
                    var clients = context.getBean(FeignClientFactory.class);
                    var orders = clients.getInstance("orders", Easy4jOpenFeignFallbackFactory.class);
                    var inventory = clients.getInstance("inventory", Easy4jOpenFeignFallbackFactory.class);
                    assertSame(context.getBean("orders"), orders);
                    assertSame(context.getBean("inventory"), inventory);
                    assertInstanceOf(Orders.class, orders.create(new IllegalStateException()));
                    assertInstanceOf(Inventory.class, inventory.create(new IllegalStateException()));
                });
    }
}
