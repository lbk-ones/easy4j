package io.github.lbkones.schedule.example.s3scan;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * 用 JDK 的无符号字节比较独立验证盘点区间的顺序和归属。
 * 测试只生成分界键与样本，不依赖数据库、对象存储服务或真实桶中的目录结构。
 */
class S3ScanKeyOrderTest {
    private static final List<String> KEYS = List.of(
            "\0", "\t", "\r\n", " ", "  ", " B", "+%2F/", "A", "A ", "A\0", "a",
            "e\u0301", "é", "\u007f", "\u0080", "\u07ff", "\u0800", "目录/file",
            "\ud7ff", "\ue000", "\ufffd", Character.toString(0x10000), "😀", "😀/子项",
            "😀/\ue000", "😀/🧭", Character.toString(Character.MAX_CODE_POINT));

    /**
     * 覆盖单片、无法整除二或四的规模，以及最大无样本计划。
     * 仅保留上一个边界的字节数组，逐对检查相邻项，遍历次数与分片数成正比。
     *
     * @param requested 希望冷启动时生成的分片数，取值为 1 到 65536
     */
    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 4, 5, 7, 8, 13, 31, 95, 96, 257, 1024, 65_536})
    void generatesStrictlyIncreasingColdCuts(int requested) {
        var cuts = S3KeyOrder.cuts(requested, List.of());
        assertEquals(requested - 1, cuts.size());
        byte[] previous = null;
        for (int index = 0; index < cuts.size(); index++) {
            String key = cuts.get(index);
            byte[] current = key.getBytes(UTF_8);
            if (current.length == 0 || current.length > 1024 || !key.equals(new String(current, UTF_8))) {
                fail("无效的 UTF-8 切分键，位置 " + index);
            }
            if (previous != null && Arrays.compareUnsigned(previous, current) >= 0) {
                fail("切分键没有严格递增，位置 " + index);
            }
            previous = current;
        }
    }

    /**
     * 对比包括共享前缀、私用区与补充平面的原始键。
     * 这几类字符可同时暴露按有符号字节、按 UTF-16 码元比较和提前归一化的偏差。
     */
    @Test
    void comparesExactKeysInUnsignedUtf8Order() {
        for (String left : KEYS) {
            for (String right : KEYS) {
                int expected = Arrays.compareUnsigned(left.getBytes(UTF_8), right.getBytes(UTF_8));
                assertEquals(Integer.signum(expected), Integer.signum(S3KeyOrder.compare(left, right)));
            }
        }
    }

    /**
     * 重复分位点只生成一条边界。完全重复的样本超过抽样容量，即使发生随机替换，
     * 仍应稳定保留一个切分点。样本以外的键也必须被首尾开口的区间完整覆盖。
     */
    @Test
    void collapsesDuplicateCutsAndAssignsUnseenKeysExactlyOnce() {
        var duplicates = List.of("😀", "\ue000", " B", "目录/file", " B", "\ue000", "目录/file", "😀");
        var mixed = S3KeyOrder.cuts(8, duplicates);
        assertEquals(List.of(" B", "目录/file", "\ue000", "😀"), mixed);
        var repeated = S3KeyOrder.cuts(4, Collections.nCopies(128, "\t"));
        assertEquals(List.of("\t"), repeated);
        var single = S3KeyOrder.cuts(1, duplicates);
        assertEquals(List.of(), single);

        /*
         * 仅对小规模计划枚举区间。StartAfter 排除左边界，右边界相等时仍属于本片。
         * 用原始 UTF-8 中严格小于待查键的分界数量，独立推导应负责该键的分片编号。
         */
        for (var cuts : List.of(mixed, repeated, single)) {
            for (String key : KEYS) {
                int expected = 0;
                int matches = 0;
                int owner = -1;
                for (int index = 0; index <= cuts.size(); index++) {
                    boolean afterStart = index == 0 || S3KeyOrder.compare(cuts.get(index - 1), key) < 0;
                    boolean withinEnd = index == cuts.size() || S3KeyOrder.compare(key, cuts.get(index)) <= 0;
                    if (afterStart && withinEnd) {
                        owner = index;
                        matches++;
                    }
                    if (index < cuts.size()
                            && Arrays.compareUnsigned(cuts.get(index).getBytes(UTF_8), key.getBytes(UTF_8)) < 0) {
                        expected++;
                    }
                }
                assertEquals(1, matches);
                assertEquals(expected, owner);
            }
        }
    }

    /**
     * 逐字节对照十六进制断点，验证空引用、空白、控制字符和最大长度的多字节键均可精确恢复。
     */
    @Test
    void roundTripsOriginalKeysAtUtf8ByteLimit() {
        assertNull(S3KeyOrder.encode(null));
        assertNull(S3KeyOrder.decode(null));
        for (String key : KEYS) {
            String encoded = S3KeyOrder.encode(key);
            assertEquals(HexFormat.of().formatHex(key.getBytes(UTF_8)), encoded);
            assertEquals(key, S3KeyOrder.decode(encoded));
        }
        String limit = "😀".repeat(256);
        String encoded = S3KeyOrder.encode(limit);
        assertEquals(2048, encoded.length());
        assertEquals(limit, S3KeyOrder.decode(encoded));
        assertThrows(IllegalArgumentException.class, () -> S3KeyOrder.encode(limit + "a"));
    }

    /**
     * 遇到非法原键、损坏的 UTF-8 或截断的断点时必须拒绝，不能静默替换字符后继续扫描。
     */
    @Test
    void rejectsInvalidKeysAndCorruptedCheckpoints() {
        for (String key : List.of("", "\ud800", "A\udc00", "a".repeat(1025))) {
            assertThrows(IllegalArgumentException.class, () -> S3KeyOrder.encode(key));
            assertThrows(IllegalArgumentException.class, () -> S3KeyOrder.cuts(2, List.of(key)));
        }
        assertThrows(IllegalArgumentException.class, () -> S3KeyOrder.cuts(2, Arrays.asList("A", null)));
        for (String hex : List.of("", "0", "00 00", "gg", "80", "c080", "eda080", "f09f98", "61".repeat(1025))) {
            assertThrows(IllegalArgumentException.class, () -> S3KeyOrder.decode(hex));
        }
    }
}
