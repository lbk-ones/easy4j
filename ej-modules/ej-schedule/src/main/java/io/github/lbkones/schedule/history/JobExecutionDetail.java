package io.github.lbkones.schedule.history;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.github.lbkones.dbaccess.annotations.JdbcColumn;
import io.github.lbkones.dbaccess.annotations.JdbcIgnore;
import io.github.lbkones.dbaccess.annotations.JdbcTable;
import io.github.lbkones.dbaccess.dll.DDLField;
import io.github.lbkones.dbaccess.dll.DDLTable;
import io.github.lbkones.dbaccess.dll.idx.DDLIndex;
import io.github.lbkones.schedule.ScheduleConstants;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serializable;

/**
 * 描述一次执行的流水，中心和 Worker 使用同一流水号关联分发、接收与完成事件。
 * 分片任务每片独立记录，同一次触发的各片共享批次号，便于控制台追踪整批进度。
 * 调用方在当前任务线程内填充，可在提交后继续修改，异步队列持有独立快照。
 * 时间点为 Unix 纪元毫秒，执行耗时由实际执行端测量，避免跨主机时钟偏差。
 */
@Getter
@Setter
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Schema(description = "Quartz 任务执行流水")
@JdbcTable(name = JobExecutionDetail.TABLE_NAME)
@DDLTable(tableName = JobExecutionDetail.TABLE_NAME, ifNotExists = true, indexes = {
        @DDLIndex(name = "idx_his_job_start",
                keys = {JobExecutionDetail.Fields.NAMESPACE_ID, JobExecutionDetail.Fields.STARTED_AT,
                        JobExecutionDetail.Fields.EXECUTION_ID}),
        @DDLIndex(name = "idx_his_job_state",
                keys = {JobExecutionDetail.Fields.NAMESPACE_ID, JobExecutionDetail.Fields.STATUS,
                        JobExecutionDetail.Fields.STARTED_AT}),
        @DDLIndex(name = "idx_his_job_finish",
                keys = {JobExecutionDetail.Fields.NAMESPACE_ID, JobExecutionDetail.Fields.FINISHED_AT}),
        @DDLIndex(name = "idx_his_job_batch",
                keys = {JobExecutionDetail.Fields.NAMESPACE_ID, JobExecutionDetail.Fields.BATCH_ID,
                        JobExecutionDetail.Fields.SHARD_INDEX}),
        @DDLIndex(name = "idx_his_job_handler",
                keys = {JobExecutionDetail.Fields.NAMESPACE_ID, JobExecutionDetail.Fields.HANDLER,
                        JobExecutionDetail.Fields.STARTED_AT})
})
public class JobExecutionDetail implements Serializable {

    private static final long serialVersionUID = 1L;

    /*
     * 原生聚合表达式和 DDL 共用物理列名；条件构造器与索引声明使用下面的 Java 属性名。
     */
    static final String TABLE_NAME = "sys_his_job_detail";
    static final String NAMESPACE_COLUMN = "namespace_id";
    static final String START_COLUMN = "started_at";
    static final String RECEIVED_COLUMN = "received_at";
    static final String DURATION_COLUMN = "duration_ms";
    private static final String DISPATCH_PARAMS_COLUMN = "dispatch_params";
    private static final int NAMESPACE_HASH_LENGTH = 64;
    private static final int EXECUTION_ID_LENGTH = 128;
    private static final int JOB_ID_LENGTH = 512;
    private static final int STATUS_LENGTH = 16;

    /**
     * 执行流水的 ORM 属性名，用于建立索引、构造查询及限定局部更新的范围。
     */
    @NoArgsConstructor(access = AccessLevel.PRIVATE)
    static final class Fields {
        static final String NAMESPACE_ID = "namespaceId";
        static final String EXECUTION_ID = "executionId";
        static final String BATCH_ID = "batchId";
        static final String SHARD_INDEX = "shardIndex";
        static final String SHARD_COUNT = "shardCount";
        static final String JOB_ID = "jobId";
        static final String WORKER_ID = "workerId";
        static final String HANDLER = "handler";
        static final String DISPATCHED = "dispatched";
        static final String STATUS = "status";
        static final String STARTED_AT = "startedAt";
        static final String RECEIVED_AT = "receivedAt";
        static final String FINISHED_AT = "finishedAt";
        static final String DURATION_MS = "durationMs";
        static final String EXECUTION_LOG = "executionLog";
    }

    public static final String RUNNING = "RUNNING";
    public static final String SUCCESS = "SUCCESS";
    public static final String FAILED = "FAILED";
    public static final String TIMEOUT = "TIMEOUT";
    public static final String REJECTED = "REJECTED";

    @JsonIgnore
    @Schema(description = "由中心按调度命名空间计算的摘要，不接受外部指定", hidden = true)
    @JdbcColumn(isPrimaryKey = true)
    @DDLField(name = NAMESPACE_COLUMN, isPrimary = true, isNotNull = true, dataLength = NAMESPACE_HASH_LENGTH)
    private String namespaceId;

    @Schema(description = "单次执行的全局唯一流水号")
    @JdbcColumn(isPrimaryKey = true)
    @DDLField(name = "execution_id", isPrimary = true, isNotNull = true, dataLength = EXECUTION_ID_LENGTH)
    private String executionId;

    /*
     * 分片信息来自触发时的快照。允许旧版流水保留空值，不能用当前任务的分片配置反推历史。
     */
    @Schema(description = "同一次触发的各分片共享的批次号，旧版流水可为空")
    @DDLField(name = "batch_id", dataLength = EXECUTION_ID_LENGTH)
    private String batchId;

    @Schema(description = "本次执行的分片序号，从 0 开始，小于分片总数，旧版流水可为空")
    @DDLField(name = "shard_index")
    private Integer shardIndex;

    @Schema(description = "本次触发时的分片总数，单片补跑仍保留总数，旧版流水可为空")
    @DDLField(name = "shard_count")
    private Integer shardCount;

    @Schema(description = "任务定义标识，含分组和任务名")
    @DDLField(name = "job_id", isNotNull = true, dataLength = JOB_ID_LENGTH)
    private String jobId;

    @Schema(description = "任务处理器的唯一名称")
    @DDLField(dataLength = ScheduleConstants.MAX_HANDLER_LENGTH)
    private String handler;

    @Schema(description = "实际执行节点标识")
    @DDLField(name = "worker_id", dataLength = ScheduleConstants.MAX_NODE_ID_LENGTH)
    private String workerId;

    @Schema(description = "是否通过分发中心交给 Worker 执行")
    @DDLField(isNotNull = true)
    private boolean dispatched;

    @Schema(description = "本次触发的业务参数，仅详情返回")
    @JdbcColumn(name = DISPATCH_PARAMS_COLUMN)
    @DDLField(name = DISPATCH_PARAMS_COLUMN, isLob = true)
    private String parameters;

    @Schema(description = "执行状态，取值 RUNNING、SUCCESS、FAILED、TIMEOUT、REJECTED")
    @DDLField(isNotNull = true, dataLength = STATUS_LENGTH)
    private String status;

    @Schema(description = "中心开始分发的时间戳，单位毫秒")
    @DDLField(name = START_COLUMN, isNotNull = true)
    private long startedAt;

    @Schema(description = "执行端接收时间戳，未接收时为空，单位毫秒")
    @DDLField(name = RECEIVED_COLUMN)
    private Long receivedAt;

    @Schema(description = "结束或判定超时的时间戳，单位毫秒")
    @DDLField(name = "finished_at")
    private Long finishedAt;

    @Schema(description = "执行端实际耗时，未取得时为空，单位毫秒")
    @DDLField(name = DURATION_COLUMN)
    private Long durationMs;

    @Schema(description = "本次任务的业务日志和异常摘要，仅详情返回")
    @DDLField(name = "execution_log", isLob = true)
    private String executionLog;

    @Schema(hidden = true)
    @JdbcIgnore
    private String centerAddress;

    /**
     * 仅中心在派发前决定本片是否跳过常规历史，失败事件始终尝试写入。
     * 不允许通过业务参数或 RPC 回传改变中心采样决定。
     */
    @JsonIgnore
    @JdbcIgnore
    private boolean sampledOut;
}
