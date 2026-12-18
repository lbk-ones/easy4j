package com.example.easy4jatprobe;

import io.github.lbkones.dbaccess.annotations.JdbcColumn;
import io.github.lbkones.dbaccess.annotations.JdbcTable;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

/**
 * 记录每个本地分支实际收到的全局事务标识，表由验证脚本在空库内预建。
 */
@Getter
@Setter
@Schema(description = "AT 验证记录")
@JdbcTable(name = "probe_entry")
public class Entry {
    @JdbcColumn(isPrimaryKey = true)
    @Schema(description = "本轮记录编号")
    private Long id;

    @Schema(description = "所在业务线程的事务标识")
    private String xid;
}
