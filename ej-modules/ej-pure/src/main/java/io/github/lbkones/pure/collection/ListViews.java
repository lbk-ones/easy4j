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

import java.io.Serial;
import java.io.Serializable;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.ListIterator;
import java.util.Objects;
import java.util.RandomAccess;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.IntSupplier;
import java.util.function.Predicate;

/**
 * 为 ListTs 实现按需读取的列表视图。视图持有源列表、数组或字符序列，
 * 支持的修改和并发行为取决于源对象，调用方负责同步访问。
 */
final class ListViews {
    /**
     * 通过静态方法创建视图。
     */
    private ListViews() {
    }

    /**
     * 将固定前缀和后续数组拼成一个只读视图。
     *
     * @param prefix 非空固定前缀，由调用方独占
     * @param rest 非空尾数组，允许通过数组更新其元素
     * @param <T> 元素类型
     * @return 支持随机访问的只读视图
     */
    static <T> List<T> withPrefix(List<T> prefix, T[] rest) {
        return new PrefixedList<>(prefix, Objects.requireNonNull(rest, "尾数组"));
    }

    /**
     * 通过下标读取字符串码元，保持字符串的随机访问能力。
     *
     * @param source 非空字符串
     * @return 不可修改的字符列表
     */
    static List<Character> characters(String source) {
        return Collections.unmodifiableList(new StringCharacters(source));
    }

    /**
     * 按源字符序列的当前内容读取其码元。
     *
     * @param source 非空字符序列
     * @return 只读字符视图
     */
    static List<Character> characters(CharSequence source) {
        return new IndexList<>(source::length, source::charAt);
    }

    /**
     * 分页读取列表的当前子列表，创建外层视图时无需遍历源列表。
     *
     * @param source 非空源列表
     * @param length 已校验的正数分组长度
     * @param <T> 元素类型
     * @return 只读分组视图，子列表可按源列表的规则修改
     */
    static <T> List<List<T>> partition(List<T> source, int length) {
        IntSupplier size = () -> {
            int count = source.size();
            return count == 0 ? 0 : 1 + (count - 1) / length;
        };
        IntFunction<List<T>> group = index -> {
            int start = index * length;
            int end = start + Math.min(length, source.size() - start);
            return source.subList(start, end);
        };
        return source instanceof RandomAccess ? new RandomIndexList<>(size, group) : new IndexList<>(size, group);
    }

    /**
     * 创建可按下标计算的只读笛卡尔积，并在发布前校验结果大小。
     *
     * @param axes 非空维度列表，各维度和其中的元素均不能为空
     * @param <T> 元素类型
     * @return 只读组合列表，空维度产生空列表
     * @throws IllegalArgumentException 组合数超过列表容量时抛出
     */
    static <T> List<List<T>> cartesianProduct(List<? extends List<? extends T>> axes) {
        List<List<T>> dimensions = new ArrayList<>(axes.size());
        for (List<? extends T> axis : axes) {
            List<T> snapshot = List.copyOf(axis);
            if (snapshot.isEmpty()) {
                return List.of();
            }
            dimensions.add(snapshot);
        }

        /*
         * 后缀乘积是每个维度的取值步长。先确认没有空维度，再检查乘积以免误报溢出。
         */
        int[] strides = new int[dimensions.size()];
        long product = 1;
        for (int index = strides.length - 1; index >= 0; index--) {
            strides[index] = (int) product;
            product *= dimensions.get(index).size();
            if (product > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("笛卡尔积组合数不能超过 Integer.MAX_VALUE");
            }
        }
        return Collections.unmodifiableList(new CartesianProduct<>(dimensions, strides, (int) product));
    }

    /**
     * 创建倒序视图或还原已有倒序视图的源列表。
     *
     * @param source 非空源列表
     * @param <T> 元素类型
     * @return 倒序视图或原始源列表
     */
    static <T> List<T> reverse(List<T> source) {
        if (source instanceof ReverseList<T> reversed) {
            return reversed.source;
        }
        return source instanceof RandomAccess ? new RandomReverseList<>(source) : new ReverseList<>(source);
    }

    /**
     * 创建惰性转换列表，保持源列表的访问特性。
     *
     * @param source 非空源列表
     * @param mapper 非空转换函数
     * @param <F> 源元素类型
     * @param <T> 结果类型
     * @return 按需转换且支持删除的列表视图
     */
    static <F, T> List<T> transform(List<F> source, Function<? super F, ? extends T> mapper) {
        return source instanceof RandomAccess
                ? new RandomTransformList<>(source, mapper)
                : new TransformList<>(source, mapper);
    }

    /**
     * 以长度和下标访问函数实现只读视图。大小可随源变化。
     *
     * @param <T> 元素类型
     */
    private static class IndexList<T> extends AbstractList<T> {
        private final IntSupplier length;
        private final IntFunction<T> elementAt;

        /**
         * 绑定视图的长度获取方式和元素访问方式。
         *
         * @param length 提供非负长度的函数
         * @param elementAt 接收合法下标的读取函数
         */
        private IndexList(IntSupplier length, IntFunction<T> elementAt) {
            this.length = length;
            this.elementAt = elementAt;
        }

        /**
         * 检查下标后从视图源读取对应元素。
         *
         * @param index 元素下标
         * @return 当前元素
         * @throws IndexOutOfBoundsException 下标超出视图范围时抛出
         */
        @Override
        public T get(int index) {
            return elementAt.apply(Objects.checkIndex(index, size()));
        }

        /**
         * 获取视图的当前元素数。
         *
         * @return 元素数
         */
        @Override
        public int size() {
            return length.getAsInt();
        }
    }

    /**
     * 用标记接口公开可按下标高效访问的只读视图。
     *
     * @param <T> 元素类型
     */
    private static final class RandomIndexList<T> extends IndexList<T> implements RandomAccess {
        /**
         * 指定视图的长度和下标读取规则。
         *
         * @param length 提供非负长度的函数
         * @param elementAt 接收合法下标的读取函数
         */
        private RandomIndexList(IntSupplier length, IntFunction<T> elementAt) {
            super(length, elementAt);
        }
    }

    /**
     * 在不可变字符串上以常数时间读取字符，并使用字符串的原生搜索方法定位字符。
     */
    private static final class StringCharacters extends AbstractList<Character> implements RandomAccess, Serializable {
        @Serial
        private static final long serialVersionUID = 1L;

        private final String source;

        /**
         * 保存供读取和搜索的字符串引用。
         *
         * @param source 非空字符串
         */
        private StringCharacters(String source) {
            this.source = source;
        }

        /**
         * 读取字符串指定位置的 UTF-16 码元。
         *
         * @param index 码元下标
         * @return 对应字符
         */
        @Override
        public Character get(int index) {
            return source.charAt(index);
        }

        /**
         * 返回字符串的 UTF-16 长度。
         *
         * @return 码元数量
         */
        @Override
        public int size() {
            return source.length();
        }

        /**
         * 搜索字符第一次出现的位置。
         *
         * @param value 待查找的字符，可为空或为其他类型
         * @return 首次出现的下标，找不到时返回负一
         */
        @Override
        public int indexOf(Object value) {
            return value instanceof Character character ? source.indexOf(character) : -1;
        }

        /**
         * 搜索字符最后一次出现的位置。
         *
         * @param value 待查找的字符，可为空或为其他类型
         * @return 最后一次出现的下标，找不到时返回负一
         */
        @Override
        public int lastIndexOf(Object value) {
            return value instanceof Character character ? source.lastIndexOf(character) : -1;
        }
    }

    /**
     * 以各维度的快照和取值步长提供惰性笛卡尔积。搜索组合时逐维定位，避免遍历所有组合。
     *
     * @param <T> 元素类型
     */
    private static final class CartesianProduct<T> extends AbstractList<List<T>> implements RandomAccess {
        private final List<List<T>> dimensions;
        private final int[] strides;
        private final int count;

        /**
         * 接管创建阶段计算好的维度和步长。
         *
         * @param dimensions 非空维度快照
         * @param strides 各维度的取值步长
         * @param count 预先校验过的组合数量
         */
        private CartesianProduct(List<List<T>> dimensions, int[] strides, int count) {
            this.dimensions = dimensions;
            this.strides = strides;
            this.count = count;
        }

        /**
         * 返回指定组合的只读视图，访问组合中的某一维时再计算其下标。
         *
         * @param row 组合下标
         * @return 对应的组合视图
         * @throws IndexOutOfBoundsException 下标越界时抛出
         */
        @Override
        public List<T> get(int row) {
            Objects.checkIndex(row, count);
            return Collections.unmodifiableList(new RandomIndexList<>(dimensions::size, column -> {
                List<T> axis = dimensions.get(column);
                return axis.get(row / strides[column] % axis.size());
            }));
        }

        /**
         * 返回所有维度的组合数。
         *
         * @return 校验后的组合数
         */
        @Override
        public int size() {
            return count;
        }

        /**
         * 检查每一维是否包含给定组合中的对应元素。
         *
         * @param value 待查找的组合，可为空
         * @return 组合存在时返回 true
         */
        @Override
        public boolean contains(Object value) {
            return indexOf(value) >= 0;
        }

        /**
         * 定位给定组合第一次出现的位置。
         *
         * @param value 待查找的组合，可为空
         * @return 首次出现的组合下标，未找到时返回负一
         */
        @Override
        public int indexOf(Object value) {
            return findIndex(value, false);
        }

        /**
         * 维度中有重复值时，定位该组合最后出现的位置。
         *
         * @param value 待查找的组合，可为空
         * @return 最后出现的组合下标，未找到时返回负一
         */
        @Override
        public int lastIndexOf(Object value) {
            return findIndex(value, true);
        }

        /**
         * 将各维度对应元素的下标转为整个组合的下标。
         *
         * @param value 待查找的组合，可为空或长度不匹配
         * @param last 为 true 时在每一维查找最后一次匹配
         * @return 匹配的组合下标，任何一维缺失时返回负一
         */
        private int findIndex(Object value, boolean last) {
            if (!(value instanceof List<?> combination) || combination.size() != strides.length) {
                return -1;
            }
            int index = 0;
            int column = 0;
            for (Object element : combination) {
                if (element == null) {
                    return -1;
                }
                List<T> axis = dimensions.get(column);
                int axisIndex = last ? axis.lastIndexOf(element) : axis.indexOf(element);
                if (axisIndex < 0) {
                    return -1;
                }
                index += axisIndex * strides[column++];
            }
            return index;
        }
    }

    /**
     * 将不可替换的前缀与可从外部替换元素的尾数组组合为只读列表。
     * 前缀和各元素可序列化时，视图也可序列化。
     *
     * @param <T> 元素类型
     */
    private static final class PrefixedList<T> extends AbstractList<T> implements RandomAccess, Serializable {
        @Serial
        private static final long serialVersionUID = 1L;

        private final List<T> prefix;
        private final T[] rest;

        /**
         * 保留前缀和尾数组引用供后续读取。
         *
         * @param prefix 非空固定前缀
         * @param rest 非空尾数组
         */
        private PrefixedList(List<T> prefix, T[] rest) {
            this.prefix = prefix;
            this.rest = rest;
        }

        /**
         * 在前缀或尾数组中按下标读取当前值。
         *
         * @param index 元素下标
         * @return 对应元素，可为空
         * @throws IndexOutOfBoundsException 下标越界时抛出
         */
        @Override
        public T get(int index) {
            Objects.checkIndex(index, size());
            return index < prefix.size() ? prefix.get(index) : rest[index - prefix.size()];
        }

        /**
         * 获取前缀和尾数组的总长度。
         *
         * @return 元素数
         */
        @Override
        public int size() {
            return (int) Math.min(Integer.MAX_VALUE, (long) prefix.size() + rest.length);
        }
    }

    /**
     * 倒序访问和修改源列表。使用源迭代器反向遍历，以支持链表上的线性遍历。
     *
     * @param <T> 元素类型
     */
    private static class ReverseList<T> extends AbstractList<T> {
        private final List<T> source;

        /**
         * 保留源列表，供倒序视图直接读取和修改。
         *
         * @param source 非空源列表
         */
        private ReverseList(List<T> source) {
            this.source = source;
        }

        /**
         * 将倒序视图的元素下标映射到源列表。
         *
         * @param index 视图元素下标
         * @return 源列表元素下标
         * @throws IndexOutOfBoundsException 下标越界时抛出
         */
        private int sourceIndex(int index) {
            int size = source.size();
            return size - 1 - Objects.checkIndex(index, size);
        }

        /**
         * 读取倒序视图上指定下标的元素。
         *
         * @param index 元素下标
         * @return 源列表的对应元素
         */
        @Override
        public T get(int index) {
            return source.get(sourceIndex(index));
        }

        /**
         * 返回源列表的当前元素数。
         *
         * @return 元素数
         */
        @Override
        public int size() {
            return source.size();
        }

        /**
         * 在对应的源位置插入元素。
         *
         * @param index 视图插入位置，可等于长度
         * @param element 要插入的值，可空性由源列表约定
         */
        @Override
        public void add(int index, T element) {
            int size = source.size();
            Objects.checkFromToIndex(index, index, size);
            source.add(size - index, element);
        }

        /**
         * 替换源列表中的对应元素。
         *
         * @param index 元素下标
         * @param element 新值，可空性由源列表约定
         * @return 对应旧值
         */
        @Override
        public T set(int index, T element) {
            return source.set(sourceIndex(index), element);
        }

        /**
         * 从源列表删除对应元素。
         *
         * @param index 元素下标
         * @return 删除的旧值
         */
        @Override
        public T remove(int index) {
            return source.remove(sourceIndex(index));
        }

        /**
         * 清空源列表，源列表决定是否允许清空。
         */
        @Override
        public void clear() {
            source.clear();
        }

        /**
         * 将源列表中的对应区间作为倒序子视图。
         *
         * @param fromIndex 包含的起始下标
         * @param toIndex 排除的结束下标
         * @return 倒序子列表视图
         * @throws IndexOutOfBoundsException 区间无效时抛出
         */
        @Override
        public List<T> subList(int fromIndex, int toIndex) {
            int size = source.size();
            Objects.checkFromToIndex(fromIndex, toIndex, size);
            return reverse(source.subList(size - toIndex, size - fromIndex));
        }

        /**
         * 从倒序视图的第一个元素开始迭代。
         *
         * @return 以源列表迭代器反向遍历的迭代器
         */
        @Override
        public Iterator<T> iterator() {
            return listIterator(0);
        }

        /**
         * 从倒序视图的指定位置开始双向迭代。
         *
         * @param index 起始游标，可等于视图长度
         * @return 与源列表的迭代器方向相反的双向迭代器
         * @throws IndexOutOfBoundsException 起始游标无效时抛出
         */
        @Override
        public ListIterator<T> listIterator(int index) {
            int size = source.size();
            Objects.checkFromToIndex(index, index, size);
            ListIterator<T> iterator = source.listIterator(size - index);
            return new ListIterator<>() {
                private boolean canModify;

                /**
                 * 判断倒序方向上是否还有元素。
                 *
                 * @return 还有后续元素时返回 true
                 */
                @Override
                public boolean hasNext() {
                    return iterator.hasPrevious();
                }

                /**
                 * 反向读取源列表中的下一项。
                 *
                 * @return 视图中的下一项
                 */
                @Override
                public T next() {
                    T value = iterator.previous();
                    canModify = true;
                    return value;
                }

                /**
                 * 判断视图游标前是否有元素。
                 *
                 * @return 有前项时返回 true
                 */
                @Override
                public boolean hasPrevious() {
                    return iterator.hasNext();
                }

                /**
                 * 正向读取源列表中的下一项，对应视图中的前一项。
                 *
                 * @return 视图中的前一项
                 */
                @Override
                public T previous() {
                    T value = iterator.next();
                    canModify = true;
                    return value;
                }

                /**
                 * 将源游标转换为倒序游标。
                 *
                 * @return 视图中下一项的下标
                 */
                @Override
                public int nextIndex() {
                    return source.size() - iterator.nextIndex();
                }

                /**
                 * 获取视图游标前的元素下标。
                 *
                 * @return 视图中前一项的下标，位于开头时为负一
                 */
                @Override
                public int previousIndex() {
                    return nextIndex() - 1;
                }

                /**
                 * 删除上次遍历得到的元素。
                 *
                 * @throws IllegalStateException 尚未读取元素，或读取后已插入或删除时抛出
                 */
                @Override
                public void remove() {
                    if (!canModify) {
                        throw new IllegalStateException();
                    }
                    iterator.remove();
                    canModify = false;
                }

                /**
                 * 替换上次遍历得到的元素。
                 *
                 * @param element 新值，可空性由源列表约定
                 * @throws IllegalStateException 尚未读取元素，或读取后已插入或删除时抛出
                 */
                @Override
                public void set(T element) {
                    if (!canModify) {
                        throw new IllegalStateException();
                    }
                    iterator.set(element);
                }

                /**
                 * 在倒序游标前插入元素，随后将倒序游标移到新元素之后。
                 *
                 * @param element 插入值，可空性由源列表约定
                 */
                @Override
                public void add(T element) {
                    iterator.add(element);
                    /*
                     * 源迭代器移动到新元素之后，倒序视图的逻辑游标需要在其另一侧。
                     */
                    iterator.previous();
                    canModify = false;
                }
            };
        }
    }

    /**
     * 标记由支持随机访问的列表产生的倒序视图。
     *
     * @param <T> 元素类型
     */
    private static final class RandomReverseList<T> extends ReverseList<T> implements RandomAccess {
        /**
         * 保留支持随机访问的源列表。
         *
         * @param source 非空随机访问列表
         */
        private RandomReverseList(List<T> source) {
            super(source);
        }
    }

    /**
     * 按需读取和转换元素，同时将删除行为传递给源列表。
     *
     * @param <F> 源元素类型
     * @param <T> 转换后的元素类型
     */
    private static class TransformList<F, T> extends AbstractList<T> implements Serializable {
        @Serial
        private static final long serialVersionUID = 1L;
        private final List<F> source;
        private final Function<? super F, ? extends T> mapper;

        /**
         * 保存视图读写所用的源列表和转换方式。
         *
         * @param source 非空源列表
         * @param mapper 非空转换函数
         */
        private TransformList(List<F> source, Function<? super F, ? extends T> mapper) {
            this.source = source;
            this.mapper = mapper;
        }

        /**
         * 读取并转换指定元素。
         *
         * @param index 元素下标
         * @return 转换结果，可为空
         */
        @Override
        public T get(int index) {
            return mapper.apply(source.get(index));
        }

        /**
         * 获取源列表当前的元素数。
         *
         * @return 元素数
         */
        @Override
        public int size() {
            return source.size();
        }

        /**
         * 删除源元素并转换被删除的值。
         *
         * @param index 元素下标
         * @return 删除的值经转换后的结果
         */
        @Override
        public T remove(int index) {
            return mapper.apply(source.remove(index));
        }

        /**
         * 按转换结果判断是否删除源元素。
         *
         * @param predicate 非空删除条件
         * @return 源列表发生变化时返回 true
         */
        @Override
        public boolean removeIf(Predicate<? super T> predicate) {
            Objects.requireNonNull(predicate, "删除条件");
            return source.removeIf(value -> predicate.test(mapper.apply(value)));
        }

        /**
         * 清空源列表。
         */
        @Override
        public void clear() {
            source.clear();
        }

        /**
         * 按源列表顺序遍历并转换每个读取的元素。
         *
         * @return 转换迭代器
         */
        @Override
        public Iterator<T> iterator() {
            return listIterator(0);
        }

        /**
         * 返回源列表区间的转换视图，保留源子列表的修改契约。
         *
         * @param fromIndex 包含的起始下标
         * @param toIndex 排除的结束下标
         * @return 转换子列表
         */
        @Override
        public List<T> subList(int fromIndex, int toIndex) {
            return transform(source.subList(fromIndex, toIndex), mapper);
        }

        /**
         * 沿用源迭代器的遍历效率、结构修改检查以及删除能力。
         *
         * @param index 起始游标，可等于视图长度
         * @return 惰性转换的双向迭代器
         */
        @Override
        public ListIterator<T> listIterator(int index) {
            ListIterator<F> iterator = source.listIterator(index);
            return new ListIterator<>() {
                /**
                 * 查询源迭代器后面是否还有元素。
                 *
                 * @return 存在下一项时返回 true
                 */
                @Override
                public boolean hasNext() {
                    return iterator.hasNext();
                }

                /**
                 * 转换源迭代器的下一项。
                 *
                 * @return 下一项的转换结果
                 */
                @Override
                public T next() {
                    return mapper.apply(iterator.next());
                }

                /**
                 * 查询源迭代器前面是否有元素。
                 *
                 * @return 存在前一项时返回 true
                 */
                @Override
                public boolean hasPrevious() {
                    return iterator.hasPrevious();
                }

                /**
                 * 转换源迭代器的前一项。
                 *
                 * @return 前一项的转换结果
                 */
                @Override
                public T previous() {
                    return mapper.apply(iterator.previous());
                }

                /**
                 * 返回当前游标的下一项下标。
                 *
                 * @return 下一项下标
                 */
                @Override
                public int nextIndex() {
                    return iterator.nextIndex();
                }

                /**
                 * 返回当前游标的前一项下标。
                 *
                 * @return 前一项下标，位于开头时为负一
                 */
                @Override
                public int previousIndex() {
                    return iterator.previousIndex();
                }

                /**
                 * 删除源迭代器最后读取的元素。
                 */
                @Override
                public void remove() {
                    iterator.remove();
                }

                /**
                 * 拒绝通过转换结果反向替换源元素。
                 *
                 * @param element 调用方提供的转换结果
                 * @throws UnsupportedOperationException 调用时抛出
                 */
                @Override
                public void set(T element) {
                    throw new UnsupportedOperationException();
                }

                /**
                 * 拒绝通过转换结果反向创建源元素。
                 *
                 * @param element 调用方提供的转换结果
                 * @throws UnsupportedOperationException 调用时抛出
                 */
                @Override
                public void add(T element) {
                    throw new UnsupportedOperationException();
                }
            };
        }
    }

    /**
     * 标记由随机访问列表产生的转换视图。
     *
     * @param <F> 源元素类型
     * @param <T> 转换后的元素类型
     */
    private static final class RandomTransformList<F, T> extends TransformList<F, T> implements RandomAccess {
        @Serial
        private static final long serialVersionUID = 1L;
        /**
         * 保留随机访问的源列表和转换函数。
         *
         * @param source 非空随机访问列表
         * @param mapper 非空转换函数
         */
        private RandomTransformList(List<F> source, Function<? super F, ? extends T> mapper) {
            super(source, mapper);
        }
    }
}
