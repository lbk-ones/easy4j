package io.github.lbkones.schedule.history;

import io.github.lbkones.base.properties.ScheduleProperties;
import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.dbaccess.dialect.DialectFactory;
import io.github.lbkones.dbaccess.dll.op.DynamicDDL;
import io.github.lbkones.dbaccess.orm.AccessConfig;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.dbaccess.orm.conditions.IWhereBuild;
import io.github.lbkones.dbaccess.orm.conditions.UpdateBuild;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import io.github.lbkones.dbaccess.orm.plugin.impl.QueryTimeoutPlugin;
import io.github.lbkones.schedule.history.JobExecutionDetail.Fields;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.crypto.DigestUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.time.SystemClock;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.TransactionAwareDataSourceProxy;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * 管理任务执行流水。中心异步批量写库并提供全局查询，Worker 优先异步回调中心。
 * 队列满时仅分片终态由 Worker 工作线程同步上报。持久化故障可能丢失明细。每个 Spring 容器持有一个实例，
 * 由容器关闭后台任务，外部注入的数据源及 RPC 客户端仍由提供方管理。
 */
@Slf4j
public final class JobHistory implements AutoCloseable {

    /*
     * 中心单消费者按批写库，保持同一队列的处理顺序；Worker 按条并行发送 RPC 回调。
     */
    private static final int DATABASE_TIMEOUT_SECONDS = 5;
    private static final int WRITE_BATCH_SIZE = 128;
    private static final int DATABASE_WRITERS = 1;
    private static final int REPORT_BATCH_SIZE = 1;
    private static final int REPORT_WORKERS = 4;
    private static final String MAINTENANCE_THREAD_PREFIX = "easy4j-job-history-maintenance-";
    private static final long MIN_TIMEOUT_SCAN_MILLIS = 1_000L;
    private static final long MAX_TIMEOUT_SCAN_MILLIS = 60_000L;
    private static final int CLEANUP_START_MINUTES = 1;
    private static final int CLEANUP_INTERVAL_MINUTES = 60;
    private static final int CLEANUP_BATCH_SIZE = 500;
    private static final int MAX_PAGE_SIZE = 100;
    private static final int HANDLER_RANKING_SIZE = 20;
    private static final String KEEP_FIRST_RECEIPT = JobExecutionDetail.RECEIVED_COLUMN
            + " = coalesce(" + JobExecutionDetail.RECEIVED_COLUMN + ", ?)";

    private static final Set<String> STATES = Set.of(JobExecutionDetail.RUNNING, JobExecutionDetail.SUCCESS,
            JobExecutionDetail.FAILED, JobExecutionDetail.TIMEOUT, JobExecutionDetail.REJECTED);
    private static final Class<JobExecutionDetail> ROW = JobExecutionDetail.class;
    private static final String[] SUMMARY = {
            Fields.EXECUTION_ID, Fields.BATCH_ID, Fields.SHARD_INDEX, Fields.SHARD_COUNT,
            Fields.JOB_ID, Fields.HANDLER, Fields.WORKER_ID, Fields.DISPATCHED, Fields.STATUS,
            Fields.STARTED_AT, Fields.RECEIVED_AT, Fields.FINISHED_AT, Fields.DURATION_MS
    };

    @Getter
    private final int retentionDays;
    private final String namespaceId;
    private final DataSource dataSource;
    private final IDBAccess database;
    private final TransactionTemplate transaction;
    private final HistoryQueue writer;
    private final ScheduledExecutorService maintenance;
    private volatile boolean schemaReady;

    /**
     * 使用框架默认调度命名空间创建独立的中心存储。
     *
     * @param dataSource 中心共享数据源，内存调度无数据源时传空并跳过持久化和后台维护
     * @param autoDdl 是否允许自动建表，关闭时使用预先部署的表
     * @param retentionDays 按结束时间保留的天数，非正数禁用自动和手工清理
     * @param queueCapacity 异步队列最多容纳的事件数，最小值为 1
     * @param timeoutMillis 自分发起等待完成的毫秒数，非正数不自动标记超时
     */
    public JobHistory(DataSource dataSource, boolean autoDdl, int retentionDays, int queueCapacity, long timeoutMillis) {
        this(dataSource, autoDdl, retentionDays, queueCapacity, timeoutMillis, new ScheduleProperties().getNamespace());
    }

    /**
     * 创建中心端实例，按需在独立连接中建表。使用与节点注册相同的命名空间摘要，
     * 使共享数据库的不同调度中心可以分别设置超时和保留期。
     *
     * @param dataSource 中心共享数据源，内存调度无数据源时传空并跳过持久化和后台维护
     * @param autoDdl 是否允许自动建表，关闭时使用预先部署的表
     * @param retentionDays 按结束时间保留的天数，非正数禁用自动和手工清理
     * @param queueCapacity 异步队列最多容纳的事件数，最小值为 1
     * @param timeoutMillis 自分发起等待完成的毫秒数，非正数不自动标记超时
     * @param namespace 当前调度命名空间，来自中心配置，不能由 Worker 指定
     */
    public JobHistory(DataSource dataSource, boolean autoDdl, int retentionDays, int queueCapacity,
                      long timeoutMillis, String namespace) {
        this.namespaceId = DigestUtil.sha256Hex(namespace);
        this.retentionDays = retentionDays;
        this.dataSource = dataSource;
        this.schemaReady = !autoDdl;
        if (dataSource == null) {
            database = null;
            transaction = null;
            writer = null;
            maintenance = null;
            return;
        }
        /*
         * 注册独立 ORM 实例，固定调度中心的数据源和事务上下文，防止业务租户切换影响历史写入。
         * 事务代理将批次剩余时限传给 JDBC 语句，避免历史写入占用业务调用的连接。
         */
        DataSource transactionalSource = new TransactionAwareDataSourceProxy(dataSource);
        AccessConfig config = new AccessConfig() {
            /**
             * 始终使用中心历史库，异步线程无需继承业务线程的数据源路由。
             *
             * @return 接入 Spring 事务管理的历史库代理
             */
            @Override
            public DataSource getDataSource() {
                return transactionalSource;
            }
        };
        config.setInTransaction(true).setPrintSqlIs(false).setQueryTimeoutSeconds(DATABASE_TIMEOUT_SECONDS);
        config.addPlugin(new QueryTimeoutPlugin());
        database = OrmFactory.get(config, null, false);
        transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        transaction.setTimeout(DATABASE_TIMEOUT_SECONDS);
        writer = new HistoryQueue(queueCapacity, WRITE_BATCH_SIZE, DATABASE_WRITERS, this::write);
        maintenance = Easy4jThreads.newSingleThreadScheduledExecutor(MAINTENANCE_THREAD_PREFIX, true);
        if (timeoutMillis > 0) {
            long delay = Math.max(MIN_TIMEOUT_SCAN_MILLIS, Math.min(timeoutMillis, MAX_TIMEOUT_SCAN_MILLIS));
            maintenance.scheduleWithFixedDelay(() -> maintain(() -> markTimeout(timeoutMillis)),
                    delay, delay, TimeUnit.MILLISECONDS);
        }
        if (retentionDays > 0) {
            maintenance.scheduleWithFixedDelay(() -> maintain(this::cleanup),
                    CLEANUP_START_MINUTES, CLEANUP_INTERVAL_MINUTES, TimeUnit.MINUTES);
        }
    }

    /**
     * 创建 Worker 端实例。四个独立消费者并行发送，分片终态在队列满时由原业务线程同步回传。
     *
     * @param reporter 支持并发调用的单条流水上报入口，负责设置客户端超时
     * @param queueCapacity 待上报事件的最大数量，至少为 1
     */
    public JobHistory(Consumer<JobExecutionDetail> reporter, int queueCapacity) {
        retentionDays = 0;
        namespaceId = null;
        dataSource = null;
        database = null;
        transaction = null;
        maintenance = null;
        writer = new HistoryQueue(queueCapacity, REPORT_BATCH_SIZE, REPORT_WORKERS,
                events -> reporter.accept(events.get(0)));
    }

    /**
     * 检查是否配置了可供控制台使用的中心存储，不进行连通性探测。
     *
     * @return Worker 或无数据源的中心返回 false
     */
    public boolean isAvailable() {
        return database != null;
    }

    /**
     * 提交开始、接收或结束事件。中心可跳过未采样的开始及成功流水，保留所有异常终态。
     * Worker 的分片终态直接影响中心调度，异步队列已满时由业务线程同步回传。
     *
     * @param detail 单次执行的完整快照，须携带流水号、任务标识和状态，结束事件还须有结束时间
     */
    public void submit(JobExecutionDetail detail) {
        if (writer == null || detail == null || StrUtil.isBlank(detail.getExecutionId())
                || StrUtil.isBlank(detail.getJobId()) || detail.getStatus() == null
                || !STATES.contains(detail.getStatus())) {
            return;
        }
        boolean running = JobExecutionDetail.RUNNING.equals(detail.getStatus());
        if (database != null && detail.isSampledOut() && (running || JobExecutionDetail.SUCCESS.equals(detail.getStatus()))) {
            return;
        }
        if (running == (detail.getFinishedAt() == null)) {
            writer.offer(detail, database == null && detail.getShardCount() != null && !running);
        }
    }

    /**
     * 按需初始化实体及索引。只有查询、维护和后台消费者首次竞争建表，业务提交不会进入此路径。
     * 旧表通过 DynamicDDL 补齐可空的分片列，保留已有数据。初始化失败时保持未就绪，后续访问可以重试。
     *
     * @throws IllegalStateException 当前不是启用了持久化的中心节点
     */
    private void ensureSchema() {
        if (!isAvailable()) {
            throw new IllegalStateException("当前节点未配置 任务执行历史存储");
        }
        if (!schemaReady) {
            synchronized (this) {
                if (!schemaReady) {
                    try (DynamicDDL ddl = new DynamicDDL(dataSource, null, JobExecutionDetail.class)) {
                        ddl.autoDDLByJavaClass(true);
                        schemaReady = true;
                    }
                }
            }
        }
    }

    /**
     * 在独立事务中写一批历史事件，多个中心并发补写相同流水导致主键冲突时重新读取并重试一次。
     *
     * @param events 按入队顺序排列的非空事件批次
     */
    private void write(List<JobExecutionDetail> events) {
        ensureSchema();
        try {
            transaction.executeWithoutResult(status -> persist(events));
        } catch (DuplicateKeyException conflict) {
            transaction.executeWithoutResult(status -> persist(events));
        }
    }

    /**
     * 每批只查询一次已存在的流水号。每个流水号的第一条事件可补建缺失行，
     * 随后事件按队列顺序更新，条件更新确保重复回调或迟到的开始事件不能覆盖终态。
     *
     * @param events 同一事务中待写的快照，允许多个事件共享流水号
     */
    private void persist(List<JobExecutionDetail> events) {
        List<String> ids = events.stream().map(JobExecutionDetail::getExecutionId).distinct().toList();
        Set<String> known = new HashSet<>();
        var existing = WhereBuild.get().select(Fields.EXECUTION_ID)
                .eq(Fields.NAMESPACE_ID, namespaceId).in(Fields.EXECUTION_ID, ids);
        for (JobExecutionDetail row : database.query(existing, ROW)) {
            known.add(row.getExecutionId());
        }
        List<JobExecutionDetail> inserts = new ArrayList<>();
        List<JobExecutionDetail> updates = new ArrayList<>();
        for (JobExecutionDetail event : events) {
            event.setNamespaceId(namespaceId);
            if (known.add(event.getExecutionId())) {
                inserts.add(event);
            } else {
                updates.add(event);
            }
        }
        if (!inserts.isEmpty()) {
            database.batchSave(inserts, ROW, WRITE_BATCH_SIZE);
        }
        /*
         * 批量补建后按原顺序更新。接收时间只取第一个非空值，状态条件让并发超时和回调只认首个终态。
         * 显式选择待更新字段，避免回调携带的分片信息、原始参数和执行端地址覆盖中心记录。
         */
        for (JobExecutionDetail event : updates) {
            var change = UpdateBuild.get()
                    .set(true, Fields.STATUS, event.getStatus())
                    .set(event.getWorkerId() != null, Fields.WORKER_ID, event.getWorkerId())
                    .setSql(event.getReceivedAt() != null, KEEP_FIRST_RECEIPT, event.getReceivedAt())
                    .set(event.getFinishedAt() != null, Fields.FINISHED_AT, event.getFinishedAt())
                    .set(event.getDurationMs() != null, Fields.DURATION_MS, event.getDurationMs())
                    .set(event.getExecutionLog() != null, Fields.EXECUTION_LOG, event.getExecutionLog())
                    .eq(Fields.NAMESPACE_ID, namespaceId)
                    .eq(Fields.EXECUTION_ID, event.getExecutionId())
                    .eq(Fields.STATUS, JobExecutionDetail.RUNNING);
            database.update(change, ROW);
        }
    }

    /**
     * 精确筛选历史摘要，按分发时间和流水号倒序分页，执行日志与分发参数按需从详情加载。
     *
     * @param jobId 任务定义标识，空白表示不限
     * @param handler 唯一处理器名称，空白表示不限
     * @param workerId 执行节点标识，空白表示不限
     * @param status 执行状态，空白表示不限
     * @param from 起始分发时间戳，毫秒，包含边界，可空
     * @param to 结束分发时间戳，毫秒，不包含边界，可空
     * @param page 页码，从 1 开始，越界时限制为可计算的页码
     * @param size 每页记录数，限制到 1 至 100
     * @return 总数、分页信息与当前页摘要
     * @throws IllegalStateException 未启用中心存储
     */
    public JobHistoryPage page(String jobId, String handler, String workerId, String status,
                               Long from, Long to, int page, int size) {
        return page(jobId, handler, workerId, status, from, to, page, size, null);
    }

    /**
     * 分页查询当前命名空间内的执行摘要。指定批次时按分片序号排列，便于查看缺失或失败的分片。
     * 未指定批次时沿用全局历史的时间倒序，普通任务和旧版流水也参与查询。
     *
     * @param jobId 任务定义标识，空白表示不限
     * @param handler 唯一处理器名称，空白表示不限
     * @param workerId 执行节点标识，空白表示不限
     * @param status 执行状态，空白表示不限
     * @param from 起始分发时间戳，毫秒，包含边界，可空
     * @param to 结束分发时间戳，毫秒，不包含边界，可空
     * @param page 页码，从 1 开始，越界时限制为可计算的页码
     * @param size 每页记录数，限制到 1 至 100
     * @param batchId 精确匹配的触发批次号，空白表示不限
     * @return 总数、分页信息和当前页的执行摘要，不含业务参数和日志
     * @throws IllegalStateException 未启用中心存储
     */
    public JobHistoryPage page(String jobId, String handler, String workerId, String status,
                               Long from, Long to, int page, int size, String batchId) {
        ensureSchema();
        IWhereBuild filter = WhereBuild.get()
                .select(SUMMARY)
                .eq(Fields.NAMESPACE_ID, namespaceId)
                .eq(StrUtil.isNotBlank(jobId), Fields.JOB_ID, jobId)
                .eq(StrUtil.isNotBlank(handler), Fields.HANDLER, handler)
                .eq(StrUtil.isNotBlank(workerId), Fields.WORKER_ID, workerId)
                .eq(StrUtil.isNotBlank(status), Fields.STATUS, status)
                .gte(from != null, Fields.STARTED_AT, from)
                .lt(to != null, Fields.STARTED_AT, to);
        if (StrUtil.isNotBlank(batchId)) {
            filter.eq(Fields.BATCH_ID, batchId).asc(Fields.SHARD_INDEX, Fields.EXECUTION_ID);
        } else {
            filter.desc(Fields.STARTED_AT, Fields.EXECUTION_ID);
        }
        JobHistoryPage result = new JobHistoryPage();
        result.setSize(Math.max(1, Math.min(size, MAX_PAGE_SIZE)));
        result.setPage(Math.max(1, Math.min(page, Integer.MAX_VALUE / result.getSize())));
        var rows = database.queryPage(filter, new Page<>(result.getPage(), result.getSize()), ROW);
        result.setTotal(rows.getTotal());
        result.setRecords(rows.getTotal() == 0 ? List.of() : rows.getRecords(ROW));
        return result;
    }

    /**
     * 单独读取一次执行的日志和参数，不返回节点间的回调地址。
     *
     * @param executionId 全局唯一流水号
     * @return 完整执行信息，流水不存在或流水号为空时返回 null
     * @throws IllegalStateException 未启用中心存储
     */
    public JobExecutionDetail detail(String executionId) {
        ensureSchema();
        if (StrUtil.isBlank(executionId)) {
            return null;
        }
        return database.queryOne(WhereBuild.get()
                .eq(Fields.NAMESPACE_ID, namespaceId)
                .eq(Fields.EXECUTION_ID, executionId), ROW);
    }

    /**
     * 聚合所有中心和 Worker 的执行记录，只将统计摘要和前 20 个高频处理器传回控制台。
     * 不用缺失的耗时参与均值计算，丢弃计数来自当前中心进程。
     *
     * @param from 起始分发时间戳，毫秒，包含边界，可空
     * @param to 结束分发时间戳，毫秒，不包含边界，可空
     * @return 全局执行统计，未产生记录时计数和耗时为零
     * @throws IllegalStateException 未启用中心存储
     */
    public JobHistoryStats stats(Long from, Long to) {
        ensureSchema();
        /*
         * ORM 普通字段投影会转义列名。聚合投影用 ORM 的参数化查询入口和标准 SQL 表达式，
         * 格式化仅使用本类已知的状态和物理列名，调用方的时间边界及命名空间一律通过参数绑定。
         */
        List<Object> params = new ArrayList<>();
        params.add(namespaceId);
        String filter = " from " + JobExecutionDetail.TABLE_NAME
                + " where " + JobExecutionDetail.NAMESPACE_COLUMN + " = ?";
        if (from != null) {
            filter += " and " + JobExecutionDetail.START_COLUMN + " >= ?";
            params.add(from);
        }
        if (to != null) {
            filter += " and " + JobExecutionDetail.START_COLUMN + " < ?";
            params.add(to);
        }
        String aggregates = """
                select count(*) as total,
                    count(case when status = '%s' then 1 end) as success,
                    coalesce(avg(%s * 1.0), 0) as average_duration_ms
                """.formatted(JobExecutionDetail.SUCCESS, JobExecutionDetail.DURATION_COLUMN);
        String global = aggregates + """
                , count(case when status = '%s' then 1 end) as failed,
                    count(case when status = '%s' then 1 end) as timeout,
                    count(case when status = '%s' then 1 end) as rejected,
                    count(case when status = '%s' then 1 end) as running,
                    coalesce(max(%s), 0) as max_duration_ms
                """.formatted(JobExecutionDetail.FAILED, JobExecutionDetail.TIMEOUT,
                JobExecutionDetail.REJECTED, JobExecutionDetail.RUNNING, JobExecutionDetail.DURATION_COLUMN) + filter;
        JobHistoryStats result = database.queryOne(global, JobHistoryStats.class, params.toArray());
        result.setDropped(writer.dropped());
        String byHandler = aggregates + ", handler" + filter
                + " and handler is not null group by handler order by total desc, handler asc";
        /*
         * 分组排名只取前 20 项，由中心数据源对应的方言生成分页语句。
         * 在发起 ORM 查询前即归还元数据连接，单连接池也能工作。
         */
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            byHandler = DialectFactory.get(connection).getPageSql(byHandler, new Page<>(1, HANDLER_RANKING_SIZE));
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
        result.setHandlers(database.query(byHandler, JobHandlerStats.class, params.toArray()));
        return result;
    }

    /**
     * 对没有最终回调的在途任务进行超时结算。未取得实际执行时长时保留空值，
     * 仅写入超时判定时间，不对正在执行的业务线程发送中断。
     *
     * @param timeoutMillis 自分发起等待完成的正毫秒数
     */
    private void markTimeout(long timeoutMillis) {
        ensureSchema();
        long now = SystemClock.now();
        database.update(UpdateBuild.get()
                .set(true, Fields.STATUS, JobExecutionDetail.TIMEOUT)
                .set(true, Fields.FINISHED_AT, now)
                .eq(Fields.NAMESPACE_ID, namespaceId)
                .eq(Fields.STATUS, JobExecutionDetail.RUNNING)
                .lte(Fields.STARTED_AT, now - timeoutMillis), ROW);
    }

    /**
     * 手动或定时清理结束时间早于保留期的明细，分批删除以缩短锁持有时间。
     * 运行中记录不参与清理，并发清理时按数据库实际删除数计数。
     *
     * @return 本次清理条数，禁用清理或无中心存储时返回零
     */
    public int cleanup() {
        if (retentionDays <= 0 || !isAvailable()) {
            return 0;
        }
        ensureSchema();
        long cutoff = SystemClock.now() - TimeUnit.DAYS.toMillis(retentionDays);
        int total = 0;
        while (!Thread.currentThread().isInterrupted()) {
            /*
             * 部分方言使用外层窗口函数分页，排序依赖的结束时间需同时出现在内层投影中。
             */
            var filter = WhereBuild.get().select(Fields.EXECUTION_ID, Fields.FINISHED_AT)
                    .eq(Fields.NAMESPACE_ID, namespaceId).lt(Fields.FINISHED_AT, cutoff)
                    .asc(Fields.FINISHED_AT, Fields.EXECUTION_ID);
            var page = database.queryPage(filter, new Page<>(1, CLEANUP_BATCH_SIZE), ROW);
            if (page.getTotal() == 0) {
                break;
            }
            var ids = page.getRecords(ROW).stream().map(JobExecutionDetail::getExecutionId).toList();
            if (ids.isEmpty()) {
                break;
            }
            int removed = database.delete(WhereBuild.get()
                    .eq(Fields.NAMESPACE_ID, namespaceId).in(Fields.EXECUTION_ID, ids)
                    .lt(Fields.FINISHED_AT, cutoff), ROW);
            total += removed;
            if (removed == 0 || ids.size() < CLEANUP_BATCH_SIZE) {
                break;
            }
        }
        return total;
    }

    /**
     * 隔离单次数据库故障，防止定时执行器因未捕获异常取消后续轮次。
     *
     * @param operation 超时结算或保留期清理操作
     */
    private void maintain(Runnable operation) {
        try {
            operation.run();
        } catch (RuntimeException e) {
            log.warn("任务执行历史维护失败，将在下一轮重试", e);
        }
    }

    /**
     * 取消后台维护并限时排空事件，未配置数据源的中心无需释放资源。
     */
    @Override
    public void close() {
        if (maintenance != null) {
            maintenance.shutdownNow();
        }
        if (writer != null) {
            writer.close();
        }
    }
}
