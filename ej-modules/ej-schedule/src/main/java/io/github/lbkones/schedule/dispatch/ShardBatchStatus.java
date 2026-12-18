package io.github.lbkones.schedule.dispatch;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Getter;

/**
 * 当前中心单次分片批次的只读统计快照，包含所有分片计数，不依赖执行明细的采样和写库进度。
 * 批次结束后仅短期保留此快照，不持有任务参数、业务对象或节点会话。
 */
@Getter
@Builder
@Schema(description = "调度分片批次统计")
public final class ShardBatchStatus {
    @Schema(description = "触发批次编号")
    private final String batchId;

    @Schema(description = "任务组及实际任务名")
    private final String jobId;

    @Schema(description = "处理器名称")
    private final String handler;

    @Schema(description = "是否采用远程派发")
    private final boolean remote;

    @Schema(description = "定义中的分片总数")
    private final int shardCount;

    @Schema(description = "本次计划执行数，单片补跑为 1")
    private final int total;

    @Schema(description = "中心开始时间，纪元毫秒")
    private final long startedAt;

    @Schema(description = "中心结束时间，纪元毫秒，未结束时为空")
    private final Long finishedAt;

    @Schema(description = "批次状态")
    private final String status;

    @Schema(description = "成功数")
    private final int success;

    @Schema(description = "业务或分发失败数")
    private final int failed;

    @Schema(description = "最终拒绝数")
    private final int rejected;

    @Schema(description = "等待超时数")
    private final int timeout;

    @Schema(description = "批次结束时未派发的数量")
    private final int skipped;

    @Schema(description = "已领取且尚未结束的片数")
    private final int inFlight;

    @Schema(description = "当前并发上限")
    private final int parallelism;

    @Schema(description = "本次发现的兼容 Worker 数")
    private final int workers;

    @Schema(description = "明确未受理后重新尝试的次数")
    private final int retries;

    @Schema(description = "每秒完成的分片数，含失败终态")
    private final double rate;

    @Schema(description = "最后一次失败的简要原因，不含业务参数和异常堆栈")
    private final String lastError;
}
