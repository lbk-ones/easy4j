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
 * 一行对应一个固定的左开右闭区间。建计划时固定数据源、分片总数和边界，
 * Worker 只能更新租约、断点和累计结果。每个处理线程只持有当前行的副本。
 */
@Getter
@Setter
@JdbcTable(name = RangeProgress.TABLE)
@DDLTable(tableName = RangeProgress.TABLE, ifNotExists = true)
@Schema(description = "S3 全桶扫描区间及页级断点")
public class RangeProgress {
    static final String TABLE = "demo_s3_range_progress";

    @Schema(description = "业务盘点编号，唯一绑定一次计划")
    @JdbcColumn(isPrimaryKey = true)
    @DDLField(name = "scan_id", isPrimary = true, isNotNull = true, dataLength = 64)
    private String scanId;

    @Schema(description = "从零开始的调度分片编号")
    @JdbcColumn(isPrimaryKey = true)
    @DDLField(name = "shard_index", isPrimary = true, isNotNull = true)
    private int shardIndex;

    @Schema(description = "端点、区域、桶名的摘要")
    @DDLField(name = "source_id", isNotNull = true, dataLength = 64)
    private String sourceId;

    @Schema(description = "计划实际分片数")
    @DDLField(name = "shard_count", isNotNull = true)
    private int shardCount;

    @Schema(description = "不含左端点，空表示桶首", hidden = true)
    @DDLField(name = "lower_hex", dataLength = 2048)
    private String lowerHex;

    @Schema(description = "包含右端点，空表示桶尾", hidden = true)
    @DDLField(name = "upper_hex", dataLength = 2048)
    private String upperHex;

    @Schema(description = "最后已提交对象键，下一页从该键之后继续", hidden = true)
    @DDLField(name = "cursor_hex", dataLength = 2048)
    private String cursorHex;

    @Schema(description = "本次领取的随机凭证，防止被接管后旧线程继续提交", hidden = true)
    @DDLField(name = "lease_owner", dataLength = 36)
    private String leaseOwner;

    @Schema(description = "租约到期的纪元毫秒，0 表示可立即领取")
    @DDLField(name = "lease_until", isNotNull = true)
    private long leaseUntil;

    @Schema(description = "已提交页数，作为条件更新的版本号")
    @DDLField(name = "page_count", isNotNull = true)
    private long pageCount;

    @Schema(description = "已提交的对象总数")
    @DDLField(name = "object_count", isNotNull = true)
    private long objectCount;

    @Schema(description = "已提交的对象字节数")
    @DDLField(name = "byte_count", dataType = "DECIMAL", dataTypeAttr = {"38", "0"}, isNotNull = true)
    private BigDecimal byteCount = BigDecimal.ZERO;

    @Schema(description = "已确认区间末尾，空区间也必须完成")
    @DDLField(isNotNull = true)
    private boolean completed;
}
