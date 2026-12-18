package io.github.lbkones.schedule;

import org.junit.jupiter.api.Test;

import java.math.BigInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 用固定测试向量检查跨节点键归属，用大整数独立验证超长区间的划分。
 * 所有算法仅依据键和逻辑分片，不需要启动调度器或注册真实节点。
 */
class ScheduleShardAlgorithmTest {

    /**
     * 固定 UTF-8 编码、摘要字节顺序和负数取模规则，确保空文本与含空白的文本都可作为键。
     */
    @Test
    void hashesExactUtf8KeysAndPreservesNumericModulo() {
        assertEquals(1_449_310_910_991_872_227L, ShardInfo.hashKey(""));
        assertEquals(-35_364_924_160_497_354L, ShardInfo.hashKey(" "));
        assertEquals(-1_527_000_031_757_436_742L, ShardInfo.hashKey("abc"));
        assertEquals(3_350_522_304_304_748_079L, ShardInfo.hashKey("订单/上海🧭"));
        assertThrows(IllegalArgumentException.class, () -> ShardInfo.SINGLE.matches(null));
        assertThrows(IllegalArgumentException.class, () -> ShardInfo.SINGLE.matchesConsistent(null));

        var shard = new ShardInfo("batch", 51, 97);
        assertTrue(shard.matches("abc"));
        assertTrue(shard.matches(51 - 97));
        assertFalse(shard.matches(52));
        assertTrue(ShardInfo.SINGLE.matches(Long.MIN_VALUE));
    }

    /**
     * 对照跳跃一致性哈希的参考计算值，验证高位为一的键和最大分片数。
     * 同一字符串在不同批次中应该映射到同一编号。
     */
    @Test
    void routesConsistentKeysIndependentlyOfBatch() {
        assertEquals(0, ShardInfo.consistentIndex(0, 97));
        assertEquals(55, ShardInfo.consistentIndex(1, 97));
        assertEquals(92, ShardInfo.consistentIndex(-1, 97));
        assertEquals(5_801_265, ShardInfo.consistentIndex(Long.MIN_VALUE, 16_777_216));
        assertEquals(2_992_939, ShardInfo.consistentIndex(Long.MAX_VALUE, 16_777_216));
        assertTrue(new ShardInfo("first", 27, 97).matchesConsistent("订单/上海🧭"));
        assertTrue(new ShardInfo("second", 27, 97).matchesConsistent(ShardInfo.hashKey("订单/上海🧭")));
        assertFalse(new ShardInfo("second", 28, 97).matchesConsistent("订单/上海🧭"));
        assertThrows(IllegalArgumentException.class, () -> ShardInfo.consistentIndex(1, 0));
        assertThrows(IllegalArgumentException.class, () -> ShardInfo.consistentIndex(1, 16_777_217));
    }

    /**
     * 从十片增加到十一片，检查所有移动的键只迁往新增片，且远少于直接变更取模基数的移动量。
     */
    @Test
    void expandsOnlyIntoNewShard() {
        int moved = 0;
        int movedByModulo = 0;
        for (long key = -5_000; key < 5_000; key++) {
            int before = ShardInfo.consistentIndex(key, 10);
            int after = ShardInfo.consistentIndex(key, 11);
            if (before != after) {
                assertEquals(10, after);
                moved++;
            }
            if (Math.floorMod(key, 10) != Math.floorMod(key, 11)) {
                movedByModulo++;
            }
        }
        assertTrue(moved > 0 && moved < movedByModulo);
    }

    /**
     * 使用大整数覆盖宽度超过有符号长整数的情况，包括首片宽度恰为 2 的 63 次方的两片划分。
     * 按顺序拼接应无缝覆盖原区间，余数由编号最小的分片各取一个。
     */
    @Test
    void dividesFullWidthWithoutOverflowOrGaps() {
        BigInteger width = BigInteger.valueOf(Long.MAX_VALUE).subtract(BigInteger.valueOf(Long.MIN_VALUE));
        for (int count : new int[]{1, 2, 3, 37}) {
            BigInteger[] parts = width.divideAndRemainder(BigInteger.valueOf(count));
            long boundary = Long.MIN_VALUE;
            for (int index = 0; index < count; index++) {
                var slice = new ShardInfo("batch", index, count).range(Long.MIN_VALUE, Long.MAX_VALUE);
                assertEquals(boundary, slice.startInclusive());
                BigInteger expected = index < parts[1].intValueExact() ? parts[0].add(BigInteger.ONE) : parts[0];
                BigInteger size = BigInteger.valueOf(slice.endExclusive()).subtract(BigInteger.valueOf(boundary));
                assertEquals(expected, size);
                boundary = slice.endExclusive();
            }
            assertEquals(Long.MAX_VALUE, boundary);
        }
    }

    /**
     * 被分配的数据少于分片总数时，尾片必须为空且落在终点，反向范围应直接拒绝。
     */
    @Test
    void putsEmptySlicesAtTheEnd() {
        assertEquals(new ShardInfo.Range(-1, 0), new ShardInfo("batch", 0, 4).range(-1, 1));
        assertEquals(new ShardInfo.Range(0, 1), new ShardInfo("batch", 1, 4).range(-1, 1));
        assertEquals(new ShardInfo.Range(1, 1), new ShardInfo("batch", 2, 4).range(-1, 1));
        assertTrue(new ShardInfo("batch", 3, 4).range(-1, 1).isEmpty());
        assertTrue(ShardInfo.SINGLE.range(9, 9).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> ShardInfo.SINGLE.range(9, 8));
        assertThrows(IllegalArgumentException.class, () -> new ShardInfo.Range(9, 8));
    }

    /**
     * 六位前缀要保留前导零并覆盖最后一个编号。非 16 的幂无法用等宽十六进制前缀完整覆盖。
     */
    @Test
    void generatesFixedWidthLowercasePrefixes() {
        assertEquals("", ShardInfo.SINGLE.hexPrefix());
        assertEquals("a", new ShardInfo("batch", 10, 16).hexPrefix());
        assertEquals("0a", new ShardInfo("batch", 10, 256).hexPrefix());
        assertEquals("00000a", new ShardInfo("batch", 10, 16_777_216).hexPrefix());
        assertEquals("ffffff", new ShardInfo("batch", 16_777_215, 16_777_216).hexPrefix());
        assertThrows(IllegalStateException.class, () -> new ShardInfo("batch", 0, 32).hexPrefix());
        assertThrows(IllegalStateException.class, () -> new ShardInfo("batch", 0, 48).hexPrefix());
    }
}
