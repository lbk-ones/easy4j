package easy4j.infra.rpc.config;

import cn.hutool.core.util.StrUtil;
import easy4j.infra.base.properties.RpcProperties;
import easy4j.infra.rpc.integrated.IntegratedFactory;
import lombok.Data;
import easy4j.infra.rpc.enums.SerializableType;
import java.util.List;

@Data
public class E4jServerConfig {
    /**
     * 使用统一默认值创建可独立使用的提供方配置。
     */
    public E4jServerConfig() {
        this(new RpcProperties.Server());
    }

    /**
     * 复制监听设置并解析序列化器名称，供 RPC 服务端使用。
     *
     * @param properties 统一绑定的提供方配置
     */
    E4jServerConfig(RpcProperties.Server properties) {
        disabled = properties.isDisabled();
        serverName = properties.getServerName();
        port = properties.getPort();
        protocols = properties.getProtocols();
        serializations = properties.getSerializations().stream()
                .map(name -> E4jRpcConfig.enumValue(SerializableType.class, name)).toList();
        soReuseAddr = properties.isSoReuseAddr();
        soBackLog = properties.getSoBackLog();
        weight = properties.getWeight();
        heartInfoReportFixRateMilli = properties.getHeartInfoReportFixRateMilli();
        heartDeathFixRateMilli = properties.getHeartDeathFixRateMilli();
    }

    /**
     * 是否禁用服务端,禁用之后不再向外提供服务
     */
    private boolean disabled;

    /**
     * 服务名称
     */
    private String serverName;

    /**
     * 要监听的端口
     */
    private Integer port;

    /**
     * 同一监听端口启用的协议列表，按配置顺序识别连接首包。
     */
    private List<String> protocols;

    /**
     * Easy4j 端点允许请求使用的序列化器。
     */
    private List<SerializableType> serializations;

    /**
     * 是否允许端口复用（解决端口占用 “TIME_WAIT” 状态导致的启动失败）
     */
    private boolean soReuseAddr;

    /**
     * 服务端半连接大小
     */
    private Integer soBackLog;

    /**
     * 基础权重
     */
    private Integer weight;

    /**
     * 心跳上报间隔时间，默认5秒
     */
    private Long heartInfoReportFixRateMilli;

    /**
     * 心跳死亡时间
     */
    private Long heartDeathFixRateMilli;

    public String getServerName() {
        if(StrUtil.isBlank(serverName)){
            return IntegratedFactory.getRpcConfig().get("spring.application.name");
        }
        return serverName;
    }

}
