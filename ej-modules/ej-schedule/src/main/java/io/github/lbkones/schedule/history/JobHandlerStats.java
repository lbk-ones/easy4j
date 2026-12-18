package io.github.lbkones.schedule.history;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

/**
 * 按处理器名称汇总全局执行次数和耗时，用于分析高频任务。
 * 每次查询单独构造，交由调用方读取。
 */
@Getter
@Setter
@Schema(description = "按处理器名称汇总全局执行次数和耗时，用于分析高频任务")
public class JobHandlerStats {

    @Schema(description = "处理器名称")
    private String handler;

    @Schema(description = "执行总次数")
    private long total;

    @Schema(description = "成功次数")
    private long success;

    @Schema(description = "有耗时记录的执行平均耗时，单位毫秒")
    private double averageDurationMs;
}
