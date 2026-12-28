package io.github.lbkones.scpurenacos;

import org.junit.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.time.Duration;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/**
 * 使用宿主 Spring Boot 的环境和绑定器验证独立客户端的连接简写及订阅项。
 * 每次只解析本地属性，不创建 Nacos 客户端。
 */
public class NacosStandPropertiesTest {

    /**
     * 在各版本宿主中核对默认窗口、YAML 数字和带单位的时长。
     * 负数应在建立连接前被拒绝，关闭配置中心时则不使用该参数。
     */
    @Test
    public void bindsStartupRetryTimeoutBeforeRemoteAccess() {
        String key = "spring.cloud.nacos.config.startup-retry-timeout";
        Map<String, Object> settings = new HashMap<>();
        assertEquals(Duration.ofSeconds(15), parse(settings).getStartupRetryTimeout());
        settings.put(key, 0);
        assertEquals(Duration.ZERO, parse(settings).getStartupRetryTimeout());
        settings.put(key, "750");
        assertEquals(Duration.ofMillis(750), parse(settings).getStartupRetryTimeout());
        settings.put(key, "250ms");
        assertEquals(Duration.ofMillis(250), parse(settings).getStartupRetryTimeout());
        settings.put(key, "-1s");
        assertTrue(assertThrows(IllegalArgumentException.class, () -> parse(settings)).getMessage().contains(key));
        settings.put("spring.cloud.nacos.config.enabled", false);
        assertFalse(parse(settings).isConfigEnabled());
    }

    /**
     * 旧版服务端的默认配置保存在空租户下。未指定或显式使用 public 时均由客户端
     * 决定协议默认值，自定义命名空间则必须原样传递，避免读到其他空间的配置。
     */
    @Test
    public void delegatesPublicNamespaceToClientWithoutChangingCustomIds() {
        Map<String, Object> settings = new HashMap<>();
        settings.put("spring.cloud.nacos.config.server-addr", "localhost:8848");
        String namespace = "spring.cloud.nacos.config.namespace";
        for (String value : Arrays.asList(null, " ", "public", "tenant-orders")) {
            if (value != null) {
                settings.put(namespace, value);
            }
            NacosStandProperties parsed = parse(settings);
            boolean custom = "tenant-orders".equals(value);
            assertEquals(custom ? "tenant-orders" : "public", parsed.getNacosConfigNamespace());
            assertEquals(custom ? "tenant-orders" : "",
                    NacosConfigLoader.buildNacosProperties(parsed).getProperty("namespace"));
        }
    }

    /**
     * 通用连接串覆盖通用分项凭据。专用分项凭据和地址简写继续按字段覆盖，
     * 不允许原生专用地址从未使用的简写中继承凭据。
     */
    @Test
    public void resolvesAddressesAndCredentialsInPriorityOrder() {
        Map<String, Object> settings = new HashMap<>();
        settings.put("spring.cloud.nacos.username", "default-user");
        settings.put("spring.cloud.nacos.password", "default-password");
        settings.put("spring.cloud.nacos.server-addr", "  host-a:8848,host-b:8848  @common:pass@word:1 ");
        NacosStandProperties common = parse(settings);
        assertEquals("host-a:8848,host-b:8848", common.getNacosConfigServerAddr());
        assertEquals("common", common.getNacosConfigUsername());
        assertEquals("pass@word:1 ", common.getNacosConfigPassword());
        assertFalse(common.toString().contains("pass@word"));

        settings.put("spring.cloud.nacos.config.username", "reader");
        settings.put("spring.cloud.nacos.config.password", "config-password");
        settings.put("easy4j.nacos-config-url", "alias:8848@:token:a@b ");
        NacosStandProperties alias = parse(settings);
        assertEquals("alias:8848", alias.getNacosConfigServerAddr());
        assertEquals("reader", alias.getNacosConfigUsername());
        assertEquals("token:a@b ", alias.getNacosConfigPassword());

        settings.put("spring.cloud.nacos.config.server-addr", "native:8848");
        settings.put("easy4j.nacos-config-url", "@unusable:secret");
        NacosStandProperties nativeAddress = parse(settings);
        assertEquals("native:8848", nativeAddress.getNacosConfigServerAddr());
        assertEquals("reader", nativeAddress.getNacosConfigUsername());
        assertEquals("config-password", nativeAddress.getNacosConfigPassword());
    }

    /**
     * 连接简写可以只指定密码或显式清空密码。缺少地址必须拒绝且异常不得回显凭据。
     */
    @Test
    public void distinguishesMissingAndEmptyPasswords() {
        Map<String, Object> settings = new HashMap<>();
        settings.put("spring.cloud.nacos.server-addr", "localhost:8848@user:default-password");
        settings.put("spring.cloud.nacos.config.server-addr", "remote:8848@token");
        assertEquals("token", parse(settings).getNacosConfigPassword());
        settings.put("spring.cloud.nacos.config.server-addr", "remote:8848@");
        assertEquals("default-password", parse(settings).getNacosConfigPassword());
        settings.put("spring.cloud.nacos.config.server-addr", "remote:8848@reader:");
        NacosStandProperties empty = parse(settings);
        assertEquals("reader", empty.getNacosConfigUsername());
        assertEquals("", empty.getNacosConfigPassword());
        settings.put("spring.cloud.nacos.config.server-addr", "  @reader:secret");
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class, () -> parse(settings));
        assertFalse(failure.getMessage().contains("secret"));
    }

    /**
     * 短文件名后可跟多个查询选项。按问号后的完整文本解析，分组重复时保留首值。
     */
    @Test
    public void keepsImportOptionsAndResolvesNamePlaceholders() {
        Map<String, Object> settings = new HashMap<>();
        settings.put("test.prefix", "dev-");
        settings.put("test.suffix", "-blue");
        settings.put("spring.config.import",
                "classpath:local.yml,optional:nacos:a.yml?group=APP&group=OTHER&refreshEnabled=false,nacos:b");
        List<NacosStandProperties.DataId> items = parse(settings).getDataIds();
        assertEquals(2, items.size());
        assertEquals("dev-a-blue.yml", items.get(0).getDataId());
        assertEquals("APP", items.get(0).getGroup());
        assertEquals("false", items.get(0).getQueryMap().get("refreshEnabled"));
        assertEquals("dev-b-blue", items.get(1).getDataId());
        assertEquals("DEFAULT_GROUP", items.get(1).getGroup());
        assertTrue(items.get(1).getQueryMap().isEmpty());
    }

    /**
     * 旧版共享列表和两组扩展属性可同时存在。保留来源顺序和重复名称，
     * 刷新白名单在各组独立的刷新开关之后生效。
     */
    @Test
    public void bindsLegacySharedAndExtensionSettings() {
        Map<String, Object> settings = new HashMap<>();
        settings.put("spring.application.name", "orders");
        settings.put("spring.cloud.nacos.config.file-extension", "properties");
        settings.put("spring.cloud.nacos.config.shared-configs[0].data-id", "shared.yml");
        settings.put("spring.cloud.nacos.config.shared-configs[0].group", "COMMON");
        settings.put("spring.cloud.nacos.config.ext-config[0].data-id", "legacy.yml");
        settings.put("spring.cloud.nacos.config.extension-configs[0].data-id", "extension.yml");
        settings.put("spring.cloud.nacos.config.extension-configs[0].refresh", "true");
        settings.put("spring.cloud.nacos.config.shared-dataids", "shared.yml,,extra.yml");
        settings.put("spring.cloud.nacos.config.refreshable-dataids", "shared.yml");
        NacosStandProperties properties = parse(settings);
        assertTrue(properties.isConfigEnabled());
        assertTrue(properties.isCloudRefreshEnabled());
        assertEquals("public", properties.getNacosConfigNamespace());
        List<NacosStandProperties.DataId> items = properties.getDataIds();
        assertEquals(Arrays.asList("orders.properties", "shared.yml", "legacy.yml", "extension.yml",
                        "shared.yml", "extra.yml"),
                items.stream().map(NacosStandProperties.DataId::getDataId).collect(Collectors.toList()));
        assertEquals("COMMON", items.get(1).getGroup());
        assertEquals("true", items.get(1).getQueryMap().get("refreshEnabled"));
        assertEquals("false", items.get(2).getQueryMap().get("refreshEnabled"));
        assertEquals("true", items.get(3).getQueryMap().get("refreshEnabled"));
        assertNull(items.get(4).getGroup());
        assertEquals("true", items.get(4).getQueryMap().get("refreshEnabled"));
    }

    /**
     * 显式指定启用注解并移除进程环境变量及 JVM 参数，确保只解析用例提供的配置。
     *
     * @param settings 当前用例的属性表
     * @return 本轮解析结果
     */
    private NacosStandProperties parse(Map<String, Object> settings) {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().addFirst(new MapPropertySource("test", settings));
        SpringApplication application = new SpringApplication(Enabled.class);
        application.setMainApplicationClass(Enabled.class);
        return NacosStandProperties.parse(environment, application);
    }

    /**
     * 未配置前后缀时保持默认名称，配置时通过环境解析占位符。
     */
    @EnableNacosConfigCenter(dataIdPrefix = "${test.prefix:}", dataIdSuffix = "${test.suffix:}")
    static class Enabled {
    }
}
