package io.github.lbkones.schedule.example.schedule;

import io.github.lbkones.dbaccess.annotations.JdbcColumn;
import io.github.lbkones.dbaccess.annotations.JdbcTable;
import io.github.lbkones.dbaccess.dll.DDLField;
import io.github.lbkones.dbaccess.dll.DDLTable;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * 报表系统自己的计划表。主键对应一项业务，单次任务以本表提交的成功流水为准，
 * 不依赖有保留期限且异步写入的调度历史。
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JdbcTable(name = ReportPlan.TABLE)
@DDLTable(tableName = ReportPlan.TABLE, ifNotExists = true)
@Schema(description = "报表计划")
public class ReportPlan {
    static final String TABLE = "demo_report_plan";
    public static final String ONCE = "ONCE";
    public static final String CRON = "CRON";

    @Schema(description = "不可复用的计划主键")
    @JdbcColumn(isPrimaryKey = true)
    @DDLField(name = "plan_id", isPrimary = true, isNotNull = true)
    private Long planId;

    @Schema(description = "ONCE 或 CRON")
    @DDLField(name = "run_mode", isNotNull = true, dataLength = 12)
    private String runMode;

    @Schema(description = "仅 CRON 行填写，使用 Quartz 表达式")
    @DDLField(name = "cron_expression", dataLength = 128)
    private String cronExpression;

    @Schema(description = "报表区域")
    @DDLField(isNotNull = true, dataLength = 64)
    private String region;

    @Schema(description = "指定业务日期，空值按本次触发日期计算")
    @DDLField(name = "business_date", dataLength = 32)
    private String businessDate;

    @Schema(description = "成功的 ONCE 流水号，未完成和周期任务为空")
    @DDLField(name = "completed_execution", dataLength = 64)
    private String completedExecution;
}
