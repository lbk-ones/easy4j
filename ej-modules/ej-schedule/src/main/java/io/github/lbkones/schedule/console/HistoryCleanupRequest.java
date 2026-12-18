package io.github.lbkones.schedule.console;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

/**
 * 记录管理员确认时看到的历史保留策略。该请求仅可触发服务端现有的过期清理。
 */
@Getter
@Setter
@Schema(description = "确认清理过期执行明细")
public class HistoryCleanupRequest {
    @Schema(description = "管理员确认时页面展示的保留天数")
    private Integer retentionDays;
}
