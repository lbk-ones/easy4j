package io.github.lbkones.schedule.console;

import io.github.lbkones.schedule.history.JobHistoryPage;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 为执行历史页同时提供当前查询结果和服务端清理策略，供用户在提交清理前核对影响范围。
 */
@Getter
@RequiredArgsConstructor
@Schema(description = "控制台执行历史列表")
public class HistoryListing {
    @Schema(description = "执行历史分页，不含参数和执行日志")
    private final JobHistoryPage page;

    @Schema(description = "执行明细保留天数，非正数表示禁用清理")
    private final int retentionDays;
}
