package easy4j.module.seatadubbo3;

import easy4j.infra.base.properties.EjSysProperties;
import easy4j.infra.base.properties.NacosPropetiesParse;
import easy4j.infra.base.starter.env.Easy4j;
import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.util.Map;

/**
 * 在 DNS 加载远程配置并补齐应用名后为独立引入的 Seata 客户端设置启动参数。
 * 仅操作当前 Spring 环境，客户端、事务扫描器和数据源代理均由 Seata 管理。
 */
@Order(15)
public class SeataEnvironment implements EnvironmentPostProcessor {

    private static final String DEFAULTS = "easy4j-seata-dubbo3";
    private static final String FILTERS = "easy4j-seata-filters";

    /**
     * 缺省关闭原生 Starter 的自动启用行为。启用时由原生键覆盖 Easy4j 简写，
     * 按实际事务组生成集群映射，并合并两端的 Dubbo 过滤器。
     *
     * @param environment 本次应用环境，已包含本地和远端配置
     * @param application 当前启动实例，不持有其引用
     */
    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        /*
         * 同一环境再次准备时先撤销旧的派生值，避免将上轮生成的地址误认为原生配置。
         */
        var sources = environment.getPropertySources();
        sources.remove(DEFAULTS);
        sources.remove(FILTERS);
        var settings = Easy4j.getEjSysPropertiesFromEnv(environment);
        boolean enabled = environment.getProperty("seata.enabled", Boolean.class, settings.isSeataEnable());
        Map<String, Object> defaults = MapUtil.newLinkedHashMap();
        defaults.put("seata.enabled", enabled);
        if (enabled) {
            String group = environment.getProperty("seata.tx-service-group", settings.getSeataTxGroup());
            String cluster = environment.getProperty("seata.registry.nacos.cluster", settings.getSeataNacosCluster());
            String registry = StrUtil.firstNonBlank(environment.getProperty("seata.registry.type"),
                    settings.getSeataRegistryType(), StrUtil.isNotBlank(settings.getSeataNacosUrl()) ? "nacos" : "file");
            defaults.put("seata.application-id", StrUtil.firstNonBlank(
                    environment.getProperty("dubbo.application.name"),
                    environment.getProperty(SysConstant.SPRING_SERVER_NAME), settings.getServerName()));
            defaults.put("seata.tx-service-group", group);
            defaults.put("seata.service.vgroup-mapping." + group, cluster);
            defaults.put("seata.enable-auto-data-source-proxy", false);
            defaults.put("seata.data-source-proxy-mode", "AT");
            defaults.put("seata.tcc.fence.log-table-name", "sys_tcc_fence_log");
            defaults.put("seata.client.rm.table-meta-check-enable", false);
            defaults.put("seata.registry.type", registry);
            if ("nacos".equalsIgnoreCase(registry)) {
                defaults.put("seata.registry.nacos.cluster", cluster);
                nacos(environment, settings, defaults);
            }
            /*
             * 应用自定义的过滤器链必须保留。只有合并后的两个键需要优先于原始列表，
             * 其余参数均作为低优先级默认值，避免覆盖原生的事务配置。
             */
            Map<String, Object> filters = MapUtil.newLinkedHashMap();
            appendFilter(environment, filters, "dubbo.consumer.filter", "ejSeataConsumer");
            appendFilter(environment, filters, "dubbo.provider.filter", "ejSeataProvider");
            sources.addFirst(new MapPropertySource(FILTERS, filters));
        }
        defaults.values().removeIf(value -> value == null);
        sources.addLast(new MapPropertySource(DEFAULTS, defaults));
    }

    /**
     * 协调器优先使用专用连接，未设置的字段沿用公共 Nacos 配置。
     * 显式原生地址由应用管理凭据，避免把公共密码附加到其他集群。
     *
     * @param environment 提供原生配置和公共连接的应用环境
     * @param settings 统一绑定的 Seata 简写
     * @param defaults 本次生成的低优先级属性
     */
    private void nacos(ConfigurableEnvironment environment, EjSysProperties settings, Map<String, Object> defaults) {
        var common = NacosPropetiesParse.build(environment, false);
        String prefix = "seata.registry.nacos.";
        defaults.put(prefix + "application", "seata-server");
        defaults.put(prefix + "namespace", common.getNacosNamespace());
        defaults.put(prefix + "group", StrUtil.firstNonBlank(
                environment.getProperty(SysConstant.EASY4J_SEATA_NACOS_GROUP),
                common.getNacosGroup(), settings.getSeataNacosGroup()));
        if (environment.containsProperty(prefix + "server-addr")) {
            return;
        }
        ConnectionString registry = ConnectionString.parse(settings.getSeataNacosUrl())
                .withDefaults(common.getNacosUsername(), common.getNacosPassword());
        String address = StrUtil.firstNonBlank(registry.url(), common.getNacosUrl());
        defaults.put(prefix + "server-addr", StrUtil.removePrefix(address, "nacos://"));
        defaults.put(prefix + "username", registry.username());
        defaults.put(prefix + "password", registry.password());
    }

    /**
     * 补充当前角色的 SPI 名称，尊重已显式加入或通过负号排除的过滤器。
     *
     * @param environment 读取既有过滤器链的环境
     * @param filters 存放合并后配置的映射
     * @param key 消费端或提供端过滤器键
     * @param name 本模块登记的 Dubbo SPI 名称
     */
    private void appendFilter(ConfigurableEnvironment environment, Map<String, Object> filters,
                              String key, String name) {
        var names = StrUtil.splitFields(environment.getProperty(key), SP.COMMA);
        names.replaceAll(String::strip);
        names.removeIf(String::isEmpty);
        if (!names.contains(name) && !names.contains("-" + name)) {
            names.add(name);
        }
        filters.put(key, String.join(SP.COMMA, names));
    }
}
