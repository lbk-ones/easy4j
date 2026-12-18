package io.github.lbkones.schedule.history;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

import java.util.List;

/**
 * 全局执行统计，按中心分发时间筛选，丢弃计数单独反映当前进程的写入压力。
 * 每次查询单独构造，交由调用方读取。
 */
@Getter
@Setter
@Schema(description = "全局执行统计，按中心分发时间筛选，丢弃计数单独反映当前进程的写入压力")
public class JobHistoryStats {

    @Schema(description = "执行总次数")
    private long total;

    @Schema(description = "执行成功次数")
    private long success;

    @Schema(description = "执行失败次数")
    private long failed;

    @Schema(description = "执行超时次数")
    private long timeout;

    @Schema(description = "拒绝执行次数")
    private long rejected;

    @Schema(description = "尚未结束的执行次数")
    private long running;

    @Schema(description = "最大执行耗时，单位毫秒")
    private long maxDurationMs;

    @Schema(description = "有耗时记录的执行平均耗时，单位毫秒")
    private double averageDurationMs;

    @Schema(description = "当前进程启动后累计丢弃的历史事件数，不受时间筛选影响")
    private long dropped;

    @Schema(description = "执行次数最多的前 20 个处理器")
    private List<JobHandlerStats> handlers;
}
