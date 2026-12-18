package io.github.lbkones.schedule.example.s3scan;

import io.github.lbkones.dbaccess.dll.op.DynamicDDL;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import io.github.lbkones.schedule.JobInfo;
import io.github.lbkones.pure.core.Assert;
import io.github.lbkones.pure.crypto.DigestUtil;
import io.github.lbkones.pure.text.StrUtil;
import org.quartz.JobDataMap;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.util.ArrayList;
import java.util.regex.Pattern;

/**
 * 在中心或部署程序中一次性划定全桶扫描范围。计划和断点共用一张业务表，
 * 同一盘点编号只能建一次，恢复时从表中读取，避免重新抽样导致覆盖范围变化。
 * 本类无需 S3 凭据，不持有数据库连接，数据源由应用管理。
 */
public final class S3RangePlan {
    static final String SCAN_ID = "scanId";
    static final String SHARD_INDEX = "shardIndex";
    private static final Pattern VALID_ID = Pattern.compile("[a-z0-9][a-z0-9._-]{0,63}");
    private static final int INSERT_BATCH = 256;
    private static final int MAX_RANGES = 65_536;

    private final String sourceId;
    private final IDBAccess database;
    private final TransactionTemplate transaction;

    /**
     * 将计划绑定到与 Worker 一致的存储范围。原前缀模式的 inventory.root 不参与整桶盘点。
     *
     * @param source 与所有 Worker 共享的业务数据源
     * @param endpoint 与 Worker 完全一致的 HTTPS 端点，不含凭据
     * @param region 桶所在区域，不可为空
     * @param bucket 通用桶名称，不可为空
     * @throws IllegalArgumentException 缺少连接信息
     */
    public S3RangePlan(DataSource source, String endpoint, String region, String bucket) {
        Assert.isTrue(endpoint != null && endpoint.startsWith("https://")
                && StrUtil.isNotBlank(region) && StrUtil.isNotBlank(bucket), "请指定 HTTPS 端点、区域和桶名");
        sourceId = sourceId(endpoint, region, bucket);
        database = OrmFactory.getInternal(source, config -> config.setInTransaction(true).setPrintSqlIs(false));
        transaction = new TransactionTemplate(new DataSourceTransactionManager(source));
    }

    /**
     * 在规划端和执行端用相同的规则绑定整桶范围。中心无需加载 MinIO 的 HTTP 客户端，
     * 也不读取只对前缀模式生效的根目录配置。
     *
     * @param endpoint Worker 配置的 HTTPS 端点
     * @param region 桶所在区域
     * @param bucket 目标桶名
     * @return 用于区分存储范围的 SHA-256 摘要
     */
    static String sourceId(String endpoint, String region, String bucket) {
        return DigestUtil.sha256Hex(String.join("\n", endpoint, region, bucket));
    }

    /**
     * 由部署程序在首次建计划之前调用，建表操作独立于发布计划的业务事务。
     *
     * @param source 已配置建表权限的共享数据源
     * @throws RuntimeException 建表失败或数据库不可用
     */
    public static void initializeSchema(DataSource source) {
        try (DynamicDDL ddl = new DynamicDDL(source, null, RangeProgress.class)) {
            ddl.autoDDLByJavaClass(true);
        }
    }

    /**
     * 校验用于关联控制台参数和业务进度的盘点编号，防止空条件扩大查询范围。
     *
     * @param value 控制台参数或应用传入的标识
     * @return 校验通过的原始字符串
     * @throws IllegalArgumentException 非字符串、长度超限或含有不允许的字符
     */
    static String scanId(Object value) {
        Assert.isTrue(value instanceof String text && VALID_ID.matcher(text).matches(), "盘点编号无效");
        return (String) value;
    }

    /**
     * 发布一次不可变的区间计划。只持有有限样本和一批待保存行，所有批次在同一事务提交。
     * 同名计划并发创建时由联合主键使竞争者回滚，不能修改任何已保存的进度。
     *
     * @param id 新的业务盘点编号，最多 64 位，可用小写字母、数字、点、短横线和下划线
     * @param desiredShards 预期分片数，1 到 65536
     * @param samples 有代表性的键样本，来源由调用方管理，空集合表示直接生成分界线
     * @return 实际分片数，样本过少或分位点重复时可能低于预期
     * @throws IllegalArgumentException 编号、片数或样本不合法
     * @throws IllegalStateException 该编号已存在，应直接读取计划
     * @throws RuntimeException 计划写入失败，事务整体回滚
     */
    public int create(String id, int desiredShards, Iterable<String> samples) {
        String scanId = scanId(id);
        Assert.isTrue(desiredShards >= 1 && desiredShards <= MAX_RANGES, "分片数应在 1 到 65536 之间");
        Assert.notNull(samples, "请传入样本或空集合");
        Assert.state(first(scanId) == null, "盘点编号已存在，请复用已发布的计划");
        var cuts = S3KeyOrder.cuts(desiredShards, samples);
        int count = cuts.size() + 1;
        transaction.executeWithoutResult(status -> {
            var rows = new ArrayList<RangeProgress>(INSERT_BATCH);
            String lower = null;
            for (int index = 0; index < count; index++) {
                /*
                 * 相邻两行直接复用同一分界值，前一行包含此键，后一行从它之后开始。
                 * 首片没有下界，尾片没有上界，样本中未出现的键也有唯一归属。
                 */
                String upper = index < cuts.size() ? S3KeyOrder.encode(cuts.get(index)) : null;
                var row = new RangeProgress();
                row.setScanId(scanId);
                row.setSourceId(sourceId);
                row.setShardCount(count);
                row.setShardIndex(index);
                row.setLowerHex(lower);
                row.setUpperHex(upper);
                rows.add(row);
                lower = upper;
                if (rows.size() == INSERT_BATCH || index == count - 1) {
                    database.save(rows, RangeProgress.class);
                    rows.clear();
                }
            }
        });
        return count;
    }

    /**
     * 在发布计划的事务提交后注册或恢复周期任务，Quartz 只保存业务编号和实际片数。
     * 同键的后续批次串行，单批内的分片可并行，中心不回退执行存储操作。
     *
     * @param id 已发布且来源匹配的业务盘点编号
     * @param cron Quartz 表达式，包含秒字段
     * @return 可直接交给 Easy4jScheduler.scheduleJob 的周期定义
     * @throws IllegalArgumentException 编号不合法
     * @throws IllegalStateException 计划不存在或存储范围不匹配
     */
    public JobInfo job(String id, String cron) {
        String scanId = scanId(id);
        var plan = first(scanId);
        Assert.state(plan != null && sourceId.equals(plan.getSourceId()), "找不到该桶对应的已发布盘点计划");
        var data = new JobDataMap();
        data.put(SCAN_ID, scanId);
        return new JobInfo()
                .setJobGroup("inventory")
                .setJobName("s3-range")
                .setHandler(S3RangeScanHandler.NAME)
                .setDispatch(true)
                .setWorkerOnly(true)
                .setAllowConcurrent(false)
                .setShardCount(plan.getShardCount())
                .setJobDataMap(data)
                .setCronTab(cron);
    }

    /**
     * 联合主键定位计划首行。全部边界在一个事务发布，因此无需逐行重读以确定实际片数。
     *
     * @param scanId 已校验的盘点编号
     * @return 首行，未发布时为空
     */
    private RangeProgress first(String scanId) {
        return database.queryOne(WhereBuild.get().eq(SCAN_ID, scanId).eq(SHARD_INDEX, 0), RangeProgress.class);
    }
}
