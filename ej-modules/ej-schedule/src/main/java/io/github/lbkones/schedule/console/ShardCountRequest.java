package io.github.lbkones.schedule.console;

import io.github.lbkones.schedule.ScheduleConsoleController;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

/**
 * 控制台修改单个任务的分片数。提交时携带页面读取的旧值，避免过期表单覆盖后续调整。
 * 两项数量均须显式提供，缺省值不能隐式关闭分片。
 */
@Getter
@Setter
@Schema(description = "任务分片设置")
public class ShardCountRequest {
    @Schema(description = "任务的实际名称和分组")
    private ScheduleConsoleController.Key job;

    @Schema(description = "新的分片数，1 表示关闭分片")
    private Integer shardCount;

    @Schema(description = "打开设置时读取的分片数")
    private Integer expectedShardCount;
}
