package easy4j.infra.rpc.monitor.query;

import easy4j.infra.dbaccess.dll.DDLTable;
import lombok.Getter;
import lombok.Setter;

/**
 * 读取调用窗口的 ORM 投影，包含趋势合并所需的时间、实例和计数。
 * 由监控查询数据源加载，供控制台响应组装使用。
 */
@Getter
@Setter
@DDLTable(tableName = "rpc_monitor_window")
final class RpcMonitorWindowView {
    /**
     * 窗口开始时间，单位为纪元毫秒。
     */
    Long startAt;

    /**
     * 调用目标的服务名。
     */
    String serviceName;

    /**
     * 调用观测实例标识。
     */
    String instanceId;

    /**
     * 完成事件数。
     */
    Long callCount;

    /**
     * 成功事件数。
     */
    Long okCount;

    /**
     * 有效耗时样本数。
     */
    Long durationCount;

    /**
     * 有效样本的累计耗时，单位为纳秒。
     */
    Long durationNanos;

    /**
     * 等待响应超时事件数。
     */
    Long timeoutCount;

    /**
     * 确认未发出的事件数。
     */
    Long notSentCount;

    /**
     * 结果未知的事件数。
     */
    Long unknownCount;

    /**
     * 无可用节点的事件数。
     */
    Long noProviderCount;

    /**
     * 执行拒绝事件数。
     */
    Long rejectedCount;

    /**
     * 解码失败事件数。
     */
    Long decodeCount;

    /**
     * 响应写入失败事件数。
     */
    Long writeErrorCount;
}
