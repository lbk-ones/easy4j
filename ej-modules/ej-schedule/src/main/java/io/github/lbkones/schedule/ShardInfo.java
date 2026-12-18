package io.github.lbkones.schedule;

import io.github.lbkones.pure.bean.Convert;
import io.github.lbkones.pure.core.Assert;
import io.github.lbkones.pure.crypto.DigestUtil;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;
import org.quartz.JobDetail;
import org.quartz.JobExecutionContext;

import java.util.HexFormat;

/**
 * 描述同一次触发内的逻辑分片。分片与节点数量无关，业务按数据布局选用取模、
 * 跳跃一致性哈希、连续区间或十六进制前缀。读写两端必须使用相同算法和分片总数。
 * 快照不可变，原任务从 Quartz 执行上下文读取，具名处理器从 TaskContext 读取。
 * 普通任务按第 0 片、共 1 片处理，不分配额外的批次号。
 *
 * @param batchId 本次分片触发共用的批次号，普通任务为空
 * @param shardIndex 从 0 开始的分片编号，必须小于分片总数
 * @param shardCount 分片总数，范围为 1 到 {@value ScheduleConstants#MAX_SHARD_COUNT}
 */
public record ShardInfo(String batchId, int shardIndex, int shardCount) {
    public static final ShardInfo SINGLE = new ShardInfo(null, 0, 1);

    /*
     * Lamping 和 Veach 的跳跃一致性哈希使用固定的 64 位线性同余序列，
     * 取状态的高 31 位计算下一个候选编号。更改这些参数将改变已有键的分片归属。
     */
    private static final long JUMP_MULTIPLIER = 2_862_933_555_777_941_757L;
    private static final int JUMP_BITS = 31;

    /**
     * 在业务入口之前校验分片范围，避免无效编号造成数据遗漏。
     *
     * @param batchId 同一触发的批次号，多分片时必填
     * @param shardIndex 本片编号，从 0 开始
     * @param shardCount 任务定义中的分片总数
     * @throws IllegalArgumentException 分片范围非法或多分片缺少批次号
     */
    public ShardInfo {
        validateCount(shardCount);
        if (shardIndex < 0 || shardIndex >= shardCount) {
            throw new IllegalArgumentException("分片编号应在 0 到 " + (shardCount - 1) + " 之间");
        }
        if (shardCount > 1 && StrUtil.isBlank(batchId)) {
            throw new IllegalArgumentException("分片执行缺少批次号");
        }
    }

    /**
     * 判断数值业务键是否属于本片。负数也映射到非负编号，普通任务接收全部数据。
     *
     * @param key 稳定的业务主键或由业务计算的稳定哈希值
     * @return 该键按当前分片总数取模后是否等于本片编号
     */
    public boolean matches(long key) {
        return Math.floorMod(key, shardCount) == shardIndex;
    }

    /**
     * 生成可在写入和调度时重复计算的字符串分片键。原文按 UTF-8 编码并计算 SHA-256，
     * 取摘要前八字节按小端序解释为有符号长整数，保留原文中的大小写和空白。
     *
     * @param key 非空引用的稳定业务键，允许空字符串
     * @return 可传给取模或一致性哈希算法的 64 位键，不保证唯一
     * @throws IllegalArgumentException 传入 null
     */
    public static long hashKey(String key) {
        Assert.notNull(key, "字符串分片键不能为 null");
        return Convert.bytesToLong(DigestUtil.sha256().digest(key));
    }

    /**
     * 先按 {@link #hashKey(String)} 计算稳定数值，再按分片数取模。
     *
     * @param key 非空引用的字符串业务键，允许空字符串
     * @return 当前分片是否负责该键
     * @throws IllegalArgumentException 传入 null
     */
    public boolean matches(String key) {
        return matches(hashKey(key));
    }

    /**
     * 通过跳跃一致性哈希直接计算目标分片，适合在数据写入时预先建立分片索引。
     * 编号必须从零连续递增，扩容时已有键只会留在原片或迁往新增片。
     *
     * @param key 稳定数值键，字符串可先通过 {@link #hashKey(String)} 转换
     * @param shardCount 分片总数，范围为 1 到 {@value ScheduleConstants#MAX_SHARD_COUNT}
     * @return 从零开始的目标分片编号
     * @throws IllegalArgumentException 分片总数越界
     */
    public static int consistentIndex(long key, int shardCount) {
        validateCount(shardCount);
        long current = 0;
        while (true) {
            /*
             * 递推按模 2 的 64 次方回绕。无符号右移后加一得到 1 到 2 的 31 次方的分母。
             * 用整数除法对下一跳向下取整，分子最多占 56 位，下一跳必定严格大于当前编号。
             */
            key = key * JUMP_MULTIPLIER + 1;
            long denominator = (key >>> (Long.SIZE - JUMP_BITS)) + 1;
            long next = ((current + 1) << JUMP_BITS) / denominator;
            if (next >= shardCount) {
                return (int) current;
            }
            current = next;
        }
    }

    /**
     * 按跳跃一致性哈希判断数值键的归属，适合分片数会调整的任务。
     *
     * @param key 稳定数值键，支持负数
     * @return 当前分片是否负责该键
     */
    public boolean matchesConsistent(long key) {
        return consistentIndex(key, shardCount) == shardIndex;
    }

    /**
     * 以字符串的稳定分片键作为跳跃一致性哈希的输入。
     *
     * @param key 非空引用的字符串业务键，允许空字符串
     * @return 当前分片是否负责该键
     * @throws IllegalArgumentException 传入 null
     */
    public boolean matchesConsistent(String key) {
        return matchesConsistent(hashKey(key));
    }

    /**
     * 将统一的整数区间均分为连续子区间，前面的分片依次多取一个余数单位。
     * 输入可跨越零点及长整数的正负边界。所有分片应使用同一批次冻结的起止值。
     *
     * @param startInclusive 全量范围起点，包含
     * @param endExclusive 全量范围终点，不包含，必须大于或等于起点
     * @return 当前分片对应的左闭右开区间，数据不足时尾部分片的区间为空
     * @throws IllegalArgumentException 终点小于起点
     */
    public Range range(long startInclusive, long endExclusive) {
        Assert.isTrue(startInclusive <= endExclusive, "分片范围的终点不能小于起点");
        /*
         * 差值最大可达 2 的 64 次方减一，按无符号宽度计算商和余数。
         * 偏移量与起点以 64 位补码相加，最终边界必在输入区间内，避免浮点取整丢失尾部数据。
         */
        long length = endExclusive - startInclusive;
        long size = Long.divideUnsigned(length, shardCount);
        long remainder = Long.remainderUnsigned(length, shardCount);
        long start = startInclusive + size * shardIndex + Math.min(shardIndex, remainder);
        long end = start + size + (shardIndex < remainder ? 1 : 0);
        return new Range(start, end);
    }

    /**
     * 不可变的左闭右开区间，可直接作为范围查询的上下界。
     *
     * @param startInclusive 包含在区间内的起点
     * @param endExclusive 不包含在区间内的终点，等于起点时表示空区间
     */
    public record Range(long startInclusive, long endExclusive) {
        /**
         * 校验边界顺序，避免调用方把反向区间误当作空区间。
         *
         * @param startInclusive 包含的起点
         * @param endExclusive 不包含的终点
         * @throws IllegalArgumentException 终点小于起点
         */
        public Range {
            Assert.isTrue(startInclusive <= endExclusive, "分片范围的终点不能小于起点");
        }

        /**
         * 判断是否可以跳过本片查询。
         *
         * @return 区间不含任何整数时为真
         */
        public boolean isEmpty() {
            return startInclusive == endExclusive;
        }
    }

    /**
     * 根据分片编号生成定宽的小写十六进制前缀，供按十六进制键组织的对象存储按前缀列举。
     * 例如 256 片中的第 10 号分片返回 0a，单片没有前缀约束。
     *
     * @return 保留前导零的前缀，分片数为 1 时返回空字符串
     * @throws IllegalStateException 分片总数不是 16 的非负整数次幂
     */
    public String hexPrefix() {
        if (shardCount == 1) {
            return SP.EMPTY;
        }
        int bits = Integer.numberOfTrailingZeros(shardCount);
        Assert.state(Integer.bitCount(shardCount) == 1 && bits % 4 == 0,
                "十六进制前缀要求分片总数为 16 的非负整数次幂");
        return HexFormat.of().toHexDigits(shardIndex, bits / 4);
    }

    /**
     * 在原始类任务或注解方法中读取正在执行的分片。
     * 只读取执行上下文临时属性，手动输入的同名业务参数不能改变本片编号。
     *
     * @param context Quartz 本次执行的非空上下文
     * @return 当前分片，未分片或直接使用原生 Quartz 时返回普通任务快照
     */
    public static ShardInfo current(JobExecutionContext context) {
        return context.get(ShardInfo.class) instanceof ShardInfo info ? info : SINGLE;
    }

    /**
     * 从受管任务定义读取本次触发使用的分片数，兼容升级前未保存该键的定义。
     *
     * @param detail 当前触发或控制台读取的持久任务定义
     * @return 原生任务或缺省配置返回 1
     * @throws IllegalArgumentException 持久化的分片数超出允许范围
     */
    public static int count(JobDetail detail) {
        var data = detail.getJobDataMap();
        if (!RoutingJob.class.isAssignableFrom(detail.getJobClass()) || !data.containsKey(ScheduleConstants.SHARD_COUNT)) {
            return 1;
        }
        return validateCount(data.getIntValue(ScheduleConstants.SHARD_COUNT));
    }

    /**
     * 限制单次触发产生的执行数量，避免输入错误导致大量分发。
     *
     * @param count 注解、动态注册或管理端给出的分片数
     * @return 通过校验的原值
     * @throws IllegalArgumentException 数量小于 1 或超过单批上限
     */
    public static int validateCount(int count) {
        if (count < 1 || count > ScheduleConstants.MAX_SHARD_COUNT) {
            throw new IllegalArgumentException("分片数应在 1 到 " + ScheduleConstants.MAX_SHARD_COUNT + " 之间");
        }
        return count;
    }

    /**
     * 控制台只能更新可保留的受管定义。一次性任务可能已经被删除，
     * 保存执行数据的任务则可能在运行结束后覆盖管理员刚写入的分片配置。
     *
     * @param detail 已读取的任务，任务不存在时允许为空
     * @return 可在控制台修改分片数时为真
     */
    public static boolean editable(JobDetail detail) {
        return detail != null && detail.isDurable() && !detail.isPersistJobDataAfterExecution()
                && RoutingJob.class.isAssignableFrom(detail.getJobClass());
    }
}
