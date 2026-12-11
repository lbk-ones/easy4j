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
package io.github.lbkones.pure.collection;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.function.BiPredicate;

/**
 * 两个映射的比较结果。结果结构为只读快照，键和值对象的生命周期仍由调用方决定。
 *
 * @param <K> 键类型
 * @param <V> 值类型
 */
public class MapDifference<K, V> {
    private final Map<K, V> onlyLeft;
    private final Map<K, V> onlyRight;
    private final Map<K, V> common;
    private final Map<K, ValueDifference<V>> different;

    /**
     * 按源映射的键匹配和指定值比较规则构造差异，接管构造所用的结果映射。
     *
     * @param left 非空左侧输入
     * @param right 非空右侧输入
     * @param equivalent 非空值比较函数，仅用于比较两个不同的非空值
     * @param onlyLeft 专用空映射，用于保留左侧独有项
     * @param onlyRight 右侧条目的独立副本，用于删除已匹配的键
     * @param common 专用空映射，用于保留共同项
     * @param different 专用空映射，用于保留不同项
     */
    MapDifference(Map<? extends K, ? extends V> left,
                  Map<? extends K, ? extends V> right,
                  BiPredicate<? super V, ? super V> equivalent,
                  Map<K, V> onlyLeft,
                  Map<K, V> onlyRight,
                  Map<K, V> common,
                  Map<K, ValueDifference<V>> different) {
        left.forEach((key, value) -> {
            if (!right.containsKey(key)) {
                onlyLeft.put(key, value);
                return;
            }
            V rightValue = onlyRight.remove(key);
            if (value == rightValue || value != null && rightValue != null && equivalent.test(value, rightValue)) {
                common.put(key, value);
            } else {
                different.put(key, new ValueDifference<>(value, rightValue));
            }
        });
        this.onlyLeft = readOnly(onlyLeft);
        this.onlyRight = readOnly(onlyRight);
        this.common = readOnly(common);
        this.different = readOnly(different);
    }

    /**
     * 发布内部构造完成的映射，并保留其排序契约。
     *
     * @param result 构造后的专用结果映射
     * @param <K> 键类型
     * @param <V> 值类型
     * @return 只读结果映射
     */
    private static <K, V> Map<K, V> readOnly(Map<K, V> result) {
        if (result instanceof SortedMap<K, V> sorted) {
            return Collections.unmodifiableSortedMap(sorted);
        }
        return Collections.unmodifiableMap(result);
    }

    /**
     * 判断两侧是否包含相同的键且同键值等价。
     *
     * @return 无差异时返回 true
     */
    public boolean areEqual() {
        return onlyLeft.isEmpty() && onlyRight.isEmpty() && different.isEmpty();
    }

    /**
     * 返回只出现在左侧的条目。
     *
     * @return 左侧独有项的只读映射
     */
    public Map<K, V> entriesOnlyOnLeft() {
        return onlyLeft;
    }

    /**
     * 返回只出现在右侧的条目。
     *
     * @return 右侧独有项的只读映射
     */
    public Map<K, V> entriesOnlyOnRight() {
        return onlyRight;
    }

    /**
     * 返回两侧都有且值等价的条目，值取自左侧。
     *
     * @return 共同项的只读映射
     */
    public Map<K, V> entriesInCommon() {
        return common;
    }

    /**
     * 返回两侧都有但值不同的条目及两侧的值。
     *
     * @return 不同项的只读映射
     */
    public Map<K, ValueDifference<V>> entriesDiffering() {
        return different;
    }

    /**
     * 按四类结果的内容比较差异对象。
     *
     * @param other 待比较对象，可为空
     * @return 对象同为映射差异且各组相等时返回 true
     */
    @Override
    public boolean equals(Object other) {
        return other instanceof MapDifference<?, ?> result
                && onlyLeft.equals(result.onlyLeft) && onlyRight.equals(result.onlyRight)
                && common.equals(result.common) && different.equals(result.different);
    }

    /**
     * 计算与四类差异内容一致的哈希值。
     *
     * @return 差异内容的哈希值
     */
    @Override
    public int hashCode() {
        return Objects.hash(onlyLeft, onlyRight, common, different);
    }

    /**
     * 保存同一键在两侧的不同值。
     *
     * @param leftValue 左侧值，可为空
     * @param rightValue 右侧值，可为空
     * @param <V> 值类型
     */
    public record ValueDifference<V>(V leftValue, V rightValue) {
    }
}
