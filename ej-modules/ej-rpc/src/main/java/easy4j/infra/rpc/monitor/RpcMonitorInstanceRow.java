package easy4j.infra.rpc.monitor;

import easy4j.infra.dbaccess.dll.DDLField;
import easy4j.infra.dbaccess.dll.DDLTable;
import lombok.Getter;
import lombok.Setter;

/**
 * RPC 服务实例最新状态在关系库中的映射。每个环境的服务实例保存一条采样记录。
 * 由写入端创建和映射实体，字段名、长度和复合键沿用已部署监控表。
 */
@Getter
@Setter
@DDLTable(tableName = "rpc_monitor_instance", ifNotExists = true)
final class RpcMonitorInstanceRow {
    /**
     * 监控环境。
     */
    @DDLField(isPrimary = true, isNotNull = true, dataLength = 64)
    String environment;

    /**
     * 实例导出的服务名。
     */
    @DDLField(name = "service_name", isPrimary = true, isNotNull = true, dataLength = 160)
    String serviceName;

    /**
     * 包含地址和启动标识的实例身份。
     */
    @DDLField(name = "instance_id", isPrimary = true, isNotNull = true, dataLength = 128)
    String instanceId;

    /**
     * 实例对外地址。
     */
    @DDLField(name = "host_name", isNotNull = true, dataLength = 128)
    String hostName;

    /**
     * 实例实际监听的 RPC 端口。
     */
    @DDLField(name = "rpc_port", isNotNull = true)
    Integer rpcPort;

    /**
     * 实例启动时间，单位为纪元毫秒。
     */
    @DDLField(name = "startup_at", isNotNull = true)
    Long startupAt;

    /**
     * 快照采样时间，单位为纪元毫秒。
     */
    @DDLField(name = "sampled_at", isNotNull = true)
    Long sampledAt;

    /**
     * 判断实例失联的时间，单位为纪元毫秒。
     */
    @DDLField(name = "stale_at", isNotNull = true)
    Long staleAt;

    /**
     * 采样时的实例状态。
     */
    @DDLField(name = "node_status", isNotNull = true, dataLength = 16)
    String nodeStatus;

    /**
     * 实例的有效路由权重。
     */
    @DDLField(name = "node_weight", isNotNull = true)
    Integer nodeWeight;

    /**
     * 采样时的连接数。
     */
    @DDLField(name = "connection_count", isNotNull = true)
    Integer connectionCount;

    /**
     * 宿主机 CPU 使用百分比。
     */
    @DDLField(name = "cpu_percent", isNotNull = true)
    Double cpuPercent;

    /**
     * JVM CPU 使用百分比。
     */
    @DDLField(name = "jvm_cpu_percent", isNotNull = true)
    Double jvmCpuPercent;

    /**
     * 宿主机内存使用百分比。
     */
    @DDLField(name = "memory_percent", isNotNull = true)
    Double memoryPercent;

    /**
     * JVM 内存使用百分比。
     */
    @DDLField(name = "jvm_memory_percent", isNotNull = true)
    Double jvmMemoryPercent;

    /**
     * 磁盘使用百分比。
     */
    @DDLField(name = "disk_percent", isNotNull = true)
    Double diskPercent;

    /**
     * 协议列表的显示文本。
     */
    @DDLField(isNotNull = true, dataLength = 256)
    String protocols;

    /**
     * 导出版本的显示文本。
     */
    @DDLField(name = "service_versions", isNotNull = true, dataLength = 512)
    String serviceVersions;
}
