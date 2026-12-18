package io.github.lbkones.scastarter.example.transaction;

import io.github.lbkones.base.starter.Easy4JStarter;
import org.apache.seata.spring.annotation.GlobalTransactionScanner;
import org.apache.seata.spring.boot.autoconfigure.StarterConstants;
import org.apache.seata.spring.boot.autoconfigure.properties.config.ConfigProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 验证类路径中已有 Seata 的服务仍能关闭事务，完全离线启动。
 * 使用随机回环端口和内存库，测试结束时关闭应用上下文。
 */
class SeataDisabledTest {

    /**
     * 复现 Seata 在禁用时仍提前解析配置类型的场景。未指定配置来源时，
     * 应由启动扩展登记原生属性类型，并保持全局事务扫描器关闭。
     */
    @Test
    void startsWithoutTransactionCoordinator() {
        /*
         * 不提供 seata.config.type 或 TC 地址，确保启动不依赖部署环境的补充配置。
         */
        try (var context = SpringApplication.run(Application.class,
                "--server.address=127.0.0.1", "--server.port=0",
                "--easy4j.server-name=transactions-disabled",
                "--easy4j.nacos-config-enable=false", "--easy4j.nacos-discovery-enable=false",
                "--spring.cloud.sentinel.enabled=false", "--easy4j.disabled.db.autoddl=true",
                "--easy4j.seata-enable=false", "--seata.enabled=false",
                "--easy4j.data-source-url=jdbc:h2:mem:transactions_disabled@sa:",
                "--logging.level.root=WARN")) {
            assertSame(ConfigProperties.class, StarterConstants.PROPERTY_BEAN_MAP.get(StarterConstants.CONFIG_PREFIX));
            assertTrue(context.getBeansOfType(GlobalTransactionScanner.class).isEmpty());
        }
    }

    /**
     * 按 SCA 应用的标准入口装配，使用独立包避免扫描其他测试应用。
     */
    @Easy4JStarter
    static class Application {
    }
}
