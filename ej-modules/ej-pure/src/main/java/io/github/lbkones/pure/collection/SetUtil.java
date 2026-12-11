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

import java.util.Comparator;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;

import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 创建集合并计算去重并集、交集和差集。运算使用元素的 equals 和 hashCode，允许元素为 null。
 * 运算结果按首次遇到的顺序排列，调用方可修改结果。输入集合的并发访问由调用方负责。
 */
public class SetUtil {

    /**
     * 供 Sets 等兼容入口继承，集合操作通过静态方法提供。
     */
    protected SetUtil() {
    }


    /**
     * 创建空哈希集合。
     *
     * @param <T> 元素类型
     * @return 可修改空集合
     */
    public static <T> HashSet<T> newHashSet() {
        return new HashSet<>();
    }

    /**
     * 复制可迭代元素并去重。
     *
     * @param values 非空元素来源，可含 null
     * @param <T> 元素类型
     * @return 独立可修改哈希集合
     */
    public static <T> HashSet<T> newHashSet(Iterable<? extends T> values) {
        if (values instanceof Collection<? extends T> collection) {
            return new HashSet<>(collection);
        }
        return newHashSet(values.iterator());
    }

    /**
     * 消费迭代器并将元素加入集合。
     *
     * @param values 非空迭代器，可产生空元素
     * @param <T> 元素类型
     * @return 独立可修改哈希集合
     */
    public static <T> HashSet<T> newHashSet(Iterator<? extends T> values) {
        HashSet<T> result = newHashSet();
        values.forEachRemaining(result::add);
        return result;
    }

    /**
     * 按预计不同元素数预留容量。
     *
     * @param expectedSize 非负预计元素数
     * @param <T> 元素类型
     * @return 可修改空哈希集合
     */
    public static <T> HashSet<T> newHashSetWithExpectedSize(int expectedSize) {
        return new HashSet<>(MapUtil.hashCapacity(expectedSize));
    }

    /**
     * 按首次遇到的顺序复制元素并去重。
     *
     * @param values 非空元素来源，可含 null
     * @param <T> 元素类型
     * @return 可修改有序集合
     */
    public static <T> LinkedHashSet<T> newLinkedHashSet(Iterable<? extends T> values) {
        if (values instanceof Collection<? extends T> collection) {
            return new LinkedHashSet<>(collection);
        }
        LinkedHashSet<T> result = new LinkedHashSet<>();
        values.forEach(result::add);
        return result;
    }

    /**
     * 按预计元素数预留插入有序集合容量。
     *
     * @param expectedSize 非负预计元素数
     * @param <T> 元素类型
     * @return 可修改空有序集合
     */
    public static <T> LinkedHashSet<T> newLinkedHashSetWithExpectedSize(int expectedSize) {
        return new LinkedHashSet<>(MapUtil.hashCapacity(expectedSize));
    }

    /**
     * 创建供多线程访问的哈希集合，元素必须非空。
     *
     * @param <T> 元素类型
     * @return 线程安全空集合
     */
    public static <T> Set<T> newConcurrentHashSet() {
        return ConcurrentHashMap.newKeySet();
    }

    /**
     * 以输入元素初始化并发集合。
     *
     * @param values 非空元素来源，元素均须非空
     * @param <T> 元素类型
     * @return 独立线程安全集合
     */
    public static <T> Set<T> newConcurrentHashSet(Iterable<? extends T> values) {
        Set<T> result = newConcurrentHashSet();
        values.forEach(result::add);
        return result;
    }

    /**
     * 按自然顺序创建集合。
     *
     * @param <T> 元素类型
     * @return 可修改有序集合
     */
    public static <T extends Comparable<? super T>> TreeSet<T> newTreeSet() {
        return new TreeSet<>();
    }

    /**
     * 按自然顺序复制并去重。
     *
     * @param values 非空元素来源
     * @param <T> 元素类型
     * @return 独立有序集合
     */
    public static <T extends Comparable<? super T>> TreeSet<T> newTreeSet(Iterable<? extends T> values) {
        TreeSet<T> result = newTreeSet();
        values.forEach(result::add);
        return result;
    }

    /**
     * 按指定比较器创建集合。
     *
     * @param comparator 比较器，可为空以使用自然顺序
     * @param <T> 元素类型
     * @return 可修改空有序集合
     */
    public static <T> TreeSet<T> newTreeSet(Comparator<? super T> comparator) {
        return new TreeSet<>(comparator);
    }

    /**
     * 创建以对象引用区分元素的集合。
     *
     * @param <T> 元素类型
     * @return 可修改空集合
     */
    public static <T> Set<T> newIdentityHashSet() {
        return Collections.newSetFromMap(new IdentityHashMap<>());
    }

    /**
     * 创建读多写少场景可用的写时复制集合。
     *
     * @param <T> 元素类型
     * @return 线程安全空集合
     */
    public static <T> CopyOnWriteArraySet<T> newCopyOnWriteArraySet() {
        return new CopyOnWriteArraySet<>();
    }

    /**
     * 以给定元素创建写时复制集合，批量初始化快照。
     *
     * @param values 非空可迭代来源
     * @param <T> 元素类型
     * @return 独立写时复制集合
     */
    public static <T> CopyOnWriteArraySet<T> newCopyOnWriteArraySet(Iterable<? extends T> values) {
        return new CopyOnWriteArraySet<>(ListTs.newArrayList(values));
    }

    /**
     * 构建按枚举声明顺序遍历的集合。
     *
     * @param values 非空枚举值来源
     * @param type 非空枚举类型
     * @param <T> 枚举类型
     * @return 可修改枚举集合
     */
    public static <T extends Enum<T>> EnumSet<T> newEnumSet(Iterable<T> values, Class<T> type) {
        EnumSet<T> result = EnumSet.noneOf(type);
        values.forEach(result::add);
        return result;
    }

    /**
     * 复制枚举值并生成按声明顺序排列的只读集合。
     *
     * @param values 非空枚举值来源
     * @param <T> 枚举类型
     * @return 独立只读枚举集合
     */
    public static <T extends Enum<T>> Set<T> immutableEnumSet(Iterable<T> values) {
        Iterator<T> iterator = values.iterator();
        if (!iterator.hasNext()) {
            return Set.of();
        }
        EnumSet<T> result = EnumSet.of(iterator.next());
        iterator.forEachRemaining(result::add);
        return Collections.unmodifiableSet(result);
    }

    /**
     * 获取枚举在其类型声明范围内的补集。
     *
     * @param values 非空集合，空集合须为 EnumSet
     * @param <T> 枚举类型
     * @return 可修改枚举补集
     */
    public static <T extends Enum<T>> EnumSet<T> complementOf(Collection<T> values) {
        return EnumSet.complementOf(EnumSet.copyOf(values));
    }

    /**
     * 获取显式枚举类型在给定集合之外的成员。
     *
     * @param values 非空枚举值集合
     * @param type 非空枚举类型
     * @param <T> 枚举类型
     * @return 可修改枚举补集
     */
    public static <T extends Enum<T>> EnumSet<T> complementOf(Collection<T> values, Class<T> type) {
        return EnumSet.complementOf(newEnumSet(values, type));
    }

    /**
     * 创建可修改的哈希集合，重复元素只保留一个。
     *
     * @param values 元素数组，可为空或包含 null
     * @param <T>    元素类型
     * @return 无顺序约定的新集合
     */
    @SafeVarargs
    public static <T> HashSet<T> newHashSet(T... values) {
        HashSet<T> result = new HashSet<>(MapUtil.hashCapacity(values == null ? 0 : values.length));
        if (values != null) {
            Collections.addAll(result, values);
        }
        return result;
    }

    /**
     * 创建可修改的有序集合，重复元素按首次出现的位置保留。
     *
     * @param values 元素数组，可为空或包含 null
     * @param <T>    元素类型
     * @return 按输入顺序迭代的新集合
     */
    @SafeVarargs
    public static <T> LinkedHashSet<T> newLinkedHashSet(T... values) {
        LinkedHashSet<T> result = new LinkedHashSet<>(MapUtil.hashCapacity(values == null ? 0 : values.length));
        if (values != null) {
            Collections.addAll(result, values);
        }
        return result;
    }

    /**
     * 复制源集合并去重，由调用方选择是否保留原遍历顺序。
     *
     * @param linked 是否保留源集合的遍历顺序
     * @param values 源集合，可为空或包含 null
     * @param <T>    元素类型
     * @return 独立且可修改的哈希集合
     */
    public static <T> HashSet<T> newHashSet(boolean linked, Collection<? extends T> values) {
        int capacity = MapUtil.hashCapacity(values == null ? 0 : values.size());
        HashSet<T> result = linked ? new LinkedHashSet<>(capacity) : new HashSet<>(capacity);
        if (values != null) {
            result.addAll(values);
        }
        return result;
    }

    /**
     * 合并至少两个集合，结果按各集合及元素的出现顺序去重。
     *
     * @param first  第一个集合，可为空
     * @param second 第二个集合，可为空
     * @param rest   其他集合，可为空或包含空集合
     * @param <T>    结果元素类型
     * @return 独立且可修改的有序并集
     */
    @SafeVarargs
    public static <T> Set<T> unionDistinct(
            Collection<? extends T> first, Collection<? extends T> second, Collection<? extends T>... rest) {
        int initialSize = Math.max(first == null ? 0 : first.size(), second == null ? 0 : second.size());
        Set<T> result = new LinkedHashSet<>(MapUtil.hashCapacity(initialSize));
        if (first != null) {
            result.addAll(first);
        }
        if (second != null) {
            result.addAll(second);
        }
        if (rest != null) {
            for (Collection<? extends T> collection : rest) {
                if (collection != null) {
                    result.addAll(collection);
                }
            }
        }
        return result;
    }

    /**
     * 保留出现在所有输入集合中的元素，按第一个集合的顺序去重。
     *
     * @param first  决定结果顺序的第一个集合，可为空
     * @param second 第二个集合，可为空
     * @param rest   其他集合，空数组表示无额外限制，单个空项会使交集为空
     * @param <T>    结果元素类型
     * @return 独立且可修改的有序交集
     */
    public static <T> Set<T> intersectionDistinct(
            Collection<? extends T> first, Collection<?> second, Collection<?>... rest) {
        if (ListTs.isEmpty(first) || ListTs.isEmpty(second)) {
            return new LinkedHashSet<>();
        }
        if (rest != null) {
            for (Collection<?> collection : rest) {
                if (ListTs.isEmpty(collection)) {
                    return new LinkedHashSet<>();
                }
            }
        }
        /*
         * 先构建第二个集合的查找索引，再按第一个集合的顺序收集命中元素。
         * 两个列表求交集时，每个输入只需顺序遍历，避免对列表反复线性查找。
         */
        Set<?> membership = membershipIndex(second);
        int initialSize = Math.min(Math.min(first.size(), second.size()), 64);
        Set<T> result = new LinkedHashSet<>(MapUtil.hashCapacity(initialSize));
        for (T value : first) {
            if (membership.contains(value)) {
                result.add(value);
            }
        }
        if (rest != null) {
            for (Collection<?> collection : rest) {
                if (result.isEmpty()) {
                    break;
                }
                result.retainAll(membershipIndex(collection));
            }
        }
        return result;
    }

    /**
     * 取得仅存在于第一个集合中的元素，按第一个集合的顺序去重。
     *
     * @param first  要筛选的集合，可为空
     * @param second 要排除的元素集合，可为空
     * @param <T>    结果元素类型
     * @return 独立且可修改的有序差集
     */
    public static <T> Set<T> difference(Collection<? extends T> first, Collection<?> second) {
        if (ListTs.isEmpty(first)) {
            return new LinkedHashSet<>();
        }
        if (ListTs.isEmpty(second)) {
            return new LinkedHashSet<>(first);
        }
        Set<?> membership = membershipIndex(second);
        Set<T> result = new LinkedHashSet<>(MapUtil.hashCapacity(Math.min(first.size(), 64)));
        for (T value : first) {
            if (!membership.contains(value)) {
                result.add(value);
            }
        }
        return result;
    }

    /**
     * 取得只存在于任一输入集合中的元素，先输出第一个集合独有的元素。
     *
     * @param first  第一个集合，可为空
     * @param second 第二个集合，可为空
     * @param <T>    两个集合共有的元素类型
     * @return 独立且可修改的有序对称差集
     */
    public static <T> Set<T> symmetricDifference(Collection<? extends T> first, Collection<? extends T> second) {
        Set<T> result = difference(first, second);
        if (!ListTs.isEmpty(second)) {
            if (ListTs.isEmpty(first)) {
                result.addAll(second);
            } else {
                Set<?> membership = membershipIndex(first);
                for (T value : second) {
                    if (!membership.contains(value)) {
                        result.add(value);
                    }
                }
            }
        }
        return result;
    }

    /**
     * 为成员查询提供哈希索引。现成的 JDK 哈希集合可直接查询，其他集合按元素重建索引。
     *
     * @param values 非空输入集合
     * @return 支持查询 null 且使用哈希等价规则的集合
     */
    private static Set<?> membershipIndex(Collection<?> values) {
        Class<?> type = values.getClass();
        return type == HashSet.class || type == LinkedHashSet.class ? (Set<?>) values : new HashSet<>(values);
    }
}
