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

import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.pure.math.NumberUtil;
import io.github.lbkones.pure.core.ObjectUtil;
import io.github.lbkones.pure.collection.SetUtil;
import io.github.lbkones.pure.bean.TypeUtil;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 验证四个纯 JDK 工具的公开调用契约，覆盖数据顺序、空值以及数值边界。
 */
class PureCoreUtilitiesTest {

    /**
     * 验证 Map 取值复用已有目标类型，缺失值使用默认值，转换沿用 TypeUtil。
     */
    @Test
    void readsMapValuesWithTypeConversionAndDefaults() {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("limit", "24");
        values.put("count", 42L);
        values.put("enabled", "YES");
        values.put("unset", null);
        values.put("invalid", "n/a");
        List<Integer> original = List.of(1, 2);
        values.put("original", original);

        assertThat(MapUtil.getInt(values, "limit")).isEqualTo(24);
        assertThat(MapUtil.getLong(values, "count")).isEqualTo(42L);
        assertThat(MapUtil.getStr(values, "count")).isEqualTo("42");
        assertThat(MapUtil.getBool(values, "enabled")).isTrue();
        assertThat(MapUtil.get(values, "unset", Integer.class, -1)).isEqualTo(-1);
        assertThat(MapUtil.get(values, "absent", Integer.class)).isNull();
        assertThat(MapUtil.get(values, "original", Object.class)).isSameAs(original);
        assertThatThrownBy(() -> MapUtil.getInt(values, "invalid")).isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * 验证映射变换保留顺序，重复的新键取最后一个值，原地删除只影响空值条目。
     */
    @Test
    void transformsMapsWithoutLosingOrderOrNullEntries() {
        Map<String, Integer> source = MapUtil.newHashMap(6, true);
        source.put("first", 7);
        source.put("empty", null);
        source.put("last", 7);
        source.put(null, 8);

        assertThat(MapUtil.filter(source, entry -> entry.getValue() != null).keySet())
                .containsExactly("first", "last", null);
        Map<Integer, String> reversed = MapUtil.reverse(source);
        assertThat(reversed.keySet()).containsExactly(7, null, 8);
        assertThat(reversed).containsEntry(7, "last").containsEntry(null, "empty").containsEntry(8, null);
        Map<String, String> mapped = MapUtil.map(source, (key, value) -> value == null ? null : value.toString());
        assertThat(mapped).containsEntry("first", "7").containsEntry("empty", null);
        assertThat(source).containsKey("empty");
        assertThat(MapUtil.removeNullValue(source)).isSameAs(source).doesNotContainKey("empty");
        assertThat(MapUtil.emptyIfNull(null)).isEmpty();
        assertThatThrownBy(() -> MapUtil.newHashMap(-1)).isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * 验证集合运算使用哈希等价规则，并处理重复元素、空输入和 null 元素。
     */
    @Test
    void computesOrderedSetsWithNullElementsAndUnequalComparators() {
        List<String> first = Arrays.asList("b", null, "b", "a");
        List<String> second = Arrays.asList("a", "c", null, "a");
        assertThat(SetUtil.newLinkedHashSet("b", null, "b", "a")).containsExactly("b", null, "a");
        assertThat(SetUtil.newHashSet(true, first)).containsExactly("b", null, "a");
        assertThat(SetUtil.unionDistinct(first, second, null, List.of("d")))
                .containsExactly("b", null, "a", "c", "d");
        assertThat(SetUtil.intersectionDistinct(first, second))
                .containsExactly(null, "a");
        assertThat(SetUtil.intersectionDistinct(first, second, List.of("a"))).containsExactly("a");
        assertThat(SetUtil.intersectionDistinct(first, second, List.of())).isEmpty();
        assertThat(SetUtil.difference(first, second)).containsExactly("b");
        assertThat(SetUtil.symmetricDifference(first, second)).containsExactly("b", "c");
        Set<String> insensitive = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        insensitive.add("A");
        assertThat(SetUtil.intersectionDistinct(first, insensitive)).isEmpty();
        assertThat(SetUtil.difference(first, Set.of("b"))).containsExactly(null, "a");
        assertThat(SetUtil.unionDistinct(null, null)).isEmpty();
    }

    /**
     * 验证对象判空区别对待空白、零与空容器，迭代器仅检查剩余元素。
     */
    @Test
    void detectsEmptyContainersWithoutConsumingIterators() {
        Iterator<Integer> iterator = List.of(1).iterator();
        assertThat(ObjectUtil.isEmpty(iterator)).isFalse();
        assertThat(iterator.next()).isEqualTo(1);
        assertThat(ObjectUtil.isEmpty(iterator)).isTrue();
        assertThat(ObjectUtil.isEmpty(new int[0])).isTrue();
        assertThat(ObjectUtil.isEmpty(new int[]{0})).isFalse();
        assertThat(ObjectUtil.isEmpty(Optional.empty())).isTrue();
        assertThat(ObjectUtil.isEmpty(OptionalLong.of(0))).isFalse();
        assertThat(ObjectUtil.isEmpty(false)).isFalse();
        assertThat(ObjectUtil.isEmpty(" ")).isFalse();
        assertThat(ObjectUtil.hasEmpty("x", List.of())).isTrue();
        assertThat(ObjectUtil.emptyCount("", 0, null, Optional.empty())).isEqualTo(3);
    }

    /**
     * 验证默认值按需计算，以及对象比较和数组内容比较的独立语义。
     */
    @Test
    void appliesDefaultsLazilyAndComparesValues() {
        AtomicInteger calls = new AtomicInteger();
        assertThat(ObjectUtil.defaultIfNull(7, calls::incrementAndGet)).isEqualTo(7);
        assertThat(calls).hasValue(0);
        assertThat(ObjectUtil.<Integer>defaultIfNull(null, calls::incrementAndGet)).isEqualTo(1);
        assertThat(ObjectUtil.defaultIfBlank(" \t", "fallback")).isEqualTo("fallback");
        assertThat(ObjectUtil.defaultIfEmpty("", "fallback")).isEqualTo("fallback");
        assertThat(ObjectUtil.equal(new BigDecimal("1.0"), new BigDecimal("1.00"))).isTrue();
        assertThat(ObjectUtil.equal(1, 1L)).isFalse();
        assertThat(ObjectUtil.deepEquals(new Object[]{new int[]{1}}, new Object[]{new int[]{1}})).isTrue();
        assertThat(ObjectUtil.compare(null, 1)).isNegative();
        assertThat(ObjectUtil.compare(null, 1, true)).isPositive();
    }

    /**
     * 验证整数端点、溢出、空白、Unicode 数字和数值文本的语法边界。
     */
    @Test
    void validatesIntegerLimitsAndNumberSyntax() {
        assertThat(NumberUtil.isInteger("-2147483648")).isTrue();
        assertThat(NumberUtil.isInteger("+2147483647")).isTrue();
        assertThat(NumberUtil.isInteger("-2147483649")).isFalse();
        assertThat(NumberUtil.isInteger("2147483648")).isFalse();
        assertThat(NumberUtil.isInteger("000000000002147483647")).isTrue();
        assertThat(NumberUtil.isInteger("000000000002147483648")).isFalse();
        assertThat(NumberUtil.isInteger("１２３")).isTrue();
        assertThat(NumberUtil.isInteger(" 0")).isFalse();
        assertThat(NumberUtil.isLong(String.valueOf(Long.MIN_VALUE))).isTrue();
        assertThat(NumberUtil.isLong(String.valueOf(Long.MAX_VALUE))).isTrue();
        assertThat(NumberUtil.isLong("9223372036854775808")).isFalse();
        assertThat(NumberUtil.isLong("0009223372036854775807")).isTrue();
        assertThat(NumberUtil.isLong("+")).isFalse();
        assertThat(NumberUtil.isNumber("-.25E+3")).isTrue();
        assertThat(NumberUtil.isNumber("+0XFA")).isTrue();
        assertThat(NumberUtil.isNumber("3.0D")).isTrue();
        assertThat(NumberUtil.isNumber("1e+")).isFalse();
        assertThat(NumberUtil.isNumber("0x-1")).isFalse();
        assertThatThrownBy(() -> NumberUtil.toBigDecimal("0x-1")).isInstanceOf(NumberFormatException.class);
    }

    /**
     * 验证浮点转十进制保留惯用数值、大整数无溢出，并覆盖舍入模式和除零。
     */
    @Test
    void keepsDecimalArithmeticPreciseAndSharesTypeParsing() {
        assertThat(NumberUtil.add(0.1, 0.2)).isEqualByComparingTo("0.3");
        assertThat(NumberUtil.add(1, null, new BigDecimal("2.25"))).isEqualByComparingTo("3.25");
        assertThat(NumberUtil.sub(0.3f, 0.1f)).isEqualByComparingTo("0.2");
        assertThat(NumberUtil.mul(null, 10)).isEqualByComparingTo("0");
        assertThat(NumberUtil.div(2, 3, 2)).isEqualByComparingTo("0.67");
        assertThat(NumberUtil.div(2, 3, 2, RoundingMode.DOWN)).isEqualByComparingTo("0.66");
        assertThat(NumberUtil.round(new BigDecimal("125"), -1)).isEqualByComparingTo("130");
        assertThat(NumberUtil.compare(new BigInteger("9223372036854775808"), Long.MAX_VALUE)).isPositive();
        assertThat(NumberUtil.equals(10L, new BigDecimal("10.00"))).isTrue();
        assertThat(NumberUtil.toBigDecimal(" -0XFA ")).isEqualByComparingTo("-250");
        assertThat(TypeUtil.convert("-0XFA", BigDecimal.class)).isEqualByComparingTo("-250");
        assertThatThrownBy(() -> NumberUtil.div(1, 0)).isInstanceOf(ArithmeticException.class);
        assertThatThrownBy(() -> NumberUtil.toBigDecimal(Double.NaN)).isInstanceOf(NumberFormatException.class);
    }
}
