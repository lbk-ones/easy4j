/**
 * Copyright (c) 2025, libokun(2100370548@qq.com). All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * <p>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.lbkones.common.utils;

import io.github.lbkones.pure.bean.Convert;
import io.github.lbkones.pure.bean.TypeReference;
import io.github.lbkones.pure.bean.TypeUtil;
import org.junit.jupiter.api.Test;

import java.lang.ref.WeakReference;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 从 Convert 的公开入口验证 Hutool 常用方法的输入契约、泛型转换及字节和金额边界。
 */
class ConvertTest {

    /**
     * 验证严格入口、静默入口和显式默认值的区别，以及源码兼容入口的参数顺序。
     */
    @Test
    void appliesDefaultsAndRetainsLegacySourceEntry() {
        assertThat(Convert.convert(Integer.class, "42")).isEqualTo(42);
        assertThat(Convert.convert(Integer.class, null, 9)).isEqualTo(9);
        assertThat(Convert.convert((Type) null, "42", 0)).isEqualTo(42);
        assertThat(Convert.convertQuietly(Integer.class, "no", 9)).isEqualTo(9);
        assertThat(Convert.convertWithCheck(Integer.class, "no", 9, true)).isEqualTo(9);
        assertThatThrownBy(() -> Convert.convert(Integer.class, "no", 9)).isInstanceOf(IllegalArgumentException.class);
        assertThat(TypeUtil.convert("42", Integer.class)).isEqualTo(42);
        assertThat(Convert.<Integer>convertByClassName("int", "7")).isEqualTo(7);
        assertThat(Convert.<int[]>convertByClassName("int[]", List.of("1", 2))).containsExactly(1, 2);
        assertThatThrownBy(() -> Convert.convertByClassName("test.Missing", "0")).isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * 验证常见数值方便方法沿用窄化规则，文本可以带合法的千位分隔符或十六进制前缀。
     */
    @Test
    void convertsScalarsAndValidatesGroupedNumbers() {
        assertThat(Convert.toStr("快速".getBytes(StandardCharsets.UTF_8))).isEqualTo("快速");
        assertThat(Convert.toChar("a")).isEqualTo('a');
        assertThat(Convert.toInt("0x2a")).isEqualTo(42);
        assertThat(Convert.toInt("2,147,483,648")).isEqualTo(Integer.MIN_VALUE);
        assertThat(Convert.toInt("12ms", -1)).isEqualTo(-1);
        assertThat(Convert.toLong("1,2", -1L)).isEqualTo(-1L);
        assertThat(Convert.toByte(257)).isEqualTo((byte) 1);
        assertThat(Convert.toShort("32768")).isEqualTo(Short.MIN_VALUE);
        assertThat(Convert.toDouble("1,002.5")).isEqualTo(1002.5);
        assertThat(Convert.toFloat("0.25")).isEqualTo(0.25f);
        assertThat(Convert.toBool("是")).isTrue();
        assertThat(Convert.toBigInteger("9.8")).isEqualTo(BigInteger.valueOf(9));
        assertThat(Convert.toBigDecimal("0.100")).isEqualTo(new BigDecimal("0.100"));
        assertThat(Convert.toNumber("9.5")).isEqualTo(new BigDecimal("9.5"));
    }

    /**
     * 验证列表、映射、泛型数组及迭代源的元素类型转换。
     */
    @Test
    void convertsContainersWithNestedTypeReferences() {
        TypeReference<Map<String, List<Integer>>> target = new TypeReference<>() {};
        Map<String, List<Integer>> result = Convert.convert(target, Map.of("scores", List.of("2", "3")));
        assertThat(result).containsEntry("scores", List.of(2, 3));
        TypeReference<List<Integer>[]> types = new TypeReference<>() {};
        assertThat(Convert.convert(types, List.of(List.of("7")))).containsExactly(List.of(7));
        TypeReference<Scores<Integer>> beanType = new TypeReference<>() {};
        Scores<Integer> scores = Convert.convert(beanType, Map.of("values", List.of("8", "9")));
        assertThat(scores.values()).containsExactly(8, 9);
        assertThat(Convert.convert(new IntegerListReference() {}, List.of("4", "5"))).containsExactly(4, 5);
        assertThat(Convert.toList(Integer.class, "[1, 2, 3]")).containsExactly(1, 2, 3);
        assertThat(Convert.toList(Integer.class, List.of("4", "5").iterator())).containsExactly(4, 5);
        assertThat(Convert.toList(null)).isEmpty();
        assertThat(Convert.toSet(Long.class, List.of("1", "1", "2"))).containsExactly(1L, 2L);
        Map<String, String> values = new LinkedHashMap<>();
        values.put("02", "5");
        values.put("1", "6");
        values.put("2", "7");
        Map<Integer, Long> sorted = Convert.toMap(TreeMap.class, Integer.class, Long.class, values);
        assertThat(sorted.keySet()).containsExactly(1, 2);
        assertThat(sorted).containsEntry(2, 7L);
    }

    /**
     * 验证数组快捷入口、枚举和 JDK 引用对象。
     */
    @Test
    void convertsArraysEnumsAndReferences() {
        assertThat(Convert.toIntArray(new long[]{7, 8})).containsExactly(7, 8);
        assertThat(Convert.toCharArray("ab")).containsExactly('a', 'b');
        assertThat(Convert.toByteArray(List.of("1", 2))).containsExactly((byte) 1, (byte) 2);
        assertThat(Convert.toBooleanArray(new int[]{1, 0})).containsExactly(true, false);
        assertThat(Convert.toStrArray(new int[]{3, 4})).containsExactly("3", "4");
        assertThat(Convert.toIntArray("invalid")).isNull();
        assertThat(Convert.toEnum(Thread.State.class, "RUNNABLE")).isEqualTo(Thread.State.RUNNABLE);
        assertThat(Convert.toEnum(Thread.State.class, 0)).isEqualTo(Thread.State.NEW);
        TypeReference<Optional<Long>> optional = new TypeReference<>() {};
        assertThat(Convert.convert(optional, Optional.of("11"))).contains(11L);
        TypeReference<WeakReference<Integer>> weak = new TypeReference<>() {};
        assertThat(Convert.convert(weak, new AtomicReference<>("42")).get()).isEqualTo(42);
        assertThat(Convert.convert(AtomicIntegerArray.class, List.of("6")).get(0)).isEqualTo(6);
    }

    /**
     * 验证时间点、小端序、基本类型映射及单位换算。
     */
    @Test
    void convertsDatesTimeUnitsAndLittleEndianValues() {
        Instant stamp = Instant.parse("2024-02-29T12:00:00Z");
        assertThat(Convert.toInstant("2024-02-29T12:00:00Z")).isEqualTo(stamp);
        assertThat(Convert.toInstant(stamp, new Date(0))).isEqualTo(Date.from(stamp));
        assertThat(Convert.toInstantOrDefault("invalid", stamp)).isEqualTo(stamp);
        assertThat(Convert.toDate(stamp.toEpochMilli())).isEqualTo(Date.from(stamp));
        assertThat(Convert.toLocalDateTime("2024-02-29 12:00:00")).isEqualTo(LocalDateTime.of(2024, 2, 29, 12, 0));
        assertThat(Convert.convert(DayOfWeek.class, LocalDate.of(2024, 2, 29))).isEqualTo(DayOfWeek.THURSDAY);
        assertThat(Convert.convertTime(90, TimeUnit.SECONDS, TimeUnit.MINUTES)).isEqualTo(1L);
        assertThat(Convert.wrap(int.class)).isSameAs(Integer.class);
        assertThat(Convert.unWrap(Long.class)).isSameAs(long.class);
        assertThat(Convert.intToBytes(0x0102_0304)).containsExactly(4, 3, 2, 1);
        assertThat(Convert.bytesToInt(Convert.intToBytes(Integer.MIN_VALUE))).isEqualTo(Integer.MIN_VALUE);
        assertThat(Convert.bytesToShort(Convert.shortToBytes((short) -2))).isEqualTo((short) -2);
        assertThat(Convert.bytesToLong(Convert.longToBytes(Long.MIN_VALUE))).isEqualTo(Long.MIN_VALUE);
        assertThat(Convert.byteToUnsignedInt(Convert.intToByte(0xff))).isEqualTo(255);
        assertThat(Convert.toPrimitiveByteArray(513)).containsExactly(1, 2, 0, 0);
    }

    /**
     * 验证 Unicode 代理对、无效转义、十六进制奇数字符及全角排除字符。
     */
    @Test
    void convertsCharacterWidthsAndEncodings() {
        assertThat(Convert.toSBC("A 1", Set.of('A'))).isEqualTo("A　１");
        assertThat(Convert.toDBC("Ａ　１", Set.of('１'))).isEqualTo("A １");
        assertThat(Convert.hexToBytes("a f 1")).containsExactly((byte) 0x0a, (byte) 0xf1);
        assertThatThrownBy(() -> Convert.hexToBytes("xg")).isInstanceOf(IllegalArgumentException.class);
        String text = "A中😀";
        String encoded = "A" + "\\u4e2d" + "\\ud83d" + "\\ude00";
        assertThat(Convert.strToUnicode(text)).isEqualTo(encoded);
        assertThat(Convert.unicodeToStr(encoded + "\\uGGGG")).isEqualTo(text + "\\uGGGG");
        assertThat(Convert.hexToStr(Convert.toHex(text, StandardCharsets.UTF_8), StandardCharsets.UTF_8)).isEqualTo(text);
        assertThat(Convert.convertCharset("cafÃ©", "ISO-8859-1", "UTF-8")).isEqualTo("café");
    }

    /**
     * 验证金额保留两位小数、大整数分组和不合法单位，覆盖 Hutool 的常用示例。
     */
    @Test
    void convertsNumericWordsAndChineseMoneyPrecisely() {
        assertThat(Convert.numberToSimple(1_999)).isEqualTo("2k");
        assertThat(Convert.numberToSimple(12_345)).isEqualTo("1.23w");
        assertThat(Convert.numberToWord(new BigDecimal("1001.02"))).isEqualTo("ONE THOUSAND ONE AND CENTS TWO ONLY");
        assertThat(Convert.numberToChinese(100_000_001, false)).isEqualTo("一亿零一");
        assertThat(Convert.numberToChinese(12.345, true)).isEqualTo("壹拾贰点叁伍");
        assertThat(Convert.chineseToNumber("一亿零三万五千")).isEqualTo(100_035_000);
        assertThat(Convert.chineseToNumber("一百二")).isEqualTo(120);
        assertThat(Convert.digitToChinese(new BigDecimal("67556.32"))).isEqualTo("陆万柒仟伍佰伍拾陆元叁角贰分");
        assertThat(Convert.chineseMoneyToNumber("负壹佰零贰元零伍分")).isEqualTo(new BigDecimal("-102.05"));
        assertThat(Convert.chineseMoneyToNumber("伍分")).isEqualTo(new BigDecimal("0.05"));
        assertThatThrownBy(() -> Convert.chineseMoneyToNumber("壹分贰角")).isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * 用泛型记录组件验证属性转换可以解析声明中的元素类型。
     *
     * @param values 数值列表
     * @param <T> 列表元素类型
     */
    private record Scores<T>(List<T> values) {
    }

    /**
     * 提供间接继承的泛型类型引用。
     */
    private abstract static class IntegerListReference extends TypeReference<List<Integer>> {
    }
}
