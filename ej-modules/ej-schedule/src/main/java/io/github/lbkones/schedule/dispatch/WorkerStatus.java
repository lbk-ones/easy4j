package io.github.lbkones.schedule.dispatch;

import io.github.lbkones.schedule.ScheduleConstants;
import io.github.lbkones.registry.RegistryNode;
import io.github.lbkones.rpc.utils.Host;
import io.github.lbkones.pure.text.SP;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;

import java.util.Set;

/**
 * 控制台可见的工作节点快照，只投影负载指标，过滤内部调用凭据。
 */
@Getter
@Schema(description = "调度工作节点")
public final class WorkerStatus {
    @Schema(description = "节点编号")
    private final String nodeId;
    @Schema(description = "节点 RPC 地址")
    private final String address;
    @Schema(description = "处理器名称")
    private final Set<String> handlers;
    @Schema(description = "执行中的任务数")
    private final int active;
    @Schema(description = "最大并发数")
    private final int capacity;
    @Schema(description = "本次启动后完成数，含失败")
    private final long completed;
    @Schema(description = "本次启动后失败数")
    private final long failed;
    @Schema(description = "是否允许分发")
    private final boolean enabled;
    @Schema(description = "心跳时间戳，单位毫秒")
    private final long heartbeatTime;

    /**
     * 将注册中心的节点快照映射为控制台模型。
     *
     * @param node 当前命名空间内在线的工作节点
     */
    WorkerStatus(RegistryNode node) {
        nodeId = node.getNodeId();
        address = new Host(node.getHost(), node.getPort()).getAddress();
        handlers = node.getServices();
        var metrics = node.getMetadata();
        active = Integer.parseInt(metrics.getOrDefault(ScheduleConstants.META_ACTIVE, SP.ZERO));
        capacity = Integer.parseInt(metrics.getOrDefault(ScheduleConstants.META_CAPACITY, SP.ONE));
        completed = Long.parseLong(metrics.getOrDefault(ScheduleConstants.META_COMPLETED, SP.ZERO));
        failed = Long.parseLong(metrics.getOrDefault(ScheduleConstants.META_FAILED, SP.ZERO));
        enabled = node.isEnabled();
        heartbeatTime = node.getHeartbeatTime();
    }
}
