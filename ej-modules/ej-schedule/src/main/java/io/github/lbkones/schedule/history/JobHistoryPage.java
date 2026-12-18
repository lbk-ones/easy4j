package io.github.lbkones.schedule.history;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

import java.util.List;

/**
 * 按分发时间倒序返回的执行历史分页，列表不加载日志和分发参数。
 * 每次查询单独构造，交由调用方读取。
 */
@Getter
@Setter
@Schema(description = "按分发时间倒序返回的执行历史分页，列表不加载日志和分发参数")
public class JobHistoryPage {

    @Schema(description = "匹配的执行总数")
    private long total;

    @Schema(description = "当前页码，从 1 开始")
    private int page;

    @Schema(description = "每页最多返回的记录数")
    private int size;

    @Schema(description = "当前页执行摘要")
    private List<JobExecutionDetail> records;
}
