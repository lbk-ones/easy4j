package io.github.lbkones.schedule.example.s3scan;

import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.dbaccess.orm.conditions.UpdateBuild;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import io.github.lbkones.schedule.Easy4jTaskHandler;
import io.github.lbkones.schedule.handler.TaskContext;
import io.github.lbkones.schedule.handler.TaskHandler;
import io.github.lbkones.schedule.history.JobLog;
import io.github.lbkones.pure.core.Assert;
import io.github.lbkones.pure.time.SystemClock;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static io.github.lbkones.schedule.example.s3scan.S3RangePlan.SCAN_ID;
import static io.github.lbkones.schedule.example.s3scan.S3RangePlan.SHARD_INDEX;

/**
 * 对通用 S3 桶的一个键区间做分页盘点。共享单例不保存调用状态，每个线程只持有一页数据。
 * 租约避免补跑与原任务同时读取，页版本和领取凭证阻止过期线程覆盖接管后的进度。
 * 每次数据库操作独立提交，等待 S3 时不占用连接。
 */
@Easy4jTaskHandler(S3RangeScanHandler.NAME)
public final class S3RangeScanHandler implements TaskHandler {
    public static final String NAME = "inventory.s3-range";
    private static final String OWNER = "leaseOwner";
    private static final String LEASE_UNTIL = "leaseUntil";
    private static final String PAGE_COUNT = "pageCount";
    private static final String COMPLETED = "completed";
    private static final long LEASE_MILLIS = TimeUnit.MINUTES.toMillis(5);

    private final IDBAccess database;
    private final S3Pages pages;

    /**
     * 使用应用管理的共享业务库和限速客户端。SQL 日志关闭，避免输出对象键和续扫位置。
     *
     * @param source 与计划发布端相同的数据源
     * @param pages 本 Worker 独占的存储客户端，由 Spring 关闭
     */
    public S3RangeScanHandler(DataSource source, S3Pages pages) {
        this.database = OrmFactory.getInternal(source, config -> config.setPrintSqlIs(false));
        this.pages = pages;
    }

    /**
     * 校验计划后独占处理当前区间。已完成的片直接返回，未完成的片从最后提交键之后继续。
     * 成功或已知失败时立即归还租约，进程消失时由租约到期允许下一次触发接管。
     *
     * @param context 含业务盘点编号及当前调度分片的上下文
     * @throws InterruptedException 请求等待或退避阶段被中断
     * @throws IllegalArgumentException 盘点编号不合法或调度分片数已改变
     * @throws IllegalStateException 未找到范围、桶不匹配、已有执行或断点写入冲突
     * @throws RuntimeException 存储或数据库不可用，恢复时从最后一次成功提交继续
     */
    @Override
    public void execute(TaskContext context) throws InterruptedException {
        String id = S3RangePlan.scanId(context.getParameters().get(SCAN_ID));
        int index = context.getShardIndex();
        var row = database.queryOne(WhereBuild.get()
                .eq(SCAN_ID, id)
                .eq(SHARD_INDEX, index), RangeProgress.class);
        Assert.state(row != null && pages.rangeSourceId().equals(row.getSourceId()), "盘点计划不存在或存储范围不一致");
        Assert.isTrue(context.getShardCount() == row.getShardCount(), "分片数与已发布的盘点计划不一致");
        if (row.isCompleted()) {
            JobLog.log("盘点 " + id + " 分片 " + index + " 已完成，跳过");
            return;
        }

        String lower = S3KeyOrder.decode(row.getLowerHex());
        String upper = S3KeyOrder.decode(row.getUpperHex());
        String cursor = S3KeyOrder.decode(row.getCursorHex());
        Assert.state((index == 0) == (lower == null) && (index == row.getShardCount() - 1) == (upper == null)
                        && (lower == null || upper == null || S3KeyOrder.compare(lower, upper) < 0),
                "分片边界无效，已停止读取");
        Assert.state(row.getPageCount() == 0 ? cursor == null : cursor != null
                        && (lower == null || S3KeyOrder.compare(cursor, lower) > 0)
                        && (upper == null || S3KeyOrder.compare(cursor, upper) < 0),
                "分片断点不在有效区间内");
        String owner = claim(row);
        long before = row.getPageCount();
        try {
            String after = cursor == null ? lower : cursor;
            while (!row.isCompleted()) {
                var page = pages.readRange(after, upper);
                commit(row, owner, page);
                after = page.lastKey();
            }
        } catch (InterruptedException | RuntimeException failure) {
            /*
             * 迟到的旧线程不能释放新线程的租约。即使清理失败也要保留首次故障，
             * 下次触发可在原租约到期后重新领取。
             */
            try {
                database.update(UpdateBuild.get()
                        .set(true, OWNER, null)
                        .set(true, LEASE_UNTIL, 0L)
                        .eq(SCAN_ID, id)
                        .eq(SHARD_INDEX, index)
                        .eq(OWNER, owner), RangeProgress.class);
            } catch (RuntimeException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
        JobLog.log("盘点 " + id + " 分片 " + index + " 本次提交页数 " + (row.getPageCount() - before)
                + "，累计对象 " + row.getObjectCount() + "，累计字节 " + row.getByteCount());
    }

    /**
     * 先校验本机读到的租约期限，再通过页版本和原期限条件竞争领取权。
     * 领取失败不能向调度器报告已完成，以便运维区分正在执行和已提交末页。
     *
     * @param row 尚未完成的区间快照
     * @return 此次领取专用的随机标识
     * @throws IllegalStateException 已被占用或读取后进度发生变化
     */
    private String claim(RangeProgress row) {
        long now = SystemClock.now();
        Assert.state(row.getLeaseUntil() <= now, "分片仍由其他 Worker 执行，请稍后补跑");
        String owner = UUID.randomUUID().toString();
        var change = UpdateBuild.get()
                .set(true, OWNER, owner)
                .set(true, LEASE_UNTIL, now + LEASE_MILLIS)
                .eq(SCAN_ID, row.getScanId())
                .eq(SHARD_INDEX, row.getShardIndex())
                .eq(PAGE_COUNT, row.getPageCount())
                .eq(COMPLETED, false)
                .eq(LEASE_UNTIL, row.getLeaseUntil());
        Assert.state(database.update(change, RangeProgress.class) == 1, "分片已被其他 Worker 领取或提交");
        return owner;
    }

    /**
     * 单条条件更新原子提交统计、最后一个归属键和完成状态。持有者每页续约，
     * 接管后旧持有者即使拿到之前请求的响应也无法提交。提交失败时不能推进本机游标。
     *
     * @param row 本线程已确认的进度副本
     * @param owner 当前领取凭证，不使用可能重复的调度批次号
     * @param page 仅包含本区间对象的本页增量
     * @throws IllegalStateException 租约已被接管或页面已经提交
     * @throws ArithmeticException 页数或对象数溢出
     */
    private void commit(RangeProgress row, String owner, S3Pages.RangePage page) {
        long version = Math.incrementExact(row.getPageCount());
        long objects = Math.addExact(row.getObjectCount(), page.objects());
        var bytes = row.getByteCount().add(BigDecimal.valueOf(page.bytes()));
        var change = UpdateBuild.get()
                .set(true, PAGE_COUNT, version)
                .set(true, "objectCount", objects)
                .set(true, "byteCount", bytes)
                .set(true, "cursorHex", S3KeyOrder.encode(page.lastKey()))
                .set(true, COMPLETED, page.completed())
                .set(true, OWNER, page.completed() ? null : owner)
                .set(true, LEASE_UNTIL, page.completed() ? 0L : SystemClock.now() + LEASE_MILLIS)
                .eq(SCAN_ID, row.getScanId())
                .eq(SHARD_INDEX, row.getShardIndex())
                .eq(OWNER, owner)
                .eq(PAGE_COUNT, row.getPageCount())
                .eq(COMPLETED, false);
        Assert.state(database.update(change, RangeProgress.class) == 1, "分片已被其他 Worker 接管，放弃过期响应");
        row.setPageCount(version);
        row.setObjectCount(objects);
        row.setByteCount(bytes);
        row.setCompleted(page.completed());
    }
}
