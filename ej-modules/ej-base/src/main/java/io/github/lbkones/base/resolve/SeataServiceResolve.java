package io.github.lbkones.base.resolve;

import io.github.lbkones.base.properties.EjSysProperties;
import io.github.lbkones.base.properties.NacosPropetiesParse;
import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.text.StrUtil;
import org.springframework.core.env.Environment;

import java.util.Map;

/**
 * 为 Dubbo 和 Spring Cloud 的 Seata 客户端生成同一套事务组、集群和直连地址默认值。
 * 只依赖当前应用的配置，既不创建 TC 连接，也不在应用之间共享地址。
 */
public final class SeataServiceResolve {

    /**
     * 仅提供启动阶段的配置转换。
     */
    private SeataServiceResolve() {
    }

    /**
     * 先选择事务组，再通过原生映射或集群简写确定 grouplist 的动态后缀。
     * 调用方将结果放在应用配置之后，使原生地址继续优先。
     *
     * @param environment 当前启动环境，包含已载入的远程配置
     * @param settings 本次绑定的 Easy4j 参数
     * @param registry 当前模块确定的注册方式，仅 file 使用直连地址
     * @return 本次启动独享的低优先级 Seata 属性
     */
    public static Map<String, String> defaults(Environment environment, EjSysProperties settings, String registry) {
        String group = StrUtil.firstNonBlank(environment.getProperty("seata.tx-service-group"),
                settings.getSeataTxGroup());
        String mapping = "seata.service.vgroup-mapping." + group;
        String cluster = StrUtil.firstNonBlank(environment.getProperty(mapping),
                environment.getProperty("seata.service.vgroupMapping." + group),
                environment.getProperty("seata.registry.nacos.cluster"), settings.getSeataNacosCluster());
        Map<String, String> properties = MapUtil.newLinkedHashMap();
        properties.put("seata.registry.type", registry);
        properties.put("seata.tx-service-group", group);
        properties.put(mapping, cluster);
        if ("nacos".equalsIgnoreCase(registry)) {
            addNacosDefaults(environment, settings, properties);
        }
        if (!"file".equalsIgnoreCase(registry)) {
            return properties;
        }

        /*
         * 只在启动时决定键名。通过 Spring 占位符引用地址，避免把启动时的环境变量
         * 或远端地址永久复制到派生属性中。保留逗号分隔的多节点列表。
         */
        String prefix = "seata.service.grouplist.";
        if (StrUtil.isNotBlank(settings.getSeataTcUrl())) {
            properties.put(prefix + cluster, "${" + SysConstant.EASY4J_SEATA_TC_URL + ":}");
        }
        settings.getSeataGrouplist().forEach((name, address) -> {
            if (StrUtil.isNotBlank(name) && StrUtil.isNotBlank(address)) {
                properties.put(prefix + name, "${" + SysConstant.EASY4J_SEATA_GROUPLIST + "." + name + ":}");
            }
        });
        return properties;
    }

    /**
     * 为 Cloud 与 Dubbo 统一解析协调器的注册连接。专用分组优先于业务公共组，
     * 应用显式配置了原生地址时由应用提供凭据。
     *
     * @param environment 当前应用环境，供区分用户配置和属性对象的默认值
     * @param settings 本次启动的事务简写配置
     * @param properties 事务模块的低优先级默认值，不允许写入空对象
     */
    private static void addNacosDefaults(Environment environment, EjSysProperties settings,
                                         Map<String, String> properties) {
        var common = NacosPropetiesParse.build(environment, false);
        String prefix = "seata.registry.nacos.";
        properties.put(prefix + "cluster", settings.getSeataNacosCluster());
        properties.put(prefix + "application", "seata-server");
        properties.put(prefix + "namespace", common.getNacosNamespace());
        properties.put(prefix + "group", StrUtil.firstNonBlank(
                environment.getProperty(SysConstant.EASY4J_SEATA_NACOS_GROUP),
                common.getNacosGroup(), settings.getSeataNacosGroup()));
        /*
         * 原生地址可能属于另一个集群。仅 Easy4j 连接简写沿用已有的公共凭据回填顺序。
         * Cloud 将结果合并进 Properties，匿名集群的空值必须在合并前移除。
         */
        if (!environment.containsProperty(prefix + "server-addr")) {
            ConnectionString registry = ConnectionString.parse(settings.getSeataNacosUrl())
                    .withDefaults(common.getNacosUsername(), common.getNacosPassword());
            String address = StrUtil.firstNonBlank(registry.url(), common.getNacosUrl());
            properties.put(prefix + "server-addr", StrUtil.removePrefix(address, "nacos://"));
            properties.put(prefix + "username", registry.username());
            properties.put(prefix + "password", registry.password());
        }
        properties.values().removeIf(value -> value == null);
    }
}
