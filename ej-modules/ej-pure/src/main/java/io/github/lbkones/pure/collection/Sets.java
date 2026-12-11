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

import java.util.AbstractSet;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * 兼容 Guava Sets 的常见调用方式，工厂方法由 SetUtil 提供。集合运算使用实时视图，
 * 调用方负责源集合的并发访问，遍历期间应遵循各源集合的结构修改约定。
 */
public final class Sets extends SetUtil {
    /**
     * 通过静态方法使用集合工具。
     */
    private Sets() {
    }

    /**
     * 返回两个集合的实时并集，先遍历第一个集合。
     *
     * @param first 非空首集合
     * @param second 非空第二集合
     * @param <T> 元素类型
     * @return 只读并集视图
     */
    public static <T> SetView<T> union(Set<? extends T> first, Set<? extends T> second) {
        Objects.requireNonNull(first);
        Objects.requireNonNull(second);
        return new SetView<>(value -> first.contains(value) || second.contains(value),
                () -> concatenate(first.iterator(), select(second.iterator(), value -> !first.contains(value))));
    }

    /**
     * 返回两个集合的实时交集，保持第一个集合的遍历顺序。
     *
     * @param first 非空首集合
     * @param second 非空第二集合
     * @param <T> 元素类型
     * @return 只读交集视图
     */
    public static <T> SetView<T> intersection(Set<T> first, Set<?> second) {
        Objects.requireNonNull(first);
        Objects.requireNonNull(second);
        return new SetView<>(value -> first.contains(value) && second.contains(value),
                () -> select(first.iterator(), second::contains));
    }

    /**
     * 返回只存在于第一个集合中的元素。
     *
     * @param first 非空首集合
     * @param second 非空第二集合
     * @param <T> 元素类型
     * @return 只读差集视图
     */
    public static <T> SetView<T> difference(Set<T> first, Set<?> second) {
        Objects.requireNonNull(first);
        Objects.requireNonNull(second);
        return new SetView<>(value -> first.contains(value) && !second.contains(value),
                () -> select(first.iterator(), value -> !second.contains(value)));
    }

    /**
     * 返回仅在任意一侧出现的元素，按首集合在前的顺序遍历。
     *
     * @param first 非空首集合
     * @param second 非空第二集合
     * @param <T> 元素类型
     * @return 只读对称差集视图
     */
    public static <T> SetView<T> symmetricDifference(Set<? extends T> first, Set<? extends T> second) {
        SetView<? extends T> left = difference(first, second);
        SetView<? extends T> right = difference(second, first);
        return new SetView<>(value -> left.contains(value) || right.contains(value),
                () -> concatenate(left.iterator(), right.iterator()));
    }

    /**
     * 创建实时筛选视图，写操作仅作用于满足条件的元素。
     *
     * @param source 非空源集合
     * @param predicate 非空筛选条件
     * @param <T> 元素类型
     * @return 可读写的筛选视图
     */
    public static <T> Set<T> filter(Set<T> source, Predicate<? super T> predicate) {
        Objects.requireNonNull(source);
        Objects.requireNonNull(predicate);
        return new FilteredSet<>(source, predicate);
    }

    /**
     * 创建按访问计算的幂集，子集元素保留输入遍历顺序。
     *
     * @param source 非空元素集合，不能包含空值，元素数不超过三十
     * @param <T> 元素类型
     * @return 所有子集的只读集合，无输入元素时包含一个空集
     * @throws IllegalArgumentException 元素数超过三十时抛出
     */
    public static <T> Set<Set<T>> powerSet(Set<T> source) {
        if (source.size() > 30) {
            throw new IllegalArgumentException("幂集最多支持 30 个元素");
        }
        return new PowerSet<>(List.copyOf(source));
    }

    /**
     * 创建笛卡尔积，按输入顺序迭代各维度的值。
     *
     * @param sets 非空维度列表，各维度及其元素非空
     * @param <T> 元素类型
     * @return 只读的组合集合，任一维度为空时返回空集合
     */
    public static <T> Set<List<T>> cartesianProduct(List<? extends Set<? extends T>> sets) {
        List<List<T>> dimensions = new ArrayList<>(sets.size());
        for (Set<? extends T> set : sets) {
            dimensions.add(List.copyOf(set));
            if (set.isEmpty()) {
                return Set.of();
            }
        }
        List<List<T>> product = ListTs.cartesianProduct(dimensions);
        return new SetView<>(product::contains, product::iterator, product.size());
    }

    /**
     * 使用变参指定笛卡尔积各维度。
     *
     * @param sets 非空维度数组，各维度及其元素非空
     * @param <T> 元素类型
     * @return 只读的组合集合
     */
    @SafeVarargs
    public static <T> Set<List<T>> cartesianProduct(Set<? extends T>... sets) {
        return cartesianProduct(List.of(sets));
    }

    /**
     * 按给定次序连接两个只读迭代器。
     *
     * @param first 首迭代器
     * @param second 第二迭代器
     * @param <T> 元素类型
     * @return 不支持删除的连接迭代器
     */
    private static <T> Iterator<T> concatenate(Iterator<? extends T> first, Iterator<? extends T> second) {
        return new Iterator<>() {
            /**
             * 检查是否有后续元素。
             *
             * @return 任一迭代器迭代未完时返回 true
             */
            @Override
            public boolean hasNext() {
                return first.hasNext() || second.hasNext();
            }

            /**
             * 从尚未耗尽的迭代器中取值。
             *
             * @return 下一元素
             */
            @Override
            public T next() {
                return first.hasNext() ? first.next() : second.next();
            }
        };
    }

    /**
     * 对迭代器进行惰性筛选，使用独立状态表示已预读项，以便支持空元素。
     *
     * @param source 非空元素迭代器
     * @param predicate 非空筛选条件
     * @param <T> 元素类型
     * @return 只读筛选迭代器
     */
    private static <T> Iterator<T> select(Iterator<? extends T> source, Predicate<? super T> predicate) {
        return new Iterator<>() {
            private T value;
            private boolean ready;

            /**
             * 预读下一项符合条件的元素。
             *
             * @return 存在可读元素时返回 true
             */
            @Override
            public boolean hasNext() {
                while (!ready && source.hasNext()) {
                    T next = source.next();
                    if (predicate.test(next)) {
                        value = next;
                        ready = true;
                    }
                }
                return ready;
            }

            /**
             * 取出已缓存的元素并清理缓存。
             *
             * @return 下一个匹配的元素
             * @throws NoSuchElementException 无匹配元素时抛出
             */
            @Override
            public T next() {
                if (!hasNext()) {
                    throw new NoSuchElementException();
                }
                T next = value;
                value = null;
                ready = false;
                return next;
            }
        };
    }

    /**
     * 支持复制和遍历的只读集合视图。源集合变化时可取得实时运算结果。
     *
     * @param <T> 元素类型
     */
    public static final class SetView<T> extends AbstractSet<T> {
        private final Predicate<Object> contains;
        private final Supplier<Iterator<T>> traversal;
        private final int fixedSize;

        /**
         * 使用实时长度的集合视图。
         *
         * @param contains 查询规则
         * @param traversal 迭代器工厂
         */
        private SetView(Predicate<Object> contains, Supplier<Iterator<T>> traversal) {
            this(contains, traversal, -1);
        }

        /**
         * 使用查询规则及迭代器工厂创建只读视图。
         *
         * @param contains 查询规则
         * @param traversal 迭代器工厂
         * @param fixedSize 固定长度，负数表示按需统计
         */
        private SetView(Predicate<Object> contains, Supplier<Iterator<T>> traversal, int fixedSize) {
            this.contains = contains;
            this.traversal = traversal;
            this.fixedSize = fixedSize;
        }

        /**
         * 返回按视图顺序遍历的只读迭代器。
         *
         * @return 当前视图的元素迭代器
         */
        @Override
        public Iterator<T> iterator() {
            return traversal.get();
        }

        /**
         * 读取当前视图元素数量。
         *
         * @return 视图大小
         */
        @Override
        public int size() {
            if (fixedSize >= 0) {
                return fixedSize;
            }
            int count = 0;
            for (T ignored : this) {
                count++;
            }
            return count;
        }

        /**
         * 判断视图是否有可读取元素。
         *
         * @return 视图为空时返回 true
         */
        @Override
        public boolean isEmpty() {
            return fixedSize >= 0 ? fixedSize == 0 : !iterator().hasNext();
        }

        /**
         * 按源集合的规则检查元素。
         *
         * @param value 待查询元素，可空性由源集合决定
         * @return 视图包含元素时返回 true
         */
        @Override
        public boolean contains(Object value) {
            return contains.test(value);
        }

        /**
         * 将当前结果复制到调用方给定的集合。
         *
         * @param target 非空可修改目标集合
         * @param <S> 目标集合类型
         * @return 原目标集合
         */
        public <S extends Set<? super T>> S copyInto(S target) {
            target.addAll(this);
            return target;
        }

        /**
         * 获取按当前遍历顺序排列的只读快照。
         *
         * @return 独立只读集合
         * @throws NullPointerException 元素包含空值时抛出
         */
        public Set<T> immutableCopy() {
            Set<T> copy = new LinkedHashSet<>();
            for (T value : this) {
                copy.add(Objects.requireNonNull(value));
            }
            return Collections.unmodifiableSet(copy);
        }
    }

    /**
     * 将集合写操作限制在筛选条件以内。
     *
     * @param <T> 元素类型
     */
    private static final class FilteredSet<T> extends AbstractSet<T> {
        private final Set<T> source;
        private final Predicate<? super T> predicate;

        /**
         * 绑定用于操作的源集合和筛选条件。
         *
         * @param source 非空源集合
         * @param predicate 非空筛选条件
         */
        private FilteredSet(Set<T> source, Predicate<? super T> predicate) {
            this.source = source;
            this.predicate = predicate;
        }

        /**
         * 遍历当前可见的元素。
         *
         * @return 支持预读的迭代器
         */
        @Override
        public Iterator<T> iterator() {
            return select(source.iterator(), predicate);
        }

        /**
         * 统计可见元素数量。
         *
         * @return 可见元素数量
         */
        @Override
        public int size() {
            int count = 0;
            for (T ignored : this) {
                count++;
            }
            return count;
        }

        /**
         * 检查元素在源集合中可匹配且通过筛选。
         *
         * @param value 待查找的值
         * @return 可在视图访问时返回 true
         */
        @Override
        @SuppressWarnings("unchecked")
        public boolean contains(Object value) {
            return source.contains(value) && predicate.test((T) value);
        }

        /**
         * 将满足筛选条件的元素加入源集合。
         *
         * @param value 待加入元素
         * @return 新增元素时返回 true
         * @throws IllegalArgumentException 元素不满足筛选条件时抛出
         */
        @Override
        public boolean add(T value) {
            if (!predicate.test(value)) {
                throw new IllegalArgumentException("元素不满足筛选条件");
            }
            return source.add(value);
        }

        /**
         * 在全部元素通过筛选后批量加入源集合。
         *
         * @param values 非空待添加集合
         * @return 集合变化时返回 true
         * @throws IllegalArgumentException 任一元素不满足筛选条件时抛出
         */
        @Override
        public boolean addAll(Collection<? extends T> values) {
            for (T value : values) {
                if (!predicate.test(value)) {
                    throw new IllegalArgumentException("元素不满足筛选条件");
                }
            }
            return source.addAll(values);
        }

        /**
         * 仅删除视图中可见的元素。
         *
         * @param value 待删除元素
         * @return 删除发生时返回 true
         */
        @Override
        public boolean remove(Object value) {
            return contains(value) && source.remove(value);
        }

        /**
         * 从可见元素中删除满足条件的项。
         *
         * @param filter 非空删除条件
         * @return 删除发生时返回 true
         */
        @Override
        public boolean removeIf(Predicate<? super T> filter) {
            Objects.requireNonNull(filter);
            return source.removeIf(value -> predicate.test(value) && filter.test(value));
        }

        /**
         * 删除同时出现在指定集合中的可见元素。
         *
         * @param values 非空待删除集合
         * @return 删除发生时返回 true
         */
        @Override
        public boolean removeAll(Collection<?> values) {
            return removeIf(values::contains);
        }

        /**
         * 在可见元素中只保留出现在指定集合中的项。
         *
         * @param values 非空保留集合
         * @return 删除发生时返回 true
         */
        @Override
        public boolean retainAll(Collection<?> values) {
            Objects.requireNonNull(values);
            return removeIf(value -> !values.contains(value));
        }

        /**
         * 仅清除当前可见元素。
         */
        @Override
        public void clear() {
            source.removeIf(predicate);
        }
    }

    /**
     * 用整数位表示长度有限的子集，迭代时才构造所需子集。
     *
     * @param <T> 元素类型
     */
    private static final class PowerSet<T> extends AbstractSet<Set<T>> {
        private final List<T> elements;
        private final Set<T> membership;

        /**
         * 保存输入集合的顺序和成员资格快照。
         *
         * @param elements 非空元素列表，长度不超过三十
         */
        private PowerSet(List<T> elements) {
            this.elements = elements;
            this.membership = Set.copyOf(elements);
        }

        /**
         * 取得幂集的元素数。
         *
         * @return 子集数量
         */
        @Override
        public int size() {
            return 1 << elements.size();
        }

        /**
         * 检查待比较集合是否为原集合的子集。
         *
         * @param value 查询对象，可为空
         * @return 对象是原集合的子集时返回 true
         */
        @Override
        public boolean contains(Object value) {
            return value instanceof Set<?> subset && subset.stream().allMatch(item -> item != null && membership.contains(item));
        }

        /**
         * 按子集位掩码的顺序逐一生成子集。
         *
         * @return 不可修改的子集迭代器
         */
        @Override
        public Iterator<Set<T>> iterator() {
            return new Iterator<>() {
                private int mask;

                /**
                 * 判断是否有未生成的子集。
                 *
                 * @return 有未生成子集时返回 true
                 */
                @Override
                public boolean hasNext() {
                    return mask < size();
                }

                /**
                 * 按位掩码创建当前子集及其只读包装。
                 *
                 * @return 下一个子集
                 * @throws NoSuchElementException 子集已经遍历完毕时抛出
                 */
                @Override
                public Set<T> next() {
                    if (!hasNext()) {
                        throw new NoSuchElementException();
                    }
                    Set<T> subset = new LinkedHashSet<>();
                    int bits = mask++;
                    while (bits != 0) {
                        subset.add(elements.get(Integer.numberOfTrailingZeros(bits)));
                        bits &= bits - 1;
                    }
                    return Collections.unmodifiableSet(subset);
                }
            };
        }
    }
}
