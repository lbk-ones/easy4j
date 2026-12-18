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

import io.github.lbkones.pure.collection.MapDifference;
import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.pure.collection.Maps;
import io.github.lbkones.pure.collection.SortedMapDifference;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 验证 Maps 静态调用入口的工厂、快照、差异和实时视图，以及 MapUtil 原有复制语义。
 */
class MapsCompatibilityTest {
    /**
     * 验证各类工厂能静态推导具体类型，保留预期顺序及可修改性。
     */
    @Test
    void supportsFactoriesWithTargetTypeInference() {
        HashMap<String, Integer> copy = Maps.newHashMap(Map.of("first", 1));
        LinkedHashMap<String, Integer> ordered = Maps.newLinkedHashMapWithExpectedSize(2);
        ConcurrentMap<String, Integer> concurrent = Maps.newConcurrentMap();
        TreeMap<String, Integer> sorted = Maps.newTreeMap(Comparator.reverseOrder());
        EnumMap<Action, Integer> enumMap = Maps.newEnumMap(Action.class);
        IdentityHashMap<String, Integer> identity = Maps.newIdentityHashMap();
        ordered.put("first", 1);
        ordered.put("second", 2);
        concurrent.put("first", 1);
        sorted.putAll(ordered);
        enumMap.put(Action.CLOSE, 2);
        identity.put(new String("equal"), 1);
        identity.put(new String("equal"), 2);

        assertThat(copy).containsEntry("first", 1);
        assertThat(Maps.newLinkedHashMap(ordered).keySet()).containsExactly("first", "second");
        assertThat(concurrent).containsEntry("first", 1);
        assertThat(Maps.newTreeMap(sorted).keySet()).containsExactly("second", "first");
        assertThat(Maps.newEnumMap(enumMap)).containsEntry(Action.CLOSE, 2);
        assertThat(identity).hasSize(2);
        assertThat(Maps.newHashMapWithExpectedSize(2)).isEmpty();
        assertThatThrownBy(() -> Maps.newLinkedHashMapWithExpectedSize(-1)).isInstanceOf(IllegalArgumentException.class);

        NavigableMap<String, Integer> readOnly = Maps.unmodifiableNavigableMap(sorted);
        sorted.put("third", 3);
        assertThat(readOnly.firstKey()).isEqualTo("third");
        assertThatThrownBy(readOnly::pollFirstEntry).isInstanceOf(UnsupportedOperationException.class);
    }

    /**
     * 验证索引保留首次插入顺序，重复键更新值，唯一索引拒绝重复。
     */
    @Test
    void createsOrderedImmutableIndexes() {
        AtomicInteger calls = new AtomicInteger();
        Map<String, Integer> mapped = Maps.toMap(List.of("a", "b", "a"), key -> calls.incrementAndGet());
        assertThat(mapped.keySet()).containsExactly("a", "b");
        assertThat(mapped).containsEntry("a", 3);
        assertThatThrownBy(() -> mapped.put("c", 4)).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> Maps.toMap(List.of("a"), key -> null)).isInstanceOf(NullPointerException.class);
        assertThat(Maps.uniqueIndex(List.of("ab", "bcd").iterator(), String::length))
                .containsEntry(2, "ab").containsEntry(3, "bcd");
        assertThatThrownBy(() -> Maps.uniqueIndex(List.of("ab", "cd"), String::length))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Maps.immutableEntry(null, 1).setValue(2))
                .isInstanceOf(UnsupportedOperationException.class);

        Properties defaults = new Properties();
        defaults.setProperty("default", "inherited");
        Properties properties = new Properties(defaults);
        properties.setProperty("defined", "overridden");
        assertThat(Maps.fromProperties(properties))
                .containsEntry("default", "inherited").containsEntry("defined", "overridden");
    }

    /**
     * 验证枚举快照的自然顺序、重复键合并和并行流收集。
     */
    @Test
    void collectsImmutableEnumMaps() {
        Function<Action, Action> key = Function.identity();
        Map<Action, Integer> snapshot = List.of(Action.CLOSE, Action.OPEN, Action.CLOSE)
                .parallelStream().collect(Maps.toImmutableEnumMap(key, ignored -> 1, Integer::sum));
        assertThat(snapshot.keySet()).containsExactly(Action.OPEN, Action.CLOSE);
        assertThat(snapshot).containsEntry(Action.CLOSE, 2);
        assertThatThrownBy(() -> snapshot.put(Action.OPEN, 4)).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> List.of(Action.OPEN, Action.OPEN).stream()
                .collect(Maps.toImmutableEnumMap(key, ignored -> 1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * 验证差异分组区分存在的空值与缺失键，返回结果不随输入修改而变。
     */
    @Test
    void reportsDifferencesAndKeepsComparator() {
        Map<String, String> left = Maps.newLinkedHashMap();
        left.put("left", null);
        left.put("value", "UP");
        left.put("null", null);
        Map<String, String> right = Maps.newLinkedHashMap();
        right.put("right", "only");
        right.put("value", "up");
        right.put("null", null);

        MapDifference<String, String> exact = Maps.difference(left, right);
        MapDifference<String, String> equivalent = Maps.difference(left, right, String::equalsIgnoreCase);
        left.clear();
        assertThat(exact.areEqual()).isFalse();
        assertThat(exact.entriesOnlyOnLeft()).containsEntry("left", null);
        assertThat(exact.entriesOnlyOnRight()).containsEntry("right", "only");
        assertThat(exact.entriesInCommon()).containsEntry("null", null);
        assertThat(exact.entriesDiffering().get("value").leftValue()).isEqualTo("UP");
        assertThat(exact.entriesDiffering().get("value").rightValue()).isEqualTo("up");
        assertThat(equivalent.entriesInCommon()).containsEntry("value", "UP");
        assertThatThrownBy(() -> exact.entriesOnlyOnLeft().put("new", "value"))
                .isInstanceOf(UnsupportedOperationException.class);

        TreeMap<String, String> sorted = Maps.newTreeMap(Comparator.reverseOrder());
        sorted.putAll(right);
        SortedMapDifference<String, String> ordered = Maps.difference(sorted, Map.of());
        assertThat(ordered.entriesOnlyOnLeft().keySet()).containsExactly("value", "right", "null");
    }

    /**
     * 验证转换按需发生，迭代器删除和键删除均作用到源数据。
     */
    @Test
    void transformsValuesLazilyAndSupportsRemoval() {
        Map<String, Integer> source = new LinkedHashMap<>();
        source.put("first", 1);
        source.put("second", null);
        AtomicInteger conversions = new AtomicInteger();
        Maps.EntryTransformer<String, Integer, String> mapper = (key, value) -> {
            conversions.incrementAndGet();
            return value == null ? null : key + "-" + value;
        };
        Map<String, String> transformed = Maps.transformEntries(source, mapper);
        assertThat(transformed.size()).isEqualTo(2);
        Iterator<Map.Entry<String, String>> elements = transformed.entrySet().iterator();
        Map.Entry<String, String> entry = elements.next();
        assertThat(conversions.get()).isZero();
        assertThat(entry.getValue()).isEqualTo("first-1");
        elements.remove();
        assertThat(source).doesNotContainKey("first");
        assertThat(transformed).containsEntry("second", null);
        assertThat(transformed.keySet().remove("second")).isTrue();
        assertThat(source).isEmpty();
        assertThatThrownBy(() -> transformed.put("new", "value")).isInstanceOf(UnsupportedOperationException.class);
    }

    /**
     * 验证筛选视图支持更新和删除可见条目，拒绝写入条件之外的条目。
     */
    @Test
    void filtersLiveAndValidatesWritesBeforeChangingSource() {
        Map<String, Integer> source = new LinkedHashMap<>();
        source.put("hidden", -1);
        source.put("visible", 1);
        Map<String, Integer> filtered = Maps.filterValues(source, value -> value > 0);
        assertThat(filtered).containsExactlyEntriesOf(Map.of("visible", 1));
        filtered.put("new", 2);
        filtered.entrySet().iterator().next().setValue(3);
        assertThat(source).containsEntry("visible", 3);
        Map<String, Integer> invalid = Maps.newLinkedHashMap();
        invalid.put("otherwiseValid", 3);
        invalid.put("rejected", 0);
        assertThatThrownBy(() -> filtered.putAll(invalid)).isInstanceOf(IllegalArgumentException.class);
        assertThat(source).doesNotContainKey("otherwiseValid");
        assertThat(filtered.values().remove(3)).isTrue();
        assertThat(filtered.keySet().removeAll(List.of("hidden", "new"))).isTrue();
        assertThat(source).containsExactlyEntriesOf(Map.of("hidden", -1));
        assertThat(MapUtil.filter(source, entry -> true)).isNotSameAs(source);
    }

    /**
     * 验证集合视图可显示空键的计算结果，并将可见条目的删除反映到集合。
     */
    @Test
    void viewsSetKeysAndRemovesFromTheSource() {
        Set<String> keys = new LinkedHashSet<>(Arrays.asList("first", null));
        Map<String, Integer> view = Maps.asMap(keys, key -> key == null ? -1 : key.length());
        keys.add("added");
        assertThat(view.keySet()).containsExactly("first", null, "added");
        assertThat(view).containsEntry(null, -1);
        assertThat(view.entrySet().remove(Maps.immutableEntry(null, -1))).isTrue();
        assertThat(view.remove("first")).isEqualTo(5);
        assertThat(keys).containsExactly("added");
        assertThatThrownBy(() -> view.put("blocked", 1)).isInstanceOf(UnsupportedOperationException.class);
    }

    /**
     * 供枚举映射测试断言声明顺序。
     */
    private enum Action {
        OPEN, CLOSE
    }
}
