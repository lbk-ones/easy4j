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
 * 示例业务产物。使用执行流水定位回传日志，使用批次号或计划主键关联来源。
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JdbcTable(name = ReportOutput.TABLE)
@DDLTable(tableName = ReportOutput.TABLE, ifNotExists = true)
@Schema(description = "区域报表结果")
public class ReportOutput {
    static final String TABLE = "demo_report_output";

    @Schema(description = "当前执行流水")
    @JdbcColumn(isPrimaryKey = true)
    @DDLField(name = "execution_id", isPrimary = true, isNotNull = true, dataLength = 64)
    private String executionId;

    @Schema(description = "启动读表时的计划主键")
    @DDLField(name = "plan_id")
    private Long planId;

    @Schema(description = "注解父任务的触发批次")
    @DDLField(name = "batch_id", dataLength = 128)
    private String batchId;

    @Schema(description = "处理区域")
    @DDLField(dataLength = 64)
    private String region;

    @Schema(description = "报表所属业务日期")
    @DDLField(name = "business_date", dataLength = 32)
    private String businessDate;
}
