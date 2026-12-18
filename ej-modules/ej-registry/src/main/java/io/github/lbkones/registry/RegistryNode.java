package io.github.lbkones.registry;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.github.lbkones.pure.core.Assert;
import io.github.lbkones.pure.net.NetUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;

import java.util.Map;
import java.util.Set;

/**
 * 不可变的节点声明或发现快照。一个节点可同时发布多个服务名，
 * 由上层模块解释元数据中的负载和业务指标。实例可以安全地跨线程共享。
 */
@Getter
@Schema(description = "命名空间内的服务节点")
public final class RegistryNode {

    /**
     * 注册存储中已发布的 JSON 字段名。节点声明和后端快照共用同一格式，保留旧版本的心跳键名。
     */
    private static final String NODE_ID_PROPERTY = "nodeId";
    private static final String HOST_PROPERTY = "host";
    private static final String PORT_PROPERTY = "port";
    private static final String SERVICES_PROPERTY = "services";
    private static final String METADATA_PROPERTY = "metadata";
    private static final String HEARTBEAT_TIME_PROPERTY = "heartbeatTime";
    private static final String ENABLED_PROPERTY = "enabled";

    /**
     * 首次发布前没有真实心跳时间，使用零值标识尚未续租的声明。
     */
    private static final long NO_HEARTBEAT = 0L;

    @Schema(description = "节点唯一编号，重启后沿用相同编号可继承启停策略")
    private final String nodeId;

    @Schema(description = "服务对外公布的主机名或 IP 地址")
    private final String host;

    @Schema(description = "服务端口")
    private final int port;

    @Schema(description = "本节点提供的服务名集合")
    private final Set<String> services;

    @Schema(description = "随心跳整体替换的业务指标")
    private final Map<String, String> metadata;

    @Schema(description = "最近心跳的 Unix 时间戳，单位毫秒，尚未注册时为零")
    private final long heartbeatTime;

    @Schema(description = "当前管理策略是否允许分发")
    private final boolean enabled;

    /**
     * 创建心跳声明，实际心跳时间和启停状态由注册中心决定。
     *
     * @param nodeId 非空稳定节点编号
     * @param host 其他进程可访问的非空主机地址
     * @param port 监听端口，范围 1 至 65535
     * @param services 待发布的服务名称集合，至少包含一个非空名称
     * @param metadata 负载等扩展信息，允许为空，键值不允许为 null
     * @throws IllegalArgumentException 地址、端口、编号或服务名不合法
     */
    public RegistryNode(String nodeId, String host, int port, Set<String> services, Map<String, String> metadata) {
        this(nodeId, host, port, services, metadata, NO_HEARTBEAT, true);
    }

    /**
     * 从后端恢复节点快照，复制调用方集合以防止外部更改已发布的路由。
     *
     * @param nodeId 非空稳定节点编号
     * @param host 其他进程可访问的非空主机地址
     * @param port 监听端口，范围 1 至 65535
     * @param services 待发布的服务名称集合，至少包含一个非空名称
     * @param metadata 负载等扩展信息，允许为空，键值不允许为 null
     * @param heartbeatTime 最近一次续租的毫秒时间戳，首次声明时为零
     * @param enabled 管理端是否允许该节点接收新请求
     * @throws IllegalArgumentException 地址、端口、编号或服务名不合法
     */
    @JsonCreator
    public RegistryNode(
            @JsonProperty(NODE_ID_PROPERTY) String nodeId,
            @JsonProperty(HOST_PROPERTY) String host,
            @JsonProperty(PORT_PROPERTY) int port,
            @JsonProperty(SERVICES_PROPERTY) Set<String> services,
            @JsonProperty(METADATA_PROPERTY) Map<String, String> metadata,
            @JsonProperty(HEARTBEAT_TIME_PROPERTY) long heartbeatTime,
            @JsonProperty(ENABLED_PROPERTY) boolean enabled
    ) {
        this.nodeId = Assert.notBlank(nodeId, "nodeId 不能为空");
        this.host = Assert.notBlank(host, "host 不能为空");
        Assert.isTrue(port > 0 && NetUtil.isValidPort(port), "port 必须在 1 至 65535 之间");
        Assert.notEmpty(services, "services 不能为空");
        Assert.isTrue(services.stream().noneMatch(StrUtil::isBlank), "服务名不能为空");
        this.port = port;
        this.services = Set.copyOf(services);
        this.metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
        this.heartbeatTime = heartbeatTime;
        this.enabled = enabled;
    }
}
