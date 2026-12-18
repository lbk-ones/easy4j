package io.github.lbkones.seatadubbo3;

import io.github.lbkones.base.resolve.SeataServiceResolve;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.EnvironmentPostProcessor;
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
            String registry = StrUtil.firstNonBlank(environment.getProperty("seata.registry.type"),
                    settings.getSeataRegistryType(), StrUtil.isNotBlank(settings.getSeataNacosUrl()) ? "nacos" : "file");
            defaults.put("seata.application-id", StrUtil.firstNonBlank(
                    environment.getProperty("dubbo.application.name"),
                    environment.getProperty(SysConstant.SPRING_SERVER_NAME), settings.getServerName()));
            defaults.putAll(SeataServiceResolve.defaults(environment, settings, registry));
            defaults.put("seata.enable-auto-data-source-proxy", false);
            defaults.put("seata.data-source-proxy-mode", "AT");
            defaults.put("seata.tcc.fence.log-table-name", "sys_tcc_fence_log");
            defaults.put("seata.client.rm.table-meta-check-enable", false);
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
