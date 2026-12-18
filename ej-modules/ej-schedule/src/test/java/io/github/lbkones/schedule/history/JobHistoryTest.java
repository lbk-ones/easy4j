package io.github.lbkones.schedule.history;

import io.github.lbkones.dbaccess.dll.op.DynamicDDL;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.time.SystemClock;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static io.github.lbkones.schedule.history.JobExecutionDetail.*;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

/**
 * 使用真实 H2 表和生产队列覆盖回调乱序、历史检索、维护与过载隔离。
 * 每个用例独占内存库并在结束时关闭队列，不需要真实 RPC 网络或外部数据源。
 */
class JobHistoryTest {

    /**
     * 创建独立的临时数据库，允许多个消费者线程在不同连接中访问同一份历史数据。
     *
     * @return 当前测试实例专用的 H2 数据源
     */
    private JdbcDataSource dataSource() {
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:job_history_" + SystemClock.nanoTime() + ";DB_CLOSE_DELAY=-1");
        return source;
    }

    /**
     * 构造中心和 Worker 共享的分发流水，模拟完整的路由及业务参数。
     *
     * @param id 当前用例中的唯一流水号
     * @param start 分发时间，单位毫秒
     * @return 尚无接收时间的开始事件
     */
    private JobExecutionDetail start(String id, long start) {
        return JobExecutionDetail.builder()
                .executionId(id)
                .jobId("demo.daily")
                .workerId("worker-1")
                .handler("daily")
                .centerAddress("localhost:3000")
                .dispatched(true)
                .startedAt(start)
                .parameters("{\"value\":1}")
                .status(RUNNING)
                .build();
    }

    /**
     * 真实记录从分发、接收到成功的状态变化，校验首个终态不会被重放或迟到事件覆盖。
     * 同时验证大字段只在单条详情出现，路由不落库，分页和统计按分发时间采用左闭右开边界。
     */
    @Test
    void recordsProgressAndAggregatesAcrossWorkers() {
        JdbcDataSource source = dataSource();
        try (JobHistory history = new JobHistory(source, true, 30, 128, 0)) {
            JobExecutionDetail first = start("one", 100);
            history.submit(first);
            first.setStatus(FAILED);
            await().untilAsserted(() -> assertNotNull(history.detail("one")));
            assertEquals(RUNNING, history.detail("one").getStatus());
            first.setStatus(RUNNING);
            first.setReceivedAt(101L);
            history.submit(first);
            await().untilAsserted(() -> assertEquals(101, history.detail("one").getReceivedAt()));

            JobExecutionDetail success = first.toBuilder().finishedAt(105L)
                    .durationMs(4L).status(SUCCESS).executionLog("完成").build();
            history.submit(success);
            history.submit(success.toBuilder().status(FAILED).executionLog("迟到的失败事件").build());
            history.submit(first);
            history.submit(start("two", 200).toBuilder().status(FAILED).workerId("worker-2")
                    .finishedAt(211L).durationMs(11L).build());
            history.submit(start("two", 200));
            history.submit(start("three", 300));

            await().untilAsserted(() -> assertEquals(3, history.stats(null, null).getTotal()));
            JobHistoryStats stats = history.stats(100L, 300L);
            assertEquals(2, stats.getTotal());
            assertEquals(1, stats.getSuccess());
            assertEquals(1, stats.getFailed());
            assertEquals(7.5, stats.getAverageDurationMs());
            assertEquals(11, stats.getMaxDurationMs());
            assertEquals(1, stats.getHandlers().size());
            assertEquals(2, stats.getHandlers().get(0).getTotal());
            assertEquals(7.5, stats.getHandlers().get(0).getAverageDurationMs());
            assertEquals(1, history.stats(null, null).getRunning());

            JobHistoryPage page = history.page("demo.daily", "daily", "worker-1", SUCCESS,
                    100L, 200L, 0, 101);
            assertEquals(1, page.getPage());
            assertEquals(100, page.getSize());
            assertEquals(1, page.getTotal());
            assertEquals("one", page.getRecords().get(0).getExecutionId());
            assertNull(page.getRecords().get(0).getParameters());
            assertNull(page.getRecords().get(0).getExecutionLog());
            assertNull(history.detail("absent"));
            assertEquals("two", history.page(null, null, null, null, null, null, 2, 1)
                    .getRecords().get(0).getExecutionId());

            JobExecutionDetail detail = history.detail("one");
            assertTrue(detail.isDispatched());
            assertEquals("完成", detail.getExecutionLog());
            assertEquals(success.getParameters(), detail.getParameters());
            assertEquals(101L, detail.getReceivedAt());
            assertNull(detail.getCenterAddress());
            assertEquals(0, new JdbcTemplate(source).queryForObject("""
                    select count(*) from information_schema.columns
                    where table_name = 'SYS_HIS_JOB_DETAIL' and column_name = 'CENTER_ADDRESS'
                    """, Integer.class));
        }
    }

    /**
     * 在独立内存库复现已有历史表升级。旧流水无分片信息，补列后应保持可读，
     * 新流水可按批次和状态精确筛选，并按分片序号分页，不受回传先后影响。
     */
    @Test
    void upgradesExistingHistoryAndListsShardsByBatch() {
        JdbcDataSource source = dataSource();
        try (JobHistory previous = new JobHistory(source, true, 0, 16, 0)) {
            previous.submit(start("legacy", 90).toBuilder().finishedAt(91L).status(SUCCESS).build());
            await().untilAsserted(() -> assertNotNull(previous.detail("legacy")));
        }
        /*
         * 从本用例的临时表移除新索引及三列，还原旧表，避免在测试中重复维护整套历史表定义。
         */
        try (DynamicDDL ddl = new DynamicDDL(source)) {
            ddl.exeDDLStr("""
                    DROP INDEX "idx_his_job_batch";
                    ALTER TABLE sys_his_job_detail DROP COLUMN batch_id;
                    ALTER TABLE sys_his_job_detail DROP COLUMN shard_index;
                    ALTER TABLE sys_his_job_detail DROP COLUMN shard_count;
                    """);
        }
        try (JobHistory history = new JobHistory(source, true, 0, 16, 0)) {
            JobExecutionDetail legacy = history.detail("legacy");
            assertEquals(SUCCESS, legacy.getStatus());
            assertNull(legacy.getBatchId());
            assertNull(legacy.getShardIndex());
            assertNull(legacy.getShardCount());

            JobExecutionDetail first = start("first", 100).toBuilder()
                    .batchId("batch-1")
                    .shardIndex(0)
                    .shardCount(2)
                    .build();
            history.submit(first);
            history.submit(first.toBuilder()
                    .executionId("second")
                    .shardIndex(1)
                    .startedAt(101)
                    .status(FAILED)
                    .finishedAt(102L)
                    .build());
            history.submit(first.toBuilder().executionId("other").batchId("batch-10").build());
            /*
             * 回调只能推进状态。即使携带了不同的分片信息，也不能改动中心首次写入的快照。
             */
            history.submit(first.toBuilder()
                    .batchId("wrong")
                    .shardIndex(1)
                    .shardCount(3)
                    .finishedAt(103L)
                    .status(SUCCESS)
                    .build());
            await().untilAsserted(() -> {
                JobExecutionDetail stored = history.detail("first");
                assertNotNull(stored);
                assertEquals(SUCCESS, stored.getStatus());
            });

            JobHistoryPage batch = history.page(null, null, null, null, null, null, 1, 1, "batch-1");
            assertEquals(2, batch.getTotal());
            JobExecutionDetail summary = batch.getRecords().get(0);
            assertEquals("first", summary.getExecutionId());
            assertEquals("batch-1", summary.getBatchId());
            assertEquals(0, summary.getShardIndex());
            assertEquals(2, summary.getShardCount());
            assertNull(summary.getParameters());
            assertEquals(1, history.detail("second").getShardIndex());
            assertEquals(1, history.page(null, null, null, FAILED, null, null, 1, 10, "batch-1").getTotal());
            assertEquals(4, history.page(null, null, null, null, null, null, 1, 10, " ").getTotal());
        }
    }

    /**
     * 让数据库以不同的语法兼容模式执行真实的建表、回写、分页和聚合语句，
     * 避免将依赖单一数据库扩展的表达式引入调度层。实际分页方言仍由 H2 驱动决定。
     *
     * @param mode H2 支持的兼容模式名称
     */
    @ParameterizedTest
    @ValueSource(strings = {"MySQL", "PostgreSQL", "Oracle", "MSSQLServer", "DB2"})
    void usesPortableHistoryQueries(String mode) {
        JdbcDataSource source = dataSource();
        source.setURL(source.getURL() + ";MODE=" + mode);
        try (JobHistory history = new JobHistory(source, true, 1, 64, 0)) {
            JobExecutionDetail event = start("portable", 100).toBuilder()
                    .batchId("batch")
                    .shardIndex(2)
                    .shardCount(4)
                    .build();
            history.submit(event);
            history.submit(event.toBuilder()
                    .status(SUCCESS)
                    .receivedAt(101L)
                    .finishedAt(110L)
                    .durationMs(9L)
                    .executionLog("执行完成")
                    .build());
            await().untilAsserted(() -> assertEquals(1, history.stats(null, null).getSuccess()));
            JobHistoryPage page = history.page("demo.daily", "daily", null, SUCCESS,
                    100L, 111L, 1, 10, "batch");
            assertEquals("portable", page.getRecords().get(0).getExecutionId());
            assertEquals(2, page.getRecords().get(0).getShardIndex());
            assertEquals(4, history.detail("portable").getShardCount());
            assertEquals("执行完成", history.detail("portable").getExecutionLog());
            assertEquals(1, history.cleanup());
        }
    }

    /**
     * 验证多个生产者同时写入超过一个数据库批次时每次触发只保留一条明细，
     * 关闭会排空队列，重复打开已有表不会删除数据。
     *
     * @throws InterruptedException 等待测试生产者时被中断
     */
    @Test
    void processesConcurrentBatchesAndCleansOnlyExpiredFinishedRows() throws InterruptedException {
        JdbcDataSource source = dataSource();
        try (JobHistory history = new JobHistory(source, true, 0, 2048, 0)) {
            assertEquals(0, history.stats(null, null).getTotal());
            var pool = Easy4jThreads.newFixedThreadPool(4, "history-producer-");
            try {
                for (int i = 0; i < 520; i++) {
                    int id = i;
                    pool.execute(() -> {
                        JobExecutionDetail event = start("batch" + id, 1);
                        history.submit(event);
                        history.submit(event.toBuilder().status(SUCCESS).finishedAt(2L).build());
                    });
                }
            } finally {
                pool.shutdown();
                assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
            }
            history.submit(start("old-running", 1));
            history.submit(start("new", 1).toBuilder().status(REJECTED).finishedAt(SystemClock.now()).build());
            assertEquals(0, history.cleanup());
        }
        try (JobHistory history = new JobHistory(source, true, 1, 64, 0)) {
            assertEquals(522, history.stats(null, null).getTotal());
            assertEquals(520, history.cleanup());
            assertEquals(1, history.stats(null, null).getRejected());
            assertEquals(1, history.stats(null, null).getRunning());
            assertEquals(0, history.cleanup());
        }
    }

    /**
     * 模拟 Worker 未回调，等待中心按分发时间结算，验证超时没有虚构执行时长。
     */
    @Test
    void marksLostCallbacksAsTimedOut() {
        try (JobHistory history = new JobHistory(dataSource(), true, 30, 8, 100)) {
            history.submit(start("lost", 1));
            await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
                assertEquals(1, history.stats(null, null).getTimeout());
                assertNotNull(history.detail("lost").getFinishedAt());
                assertNull(history.detail("lost").getDurationMs());
            });
        }
    }

    /**
     * 两个调度域可以复用同一来源与流水号。核实读写、超时及清理都只作用于所属命名空间，
     * 预先部署表的应用也可关闭自动建表。
     */
    @Test
    void isolatesNamespacesSharingOneDataSource() {
        JdbcDataSource source = dataSource();
        try (JobHistory first = new JobHistory(source, true, 1, 16, 100, "first");
             JobHistory second = new JobHistory(source, false, 30, 16, 0, "second")) {
            assertEquals(0, first.stats(null, null).getTotal());
            first.submit(start("shared", 1).toBuilder().finishedAt(2L).status(FAILED).build());
            first.submit(start("expired", 1));
            second.submit(start("shared", 1).toBuilder().finishedAt(2L).status(SUCCESS).build());
            second.submit(start("active", 1));
            await().untilAsserted(() -> {
                assertEquals(1, first.stats(null, null).getTimeout());
                assertEquals(2, second.stats(null, null).getTotal());
            });
            assertEquals(FAILED, first.detail("shared").getStatus());
            assertEquals(SUCCESS, second.detail("shared").getStatus());
            assertNull(first.detail("active"));
            assertEquals(1, first.cleanup());
            assertEquals(1, second.stats(null, null).getRunning());
            assertEquals(2, second.page(null, null, null, null, null, null, 1, 10).getTotal());
        }
    }

    /**
     * 重现 Worker 上报失败，验证故障不向业务调用者传播，其他执行明细仍可回传。
     * 同步检查路由与快照独立于原对象，未配置数据源的本地调度不会尝试回调。
     */
    @Test
    void isolatesWorkerRpcFailuresAndSnapshotsRoute() {
        var received = new AtomicReference<JobExecutionDetail>();
        var submittingThread = Thread.currentThread();
        var sender = new AtomicReference<Thread>();
        try (JobHistory worker = new JobHistory(detail -> {
            if ("fail".equals(detail.getExecutionId())) {
                throw new IllegalStateException("模拟 RPC 超时");
            }
            sender.set(Thread.currentThread());
            received.set(detail);
        }, 8)) {
            worker.submit(start("fail", 1));
            JobExecutionDetail next = start("next", 2);
            worker.submit(next);
            next.setCenterAddress("modified");
            assertFalse(worker.isAvailable());
        }
        assertNotSame(submittingThread, sender.get());
        assertEquals("localhost:3000", received.get().getCenterAddress());
        try (JobHistory local = new JobHistory(null, true, 30, 1, 100)) {
            local.submit(start("demo", 1));
            assertFalse(local.isAvailable());
            assertEquals(0, local.cleanup());
        }
    }

    /**
     * 阻塞后台写入端并塞满队列，验证生产者不会等待，只有溢出的那一条被丢弃。
     *
     * @throws InterruptedException 测试线程等待消费者时被中断
     */
    @Test
    void dropsOverflowWithoutBlockingProducer() throws InterruptedException {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try (HistoryQueue queue = new HistoryQueue(1, 1, 1, batch -> {
            started.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        })) {
            try {
                queue.offer(start("active", 0));
                assertTrue(started.await(3, TimeUnit.SECONDS));
                queue.offer(start("queued", 1));
                queue.offer(start("overflow", 2));
                assertEquals(1, queue.dropped());
            } finally {
                release.countDown();
            }
        }
    }

    /**
     * 检查嵌套调用恢复外层日志，并在复用同一执行线程时清除上次内容。
     * 超长业务消息使用截断标记且不会截断代理对。
     */
    @Test
    void bindsLogsToTheInnermostExecutionAndLimitsLargeMessages() {
        JobLog.log("作用域之外");
        try (JobLog.Scope outer = JobLog.open()) {
            JobLog.log("开始");
            try (JobLog.Scope inner = JobLog.open()) {
                JobLog.log("内层");
                JobLog.log("🕰".repeat(20_000));
                assertTrue(inner.content().endsWith("…"));
                assertTrue(inner.content().length() <= JobLog.MAX_LENGTH);
                assertFalse(Character.isHighSurrogate(inner.content().charAt(inner.content().length() - 2)));
            }
            JobLog.log("结束");
            assertTrue(outer.content().contains("开始"));
            assertTrue(outer.content().contains("结束"));
            assertFalse(outer.content().contains("内层"));
        }
        try (JobLog.Scope next = JobLog.open()) {
            assertEquals("", next.content());
        }
    }
}
