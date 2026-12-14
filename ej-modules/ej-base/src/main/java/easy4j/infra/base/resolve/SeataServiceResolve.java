package easy4j.infra.base.resolve;

import easy4j.infra.base.properties.EjSysProperties;
import io.github.lbkones.pure.collection.MapUtil;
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
}
