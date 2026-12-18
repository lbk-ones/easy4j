package io.github.lbkones.schedule.example.s3scan;

import io.github.lbkones.dbaccess.annotations.JdbcColumn;
import io.github.lbkones.dbaccess.annotations.JdbcTable;
import io.github.lbkones.dbaccess.dll.DDLField;
import io.github.lbkones.dbaccess.dll.DDLTable;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * 一行同时存放一个前缀的累计结果和下一页断点。每个扫描线程持有自己的副本，
 * 依靠联合主键及已提交页数防止重叠执行重复累加，表中不保存对象内容或访问凭据。
 */
@Getter
@Setter
@JdbcTable(name = ScanProgress.TABLE)
@DDLTable(tableName = ScanProgress.TABLE, ifNotExists = true)
@Schema(description = "S3 前缀扫描进度及汇总")
public class ScanProgress {
    static final String TABLE = "demo_s3_scan_progress";

    @Schema(description = "调用方指定的盘点编号，补跑沿用原值")
    @JdbcColumn(isPrimaryKey = true)
    @DDLField(name = "scan_id", isPrimary = true, isNotNull = true, dataLength = 64)
    private String scanId;

    @Schema(description = "存储端点、区域、桶和根前缀的摘要，隔离不同数据源")
    @JdbcColumn(isPrimaryKey = true)
    @DDLField(name = "source_id", isPrimary = true, isNotNull = true, dataLength = 64)
    private String sourceId;

    @Schema(description = "从零开始的逻辑分片编号")
    @JdbcColumn(isPrimaryKey = true)
    @DDLField(name = "shard_index", isPrimary = true, isNotNull = true)
    private int shardIndex;

    @Schema(description = "已提交页数，同时用作条件更新的版本号")
    @DDLField(name = "page_count", isNotNull = true)
    private long pageCount;

    @Schema(description = "已提交的对象数量")
    @DDLField(name = "object_count", isNotNull = true)
    private long objectCount;

    @Schema(description = "已提交对象的累计字节数，超大桶可能超过有符号长整数上限")
    @DDLField(name = "byte_count", dataType = "DECIMAL", dataTypeAttr = {"38", "0"}, isNotNull = true)
    private BigDecimal byteCount = BigDecimal.ZERO;

    @Schema(description = "下一页使用的不透明令牌，完成后清空", hidden = true)
    @DDLField(name = "next_token", isLob = true)
    private String nextToken;

    @Schema(description = "已提交最后一页，空前缀同样需要确认完成")
    @DDLField(isNotNull = true)
    private boolean completed;
}
