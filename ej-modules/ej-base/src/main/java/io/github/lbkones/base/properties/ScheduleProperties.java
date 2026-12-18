package io.github.lbkones.base.properties;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.NestedConfigurationProperty;

/**
 * 统一绑定 easy4j.schedule 下的调度配置，每个应用在启动时读取一次。
 * 任务级分发开关和处理器名由配置中心按任务键独立订阅。
 */
@Getter
@Setter
public class ScheduleProperties {

    /**
     * TCP 监听端口的最大合法值。
     */
    public static final int MAX_PORT = 65535;

    /**
     * 中心管理触发器并可本地执行，工作节点只接收任务。
     */
    public enum Role {
        CENTER, WORKER
    }

    /**
     * 默认作为中心运行，未启用分发时无需远程节点。
     */
    private Role role = Role.CENTER;

    /**
     * 允许任务打印执行起止日志，单个任务可通过注解进一步禁用。
     */
    private boolean printLog = true;

    /**
     * 重启同步时清理由本应用移除的注解任务，保留动态任务和其他触发器。
     */
    private boolean restartCheckDelete = true;

    /**
     * Worker 发现后端，默认 JDBC，支持 NACOS，与业务 RPC 的 register-type 独立。
     */
    private String registerType = "JDBC";

    /**
     * 复用统一 Naming 连接模型，未指定的连接项继承应用启动时的 Nacos 注册配置。缺省分组隔离业务 RPC 与调度节点。
     */
    @NestedConfigurationProperty
    private RpcProperties.Nacos registryNacos = new RpcProperties.Nacos("EASY4J_SCHEDULE");

    /**
     * 共享同一注册库的中心和工作节点必须使用相同的命名空间。
     */
    private String namespace = "easy4j-schedule";

    /**
     * 节点唯一标识，留空按本机地址和实际监听端口生成。
     */
    private String nodeId;

    /**
     * 对端可访问的主机名或 IP，留空时选择本机地址。
     */
    private String host;

    /**
     * 中心和 Worker 共用的调度 RPC 默认端口，同机部署时仅需覆盖冲突端。0 表示由系统分配，独立于应用业务 RPC 端口。
     */
    private int port = 19010;

    /**
     * 注册中心心跳周期，单位毫秒，租期取三个周期。
     */
    private long heartbeatMillis = 5000;

    /**
     * 分发请求受理及结果回传的单次 RPC 超时，单位毫秒。
     */
    private long rpcTimeoutMillis = 3000;

    /**
     * 单个工作节点可同时运行的处理器数量，超过容量时拒绝新请求。
     */
    private int workerThreads = 32;

    /**
     * 中心允许等待回传的最大流水数，超过后拒绝新的远程分发，避免回传故障耗尽内存。
     */
    private int maxPending = 65536;

    /**
     * 单个远程分片批次允许同时等待结果的最大片数。实际并发还受 Worker 容量和中心总额度限制。
     */
    private int shardMaxInFlight = 128;

    /**
     * 所有节点都明确未受理时，重新发现节点并重试当前片的次数。零表示不重试。
     * 已受理、结果不明、执行失败或等待超时的片均不自动重发。
     */
    private int shardRetryLimit = 3;

    /**
     * 明确拒绝后的首次退避基数，单位毫秒。后续按指数增长并叠加随机抖动，最长五秒。
     */
    private int shardRetryDelayMillis = 100;

    /**
     * 一个批次内连续出现多少次失败、超时或最终拒绝后停止派发新片，零表示关闭。
     */
    private int shardFailureThreshold = 32;

    /**
     * 每隔多少个逻辑编号保留一片的普通执行明细。默认逐片记录，失败终态不参与采样。
     */
    private int shardHistorySample = 1;

    /**
     * 等待远程完成的时限，单位毫秒。超时后只标记，不强杀业务线程。
     */
    private long timeoutMillis = 1800000;

    /**
     * 执行明细保留天数，非正值关闭过期清理。
     */
    private int retentionDays = 30;

    /**
     * 本地明细写入或远程回传队列可容纳的事件数。
     */
    private int queueCapacity = 8192;
}
