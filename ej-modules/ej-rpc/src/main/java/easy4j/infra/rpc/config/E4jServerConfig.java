package easy4j.infra.rpc.config;

import cn.hutool.core.util.StrUtil;
import easy4j.infra.rpc.integrated.IntegratedFactory;
import lombok.Data;
import easy4j.infra.rpc.enums.SerializableType;
import java.util.Collections;
import java.util.List;

@Data
public class E4jServerConfig {

    /**
     * 是否禁用服务端,禁用之后不再向外提供服务
     */
    private boolean disabled = false;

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
    private List<String> protocols = Collections.singletonList("easy4j");

    /**
     * Easy4j 端点允许请求使用的序列化器。
     */
    private List<SerializableType> serializations = List.of(
            SerializableType.KRYO, SerializableType.HESSION, SerializableType.JACKSON);

    /**
     * 是否允许端口复用（解决端口占用 “TIME_WAIT” 状态导致的启动失败）
     */
    private boolean soReuseAddr = true;

    /**
     * 服务端半连接大小
     */
    private Integer soBackLog = 2048;

    /**
     * 基础权重
     */
    private Integer weight = 1;

    /**
     * 心跳上报间隔时间，默认5秒
     */
    private Long heartInfoReportFixRateMilli = 5 * 1000L;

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
