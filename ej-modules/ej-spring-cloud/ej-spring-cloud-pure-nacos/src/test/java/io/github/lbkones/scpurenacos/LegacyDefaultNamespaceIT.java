package io.github.lbkones.scpurenacos;

import org.junit.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

/**
 * 通过独立宿主复现 Nacos Client 3.2.2 读取 Server 2.2.3 默认空间返回空值的问题。
 * 仅显式选择本测试时连接测试服务端，不写入配置，应用关闭时由模块释放监听。
 */
public class LegacyDefaultNamespaceIT {

    /**
     * 使用默认分组中预先发布的 easy4j-nacos-it.properties，不提供命名空间或客户端版本覆盖。
     * 两次独立启动都应获得远程值，确保上一次容器的关闭不会遗留已失效的订阅。
     */
    @Test
    public void readsDefaultNamespaceOnTwoSuccessiveStarts() {
        Map<String, Object> settings = new HashMap<>();
        settings.put("spring.application.name", "easy4j-nacos-it");
        settings.put("spring.cloud.nacos.config.file-extension", "properties");
        settings.put("spring.cloud.nacos.config.server-addr", System.getenv("NACOS_IT_ADDR"));
        settings.put("spring.cloud.nacos.config.username", System.getenv("NACOS_IT_USERNAME"));
        settings.put("spring.cloud.nacos.config.password", System.getenv("NACOS_IT_PASSWORD"));
        for (Map.Entry<String, Object> setting : settings.entrySet()) {
            assertNotNull(setting.getKey(), setting.getValue());
        }

        /*
         * 每次都从 SpringApplication 入口发现模块，避免直接构造兼容客户端绕过选择条件。
         */
        for (int attempt = 0; attempt < 2; attempt++) {
            SpringApplication app = new SpringApplication(Enabled.class);
            app.setMainApplicationClass(Enabled.class);
            app.setWebApplicationType(WebApplicationType.NONE);
            app.setRegisterShutdownHook(false);
            app.setDefaultProperties(settings);
            try (ConfigurableApplicationContext context = app.run()) {
                assertEquals("loaded", context.getEnvironment().getProperty("probe.legacy"));
            }
        }
    }

    /**
     * 只开启模块提供的配置中心和订阅功能，不手工创建 SDK 客户端。
     */
    @EnableNacosConfigCenter
    static class Enabled {
    }
}
