package easy4j.infra.rpc.config;

import lombok.Data;

/**
 * Nacos Naming 注册中心配置，对应 easy4j.rpc.registry-nacos。
 * 提供者和消费者通过服务地址、命名空间和分组确定发现范围。
 */
@Data
public class NacosRegistryConfig {
    /**
     * Nacos 服务地址，例如 127.0.0.1:8848。
     */
    private String serverAddr;
    /**
     * Nacos 命名空间 ID。未配置时使用 SDK 的默认命名空间。
     */
    private String namespace;
    /**
     * 节点发现分组，治理策略使用同名分组加 _POLICY 后缀。
     */
    private String group = "EASY4J_RPC";
    /**
     * 启用 Nacos 鉴权时使用的用户名。
     */
    private String username;
    /**
     * 启用 Nacos 鉴权时使用的密码。
     */
    private String password;
    /**
     * Naming 连接状态检查间隔，单位为毫秒。
     */
    private long checkPeriod = 5000;
    /**
     * 启动时等待 Naming 客户端连接可用的最长时间，单位为毫秒。
     */
    private long connectTimeout = 10000;
}
