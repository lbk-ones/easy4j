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

import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;

/**
 * 按左侧比较器排序的映射差异，所有结果均为只读有序映射。
 *
 * @param <K> 键类型
 * @param <V> 值类型
 */
public final class SortedMapDifference<K, V> extends MapDifference<K, V> {
    /**
     * 使用统一的排序规则构造各类差异。
     *
     * @param left 非空左侧映射
     * @param right 非空右侧映射
     * @param onlyLeft 左侧独有条目的专用空映射
     * @param onlyRight 右侧条目的独立副本
     * @param common 共同条目的专用空映射
     * @param different 不同条目的专用空映射
     */
    SortedMapDifference(SortedMap<K, ? extends V> left,
                        Map<? extends K, ? extends V> right,
                        SortedMap<K, V> onlyLeft,
                        SortedMap<K, V> onlyRight,
                        SortedMap<K, V> common,
                        SortedMap<K, ValueDifference<V>> different) {
        super(left, right, Objects::equals, onlyLeft, onlyRight, common, different);
    }

    /**
     * 返回只出现在左侧的条目。
     *
     * @return 按左侧比较器排列的只读映射
     */
    @Override
    public SortedMap<K, V> entriesOnlyOnLeft() {
        return (SortedMap<K, V>) super.entriesOnlyOnLeft();
    }

    /**
     * 返回只出现在右侧的条目。
     *
     * @return 按左侧比较器排列的只读映射
     */
    @Override
    public SortedMap<K, V> entriesOnlyOnRight() {
        return (SortedMap<K, V>) super.entriesOnlyOnRight();
    }

    /**
     * 返回两侧相同的条目。
     *
     * @return 按左侧比较器排列的只读映射
     */
    @Override
    public SortedMap<K, V> entriesInCommon() {
        return (SortedMap<K, V>) super.entriesInCommon();
    }

    /**
     * 返回两侧不同的条目。
     *
     * @return 按左侧比较器排列的只读映射
     */
    @Override
    public SortedMap<K, ValueDifference<V>> entriesDiffering() {
        return (SortedMap<K, ValueDifference<V>>) super.entriesDiffering();
    }
}
