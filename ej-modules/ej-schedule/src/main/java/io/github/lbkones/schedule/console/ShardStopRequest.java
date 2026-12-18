package io.github.lbkones.schedule.console;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

/**
 * 停止本中心指定的分片批次。仅使用批次号定位，避免同一任务重叠执行时影响其他批次。
 */
@Getter
@Setter
@Schema(description = "停止后续分片派发")
public class ShardStopRequest {
    @Schema(description = "当前中心运行中的分片批次号")
    private String batchId;
}
