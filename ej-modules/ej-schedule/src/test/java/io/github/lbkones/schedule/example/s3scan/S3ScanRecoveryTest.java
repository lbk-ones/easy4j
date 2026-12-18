package io.github.lbkones.schedule.example.s3scan;

import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.dbaccess.orm.conditions.UpdateBuild;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import io.github.lbkones.schedule.handler.TaskContext;
import io.github.lbkones.schedule.history.JobExecutionDetail;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static io.github.lbkones.schedule.example.s3scan.S3ScanExampleTest.pages;
import static io.github.lbkones.schedule.example.s3scan.S3ScanExampleTest.response;
import static io.github.lbkones.schedule.example.s3scan.S3ScanRangePageTest.listing;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 在共享 H2 业务表中复现计划发布失败、进程替换和过期回调。
 * 列表响应由本机模拟，统计和断点使用正常 Worker 入口与实际 SQL 提交。
 */
class S3ScanRecoveryTest {
    private static final String ID = "daily-1";
    private static final String ENDPOINT = "https://127.0.0.1";
    private static final String CRON = "0 0 2 * * ?";
    private final JdbcDataSource source = new JdbcDataSource();
    private S3RangePlan plan;
    private IDBAccess database;

    /**
     * 为每个场景独立建表，计划和所有模拟 Worker 使用同一数据源。
     */
    @BeforeEach
    void prepare() {
        source.setURL("jdbc:h2:mem:range_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        S3RangePlan.initializeSchema(source);
        plan = new S3RangePlan(source, ENDPOINT, "us-east-1", "inventory");
        database = OrmFactory.getInternal(source, config -> config.setPrintSqlIs(false));
    }

    /**
     * 每次补跑都使用新的调度编号，业务盘点编号保持不变。
     *
     * @param index 要运行的分片编号
     * @param count 调度定义给出的分片数
     * @return 与远程派发一致的处理器上下文
     */
    private TaskContext task(int index, int count) {
        return new TaskContext(JobExecutionDetail.builder()
                .handler(S3RangeScanHandler.NAME)
                .executionId(UUID.randomUUID().toString())
                .batchId(UUID.randomUUID().toString())
                .shardIndex(index)
                .shardCount(count)
                .parameters("{\"scanId\":\"" + ID + "\"}")
                .build());
    }

    /**
     * 从业务表重读单个区间，避免断言未写入的内存状态。
     *
     * @param index 计划中的区间编号
     * @return 当前持久化的计划与断点
     */
    private RangeProgress saved(int index) {
        return database.queryOne(WhereBuild.get().eq("scanId", ID).eq("shardIndex", index), RangeProgress.class);
    }

    /**
     * 第一页含中文、空白、百分号与加号，第二页无权限。更换 Worker 后只从已提交末键之后继续，
     * 上界本身属于本片，后面的键即便出现在同一响应中也不得计入。
     *
     * @throws Exception 模拟请求、读写断点或释放客户端失败
     */
    @Test
    void resumesAtTheExactCommittedKeyOnAnotherWorker() throws Exception {
        assertThat(plan.create(ID, 3, List.of("😀", "a"))).isEqualTo(3);
        List<String> starts = new CopyOnWriteArrayList<>();
        try (var client = pages(chain -> {
            starts.add(chain.request().url().queryParameter("start-after"));
            return starts.size() == 1
                    ? response(chain.request(), 200, listing(true, "a%20", "%E4%B8%AD%20%2B%25%20"))
                    : response(chain.request(), 403, "<Error><Code>AccessDenied</Code></Error>");
        })) {
            var worker = new S3RangeScanHandler(source, client);
            assertThatThrownBy(() -> worker.execute(task(1, 3))).hasMessageContaining("403");
        }
        var first = saved(1);
        assertThat(first.isCompleted()).isFalse();
        assertThat(first.getPageCount()).isOne();
        assertThat(first.getObjectCount()).isEqualTo(2);
        assertThat(first.getByteCount()).isEqualByComparingTo("14");
        assertThat(first.getLeaseOwner()).isNull();
        assertThat(first.getLeaseUntil()).isZero();
        assertThat(S3KeyOrder.decode(first.getCursorHex())).isEqualTo("中 +% ");

        try (var client = pages(chain -> {
            starts.add(chain.request().url().queryParameter("start-after"));
            return response(chain.request(), 200, listing(true, "%F0%9F%98%80", "%F0%9F%98%80more"));
        })) {
            var replacement = new S3RangeScanHandler(source, client);
            replacement.execute(task(1, 3));
            replacement.execute(task(1, 3));
        }
        assertThat(starts).containsExactly("a", "中 +% ", "中 +% ");
        var last = saved(1);
        assertThat(last.isCompleted()).isTrue();
        assertThat(last.getPageCount()).isEqualTo(2);
        assertThat(last.getObjectCount()).isEqualTo(3);
        assertThat(last.getByteCount()).isEqualByComparingTo("21");
        assertThat(S3KeyOrder.decode(last.getCursorHex())).isEqualTo("😀");
    }

    /**
     * 模拟一个请求跨越租约期限。租约内重复补跑不能发送请求，租约到期后新持有者先提交，
     * 原 Worker 返回的旧页面必须被拒绝，且不能覆盖已经提交的统计或完成标记。
     *
     * @throws Exception 等待、进度读写或客户端关闭失败
     */
    @Test
    void fencesLateRepliesAfterLeaseTakeover() throws Exception {
        plan.create(ID, 1, List.of());
        var received = new CountDownLatch(1);
        var resume = new CountDownLatch(1);
        var requests = new AtomicInteger();
        var executor = Easy4jThreads.newFixedThreadPool(1, "range-old-");
        try (var client = pages(chain -> {
            if (requests.incrementAndGet() == 1) {
                received.countDown();
                try {
                    if (!resume.await(10, TimeUnit.SECONDS)) {
                        throw new IOException("未等到新 Worker 接管");
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException(interrupted);
                }
            }
            return response(chain.request(), 200, listing(false, "a", "b"));
        })) {
            var worker = new S3RangeScanHandler(source, client);
            var old = executor.submit(() -> {
                worker.execute(task(0, 1));
                return null;
            });
            try {
                assertThat(received.await(5, TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(() -> worker.execute(task(0, 1))).hasMessageContaining("其他 Worker");
                assertThat(requests.get()).isOne();
                /*
                 * 将到期时间推到过去，模拟进程长期失联，避免测试实际等待五分钟。
                 */
                assertThat(database.update(UpdateBuild.get()
                        .set(true, "leaseUntil", 1L)
                        .eq("scanId", ID)
                        .eq("shardIndex", 0), RangeProgress.class)).isOne();
                worker.execute(task(0, 1));
            } finally {
                resume.countDown();
            }
            assertThatThrownBy(() -> old.get(5, TimeUnit.SECONDS)).hasRootCauseMessage("分片已被其他 Worker 接管，放弃过期响应");
            assertThat(requests.get()).isEqualTo(2);
            var result = saved(0);
            assertThat(result.isCompleted()).isTrue();
            assertThat(result.getObjectCount()).isEqualTo(2);
            assertThat(result.getByteCount()).isEqualByComparingTo("14");
            assertThat(result.getPageCount()).isOne();
            assertThat(result.getLeaseOwner()).isNull();
        } finally {
            resume.countDown();
            executor.shutdownNow();
        }
    }

    /**
     * 同一编号不能换桶、改片数或重新抽样。空区间也应留下唯一的完成记录，
     * 并且计划能跨过批量写入边界完整恢复。
     *
     * @throws Exception 读取计划或模拟空列表失败
     */
    @Test
    void protectsThePublishedPlanAndCommitsEmptyRanges() throws Exception {
        assertThat(plan.create(ID, 257, List.of())).isEqualTo(257);
        assertThat(plan.job(ID, CRON).getShardCount()).isEqualTo(257);
        assertThat(saved(255).getUpperHex()).isEqualTo(saved(256).getLowerHex());
        assertThat(saved(256).getUpperHex()).isNull();
        assertThatThrownBy(() -> plan.create(ID, 3, List.of("a", "m"))).isInstanceOf(IllegalStateException.class);
        var wrong = new S3RangePlan(source, ENDPOINT, "us-east-1", "another");
        assertThatThrownBy(() -> wrong.job(ID, CRON)).isInstanceOf(IllegalStateException.class);
        var calls = new AtomicInteger();
        try (var client = pages(chain -> {
            calls.incrementAndGet();
            return response(chain.request(), 200, listing(false));
        })) {
            var worker = new S3RangeScanHandler(source, client);
            assertThatThrownBy(() -> worker.execute(task(0, 256))).isInstanceOf(IllegalArgumentException.class);
            assertThat(calls.get()).isZero();
            worker.execute(task(0, 257));
            worker.execute(task(0, 257));
            assertThat(calls.get()).isOne();
            var empty = saved(0);
            assertThat(empty.getObjectCount()).isZero();
            assertThat(empty.isCompleted()).isTrue();
            assertThat(empty.getCursorHex()).isNull();
        }
    }

    /**
     * 在第二个写入批次制造主键冲突。第一批的 256 行必须跟随事务回滚，
     * 否则读取首行就会错误地把部分计划当成可执行的完整计划。
     */
    @Test
    void rollsBackFirstBatchWhenTheLastInsertConflicts() {
        var conflict = new RangeProgress();
        conflict.setScanId(ID);
        conflict.setShardIndex(256);
        conflict.setShardCount(257);
        conflict.setSourceId("existing");
        database.save(conflict, RangeProgress.class);
        assertThatThrownBy(() -> plan.create(ID, 257, List.of())).isInstanceOf(RuntimeException.class);
        assertThat(saved(0)).isNull();
        assertThat(database.query(WhereBuild.get(), RangeProgress.class)).hasSize(1);
        assertThatThrownBy(() -> plan.job(ID, CRON)).isInstanceOf(IllegalStateException.class);
    }
}
