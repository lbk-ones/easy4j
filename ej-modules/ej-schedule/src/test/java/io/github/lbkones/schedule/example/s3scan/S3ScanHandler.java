package io.github.lbkones.schedule.example.s3scan;

import io.github.lbkones.dbaccess.dll.op.DynamicDDL;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.dbaccess.orm.conditions.UpdateBuild;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import io.github.lbkones.schedule.Easy4jTaskHandler;
import io.github.lbkones.schedule.JobInfo;
import io.github.lbkones.schedule.handler.TaskContext;
import io.github.lbkones.schedule.handler.TaskHandler;
import io.github.lbkones.schedule.history.JobLog;
import io.github.lbkones.pure.core.Assert;
import org.quartz.JobDataMap;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.util.regex.Pattern;

/**
 * 按固定的四位小写十六进制目录盘点 S3 对象数量和字节数。
 * 处理器由 Worker 扫描并注册为单例，每次调用独占一个进度副本，不持有跨页事务。
 * 所有 Worker 使用同一业务库，进程崩溃或换节点后按已提交的页继续。
 */
@Easy4jTaskHandler(S3ScanHandler.NAME)
public final class S3ScanHandler implements TaskHandler {
    public static final String NAME = "inventory.s3";
    public static final int SHARDS = 65_536;
    private static final String SCAN_ID = "scanId";
    private static final String SOURCE_ID = "sourceId";
    private static final String SHARD_INDEX = "shardIndex";
    private static final String PAGE_COUNT = "pageCount";
    private static final Pattern VALID_ID = Pattern.compile("[a-z0-9][a-z0-9._-]{0,63}");

    private final IDBAccess database;
    private final S3Pages pages;

    /**
     * 复用 Worker 本机的客户端和业务数据源。ORM 每次读写独立取得和归还连接，
     * 远程请求、等待限速及重试期间不占用数据库连接。
     *
     * @param source 已建好进度表的共享业务库，连接池由应用管理
     * @param pages 所有任务线程共享的本机客户端，容器负责关闭
     */
    public S3ScanHandler(DataSource source, S3Pages pages) {
        this.database = OrmFactory.getInternal(source, config -> config.setPrintSqlIs(false));
        this.pages = pages;
    }

    /**
     * 由部署程序在首次执行盘点前调用一次，按实体定义创建业务表。已有表只补缺失列。
     *
     * @param source 所有 Worker 使用的业务库，调用方负责关闭连接池
     * @throws RuntimeException 数据库不可用或账号不具备建表权限
     */
    public static void initializeSchema(DataSource source) {
        try (DynamicDDL ddl = new DynamicDDL(source, null, ScanProgress.class)) {
            ddl.autoDDLByJavaClass(true);
        }
    }

    /**
     * 由中心创建固定任务键的周期定义。重复触发同一盘点编号只续扫未完成分片，
     * 单次新盘点也可在控制台手动覆盖 scanId，分发参数中不包含连接和凭据。
     *
     * @param scanId 一次业务盘点的稳定编号，采用小写字母、数字、点、横线或下划线，最长 64 位
     * @param cron 有效的 Quartz 表达式，包含秒字段
     * @return 可交给 Easy4jScheduler.scheduleJob 的任务定义
     * @throws IllegalArgumentException 盘点编号无效
     */
    public static JobInfo job(String scanId, String cron) {
        Assert.isTrue(scanId != null && VALID_ID.matcher(scanId).matches(), "盘点编号无效");
        var parameters = new JobDataMap();
        parameters.put(SCAN_ID, scanId);
        return new JobInfo()
                .setJobGroup("inventory")
                .setJobName("s3")
                .setCronTab(cron)
                .setHandler(NAME)
                .setDispatch(true)
                .setWorkerOnly(true)
                .setAllowConcurrent(false)
                .setShardCount(SHARDS)
                .setJobDataMap(parameters);
    }

    /**
     * 读取当前前缀的断点，逐页拉取并持久化累计结果。已完成的分片直接返回。
     * 校验物理分片数可以阻止控制台误改取值后漏扫或重复扫描。
     *
     * @param context 本次调度的业务参数和逻辑分片，不使用短期调度批次号定位断点
     * @throws InterruptedException Worker 关闭或等待请求时收到中断
     * @throws IllegalArgumentException 参数无效或分片数与存储布局不符
     * @throws IllegalStateException 存储请求失败或其他执行已更新断点
     */
    @Override
    public void execute(TaskContext context) throws InterruptedException {
        var shard = context.getShardInfo();
        Assert.isTrue(shard.shardCount() == SHARDS, "S3 目录布局要求固定 65536 片");
        Object input = context.getParameters().get(SCAN_ID);
        Assert.isTrue(input instanceof String text && VALID_ID.matcher(text).matches(), "盘点编号无效");
        String scanId = (String) input;
        var key = WhereBuild.get()
                .eq(SCAN_ID, scanId)
                .eq(SOURCE_ID, pages.sourceId())
                .eq(SHARD_INDEX, shard.shardIndex());
        ScanProgress progress = database.queryOne(key, ScanProgress.class);
        if (progress == null) {
            progress = new ScanProgress();
            progress.setScanId(scanId);
            progress.setSourceId(pages.sourceId());
            progress.setShardIndex(shard.shardIndex());
        }
        long previous = progress.getPageCount();
        while (!progress.isCompleted()) {
            S3Pages.Page page = pages.read(shard, progress.getNextToken());
            commit(progress, page);
        }
        JobLog.log("盘点 " + scanId + "，分片 " + shard.hexPrefix()
                + "，本次提交页数 " + (progress.getPageCount() - previous)
                + "，累计对象数 " + progress.getObjectCount() + "，累计字节 " + progress.getByteCount());
    }

    /**
     * 每页只写一条 SQL，同时提交统计和令牌。首次提交由联合主键排除并发插入，
     * 后续提交以原页数做条件更新。失去更新权时停止本次调用，不用过时副本覆盖新进度。
     *
     * @param progress 当前工作线程独占的快照，只有成功提交才能进入下一轮
     * @param page 本页统计，末页的下一页令牌为空
     * @throws IllegalStateException 其他执行已经推进当前分片
     * @throws RuntimeException 数据写入失败，补跑时从数据库重新读取最后已提交的快照
     */
    private void commit(ScanProgress progress, S3Pages.Page page) {
        long previous = progress.getPageCount();
        progress.setPageCount(Math.incrementExact(previous));
        progress.setObjectCount(Math.addExact(progress.getObjectCount(), page.objects()));
        progress.setByteCount(progress.getByteCount().add(BigDecimal.valueOf(page.bytes())));
        progress.setNextToken(page.nextToken());
        progress.setCompleted(page.nextToken() == null);
        if (previous == 0) {
            database.save(progress, ScanProgress.class);
            return;
        }
        var change = UpdateBuild.get()
                .set(true, PAGE_COUNT, progress.getPageCount())
                .set(true, "objectCount", progress.getObjectCount())
                .set(true, "byteCount", progress.getByteCount())
                .set(true, "nextToken", progress.getNextToken())
                .set(true, "completed", progress.isCompleted())
                .eq(SCAN_ID, progress.getScanId())
                .eq(SOURCE_ID, progress.getSourceId())
                .eq(SHARD_INDEX, progress.getShardIndex())
                .eq(PAGE_COUNT, previous);
        if (database.update(change, ScanProgress.class) != 1) {
            throw new IllegalStateException("分片断点已变化，停止使用过期的扫描进度");
        }
    }
}
