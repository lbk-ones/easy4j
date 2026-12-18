package io.github.lbkones.schedule.example.s3scan;

import io.github.lbkones.pure.bean.Convert;
import io.github.lbkones.pure.core.Assert;
import io.github.lbkones.pure.math.RandomUtil;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 通用 S3 桶的键排序与切分规则。范围以 UTF-8 无符号字节序为准，
 * 无需知道对象的目录或前缀。所有切分点只在建计划时计算一次，Worker 从共享表读取。
 */
final class S3KeyOrder {

    /**
     * 只提供无状态的键操作，无需构造实例。
     */
    private S3KeyOrder() {
    }

    /**
     * 有效 UTF-8 的无符号字节序等于 Unicode 码点序。逐码点比较避免为每个对象重复编码，
     * 同时避免 UTF-16 默认排序把补充平面字符排在部分基本平面字符之前。
     *
     * @param left 非空左键，保留原始大小写、空白与组合字符
     * @param right 非空右键，不做路径或 Unicode 归一化
     * @return 负数表示左键在前，零表示相同，正数表示右键在前
     */
    static int compare(String left, String right) {
        int index = 0;
        int common = Math.min(left.length(), right.length());
        while (index < common) {
            int first = left.codePointAt(index);
            int second = right.codePointAt(index);
            if (first != second) {
                return Integer.compare(first, second);
            }
            index += Character.charCount(first);
        }
        return Integer.compare(left.length(), right.length());
    }

    /**
     * 将原始键无损保存为十六进制，避免数据库字符集、尾空格和空字符改变下次请求的起点。
     *
     * @param key S3 原始键，空引用表示这一侧无界或尚未提交
     * @return UTF-8 字节的十六进制，空引用保持为空
     * @throws IllegalArgumentException 键为空串、包含未配对代理项或超过 S3 的 1024 字节限制
     */
    static String encode(String key) {
        if (key == null) {
            return null;
        }
        Assert.isTrue(!key.isEmpty() && key.length() <= 1024 && StandardCharsets.UTF_8.newEncoder().canEncode(key),
                "对象键必须是非空且有效的 UTF-8 文本，最长 1024 字节");
        String hex = Convert.toHex(key, StandardCharsets.UTF_8);
        Assert.isTrue(hex.length() <= 2048, "对象键超过 1024 字节");
        return hex;
    }

    /**
     * 恢复原始键并校验编码，防止被截断或损坏的断点静默变成其他起点。
     *
     * @param hex 数据库中保存的可空十六进制
     * @return 可直接交给 SDK 的原始键，空引用仍表示无界
     * @throws IllegalArgumentException 无效的键编码
     */
    static String decode(String hex) {
        if (hex == null) {
            return null;
        }
        String key = Convert.hexToStr(hex, StandardCharsets.UTF_8);
        Assert.isTrue(hex.equals(encode(key)), "分片边界或断点编码无效");
        return key;
    }

    /**
     * 对已有索引、写入日志或上轮清单的键样本做有界水塘抽样，再以分位点划分区间。
     * 旧样本可缺失真实键，也可以包含已删除的键，样本只影响均衡程度。无样本时直接生成有序边界。
     *
     * @param requested 预期分片数，调用方已限制在 1 到 65536
     * @param samples 可单次迭代的键样本，不可为 null，空集合表示冷启动
     * @return 严格递增的原始切分键，实际分片数为返回长度加一
     * @throws IllegalArgumentException 读到空引用或选入样本的键编码无效
     */
    static List<String> cuts(int requested, Iterable<String> samples) {
        if (requested == 1) {
            return List.of();
        }
        int capacity = requested * 4;
        var sample = new ArrayList<String>(capacity);
        long seen = 0;
        for (String key : samples) {
            Assert.notNull(key, "键样本不能包含 null");
            long position = seen < capacity ? seen : Math.floorMod(RandomUtil.randomLong(), seen + 1);
            seen++;
            if (position < capacity) {
                encode(key);
                if (position == sample.size()) {
                    sample.add(key);
                } else {
                    sample.set((int) position, key);
                }
            }
        }
        var cuts = new ArrayList<String>(requested - 1);
        if (sample.isEmpty()) {
            for (int i = 1; i < requested; i++) {
                cuts.add(coldCut(i, requested));
            }
            return cuts;
        }
        sample.sort(S3KeyOrder::compare);
        /*
         * 等于切分点的键属于左片。重复分位点只保留一次，避免重复边界产生空区间。
         * 即使样本全部相同，首尾无界的两个区间仍会覆盖整个桶。
         */
        for (int i = 1; i < requested; i++) {
            int index = (int) (((long) i * sample.size() - 1) / requested);
            String cut = sample.get(index);
            if (cuts.isEmpty() || !cut.equals(cuts.get(cuts.size() - 1))) {
                cuts.add(cut);
            }
        }
        return cuts;
    }

    /**
     * 没有样本时，给常见可打印 ASCII 键分配一半切分空间，其余均分给基本平面与补充平面。
     * 这些是字典序分界线，键可以包含控制字符或任意其他前缀，首尾开口覆盖所有未列出的值。
     * 冷启动无法预知热点，键高度集中时应提供样本。
     *
     * @param index 内部切分点序号，从 1 到 count 减 1
     * @param count 已校验的预期分片数
     * @return 可作为 StartAfter 使用的合成键，不要求对应真实对象
     */
    private static String coldCut(int index, int count) {
        int position = index * 4;
        if (position < 2 * count) {
            /*
             * 可打印 ASCII 区间从空格到波浪号，三个字符已有 95 的三次方个不同位置。
             */
            int rank = (int) ((long) position * 95 * 95 * 95 / (2 * count));
            char[] chars = new char[3];
            for (int digit = chars.length - 1; digit >= 0; digit--) {
                chars[digit] = (char) (' ' + rank % 95);
                rank /= 95;
            }
            return new String(chars);
        }
        if (position < 3 * count) {
            int code = 0x80 + (int) ((long) (position - 2 * count) * (0x10000 - 0x80 - 0x800) / count);
            if (code >= Character.MIN_SURROGATE) {
                code += 0x800;
            }
            return Character.toString(code);
        }
        return Character.toString(0x10000 + (int) ((long) (position - 3 * count) * 0x100000 / count));
    }
}
