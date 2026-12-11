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

import io.github.lbkones.pure.bean.BeanUtil;
import io.github.lbkones.pure.bean.Convert;
import io.github.lbkones.pure.text.StrUtil;

import java.lang.reflect.Array;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * 提供集合创建、查找、映射、分组、拆分以及对象批量转换等操作。
 * 遍历和回调默认在调用线程上按输入顺序执行，调用方负责保护共享输入集合。
 * 除明确声明为视图的结果外，本类不持有调用方集合，也无需释放资源。
 *
 * @author bokun.li
 * @date 2023/6/1
 */
public class ListTs {

    /**
     * 保留公开无参构造器，供旧包名对应的兼容类和已有子类调用。
     */
    public ListTs() {
    }

    /**
     * 按集合的遍历顺序创建顺序流，回调在哪个线程执行由调用方选择。
     *
     * @param collection 输入集合，可为空
     * @param <T>        元素类型
     * @return 顺序流，输入为空时返回空流
     */
    public static <T> Stream<T> asStream(Collection<T> collection) {
        return collection == null ? Stream.empty() : collection.stream();
    }

    /**
     * 提供可迭代来源的顺序流，空引用按空集合处理。
     *
     * @param values 可迭代来源
     * @param <T> 元素类型
     * @return 顺序流
     */
    public static <T> Stream<T> asStream(Iterable<T> values) {
        return values == null ? Stream.empty() : StreamSupport.stream(values.spliterator(), false);
    }

    /**
     * 判断迭代来源能否提供至少一个元素。
     *
     * @param values 可迭代来源，可为空
     * @return 有元素时返回 true
     */
    public static boolean isNotEmpty(Iterable<?> values) {
        return values != null && values.iterator().hasNext();
    }

    /**
     * 判断迭代来源是否为空。
     *
     * @param values 可迭代来源，可为空
     * @return 没有元素时返回 true
     */
    public static boolean isEmpty(Iterable<?> values) {
        return !isNotEmpty(values);
    }

    /**
     * 创建可修改的列表，保留原顺序和元素中的空值。
     *
     * @param values 元素数组，可为空
     * @param <T> 元素类型
     * @return 新列表
     */
    @SafeVarargs
    public static <T> ArrayList<T> mutableListOf(T... values) {
        ArrayList<T> result = new ArrayList<>(values == null ? 0 : values.length);
        if (values != null) {
            Collections.addAll(result, values);
        }
        return result;
    }

    /**
     * 检查类型是否为基本类型或其包装类。
     *
     * @param type 待检查类型，可为空
     * @return 是基本类型或包装类时返回 true
     */
    public static boolean isBasicType(Class<?> type) {
        return type != null && Convert.unWrap(type).isPrimitive();
    }

    /**
     * 按先序深度优先遍历树，在访问子节点前消费当前节点。
     * 同一对象可以出现在不同分支，当前路径上的回边会跳过。
     *
     * @param roots        根节点集合，可为空，集合中的空节点会跳过
     * @param childrenFunc 获取子节点集合的函数，结果可为空
     * @param consumer     消费非空节点的函数
     * @param <T>          节点类型
     * @throws NullPointerException 存在待访问的节点但所需回调为空时抛出
     */
    public static <T> void doLoop(
            Collection<T> roots, Function<T, ? extends Collection<T>> childrenFunc, Consumer<T> consumer) {
        if (isEmpty(roots)) {
            return;
        }

        /*
         * 用显式栈处理深树。只跟踪当前路径上的对象，以保留共享子树在不同分支上的访问。
         */
        Deque<TraversalLevel<T>> levels = new ArrayDeque<>();
        Set<Object> ancestors = Collections.newSetFromMap(new IdentityHashMap<>());
        levels.push(new TraversalLevel<>(null, roots.iterator()));
        while (!levels.isEmpty()) {
            TraversalLevel<T> level = levels.peek();
            if (!level.iterator().hasNext()) {
                ancestors.remove(level.parent());
                levels.pop();
                continue;
            }

            T node = level.iterator().next();
            if (node == null || ancestors.contains(node)) {
                continue;
            }
            consumer.accept(node);
            Collection<T> children = childrenFunc.apply(node);
            if (isNotEmpty(children)) {
                ancestors.add(node);
                levels.push(new TraversalLevel<>(node, children.iterator()));
            }
        }
    }

    /**
     * 通过字符串工具收集映射得到的非空白字符串，保留输入顺序与重复值。
     *
     * @param source 输入集合，可为空，集合中的空元素也交给映射函数处理
     * @param mapper 字符串映射函数，可为空
     * @param <T>    源元素类型
     * @return 可修改的结果列表，集合或映射函数为空时返回空列表
     * @see StrUtil#mapStringToList
     */
    public static <T> List<String> mapStringToList(Collection<T> source, Function<T, String> mapper) {
        return StrUtil.mapStringToList(source, mapper);
    }

    /**
     * 收集映射得到的非空值，保留顺序与重复值；空字符串、容器、数组和迭代器会被过滤。
     *
     * @param source 输入集合，可为空，集合中的空元素也交给映射函数处理
     * @param mapper 元素映射函数，可为空
     * @param <R>    结果元素类型
     * @param <T>    源元素类型
     * @return 可修改的结果列表，集合或映射函数为空时返回空列表
     */
    public static <R, T> List<R> mapToList(Collection<T> source, Function<T, R> mapper) {
        return collectMapped(source, mapper, ListTs::hasContent, false);
    }

    /**
     * 收集映射得到的非空值，按相等性去重并保留第一次出现的结果。
     *
     * @param source 输入集合，可为空，集合中的空元素也交给映射函数处理
     * @param mapper 元素映射函数，可为空
     * @param <R>    结果元素类型
     * @param <T>    源元素类型
     * @return 可修改的结果列表，集合或映射函数为空时返回空列表
     */
    public static <R, T> List<R> mapDistinctToList(Collection<T> source, Function<T, R> mapper) {
        return collectMapped(source, mapper, ListTs::hasContent, true);
    }

    /**
     * 通过字符串工具收集非空白映射结果，重复字符串只保留第一次出现的位置。
     *
     * @param source 输入集合，可为空，集合中的空元素也交给映射函数处理
     * @param mapper 字符串映射函数，可为空
     * @param <T>    源元素类型
     * @return 可修改的结果列表，集合或映射函数为空时返回空列表
     * @see StrUtil#mapStrDistToList
     */
    public static <T> List<String> mapStrDistToList(Collection<T> source, Function<T, String> mapper) {
        return StrUtil.mapStrDistToList(source, mapper);
    }

    /**
     * 为同包中的集合与字符串工具提供共用的映射操作，在一轮遍历中完成过滤及可选去重。
     *
     * @param source          输入集合，可为空
     * @param mapper          元素映射函数，可为空
     * @param resultPredicate 决定是否保留映射结果的内部条件
     * @param distinct        是否按结果的相等性去重
     * @param <R>             结果元素类型
     * @param <T>             源元素类型
     * @return 按输入遍历顺序收集的可修改列表
     */
    public static <R, T> List<R> collectMapped(
            Collection<T> source, Function<T, R> mapper, Predicate<R> resultPredicate, boolean distinct) {
        List<R> result = new ArrayList<>();
        if (source == null || mapper == null) {
            return result;
        }
        Set<R> seen = distinct ? new HashSet<>() : null;
        for (T element : source) {
            R mapped = mapper.apply(element);
            if (resultPredicate.test(mapped) && (seen == null || seen.add(mapped))) {
                result.add(mapped);
            }
        }
        return result;
    }

    /**
     * 按字符串键分组，将空键和实际的 "-" 键归入同一组以延续旧约定。
     *
     * @param source    输入集合，可为空
     * @param keyMapper 键映射函数，可为空，每个元素调用一次
     * @param <T>       元素类型
     * @return 可修改的分组映射，组内保留输入顺序，外层键顺序未指定
     */
    public static <T> Map<String, List<T>> groupByStrKey(Collection<T> source, Function<T, String> keyMapper) {
        if (keyMapper == null) {
            return new HashMap<>();
        }
        return groupBy(source, element -> Objects.requireNonNullElse(keyMapper.apply(element), "-"));
    }

    /**
     * 以映射得到的键对元素分组，跳过键为空的元素。
     *
     * @param source    输入集合，可为空，集合中的空元素也交给映射函数处理
     * @param keyMapper 键映射函数，可为空，每个元素调用一次
     * @param <R>       分组键类型
     * @param <T>       元素类型
     * @return 可修改的分组映射，组内保留输入顺序，外层键顺序未指定
     */
    public static <R, T> Map<R, List<T>> groupBy(Collection<T> source, Function<T, R> keyMapper) {
        Map<R, List<T>> result = new HashMap<>();
        if (source == null || keyMapper == null) {
            return result;
        }
        for (T element : source) {
            R key = keyMapper.apply(element);
            if (key != null) {
                result.computeIfAbsent(key, ignored -> new ArrayList<>()).add(element);
            }
        }
        return result;
    }

    /**
     * 以非空白字符串为键索引原有元素，键重复时保留第一个元素。
     *
     * @param source    输入集合，可为空
     * @param keyMapper 键映射函数，可为空，每个元素调用一次
     * @param <T>       元素类型
     * @return 可修改的映射，键顺序未指定
     */
    public static <T> Map<String, T> mapOne(Collection<T> source, Function<T, String> keyMapper) {
        if (keyMapper == null) {
            return new HashMap<>();
        }
        return toMap(source, element -> {
            String key = keyMapper.apply(element);
            return StrUtil.hasNonBlankText(key) ? key : null;
        });
    }

    /**
     * 以非空键索引原有元素，键重复时保留第一个元素。
     *
     * @param source    输入集合，可为空
     * @param keyMapper 键映射函数，可为空，每个元素调用一次，空键会跳过
     * @param <R>       映射键类型
     * @param <T>       元素类型
     * @return 可修改的映射，键顺序未指定
     */
    public static <R, T> Map<R, T> toMap(Collection<T> source, Function<T, R> keyMapper) {
        return toMap(source, keyMapper, Function.identity());
    }

    /**
     * 按输入顺序计算键和值，保留每个非空键对应的第一个值。
     *
     * @param source      输入集合，可为空
     * @param keyMapper   键映射函数，可为空，每个元素调用一次，空键会跳过
     * @param valueMapper 值映射函数，可为空，键非空时计算一次，结果允许为空
     * @param <R>         映射键类型
     * @param <T>         源元素类型
     * @param <V>         映射值类型
     * @return 可修改的映射，任一映射函数为空时返回空映射，键顺序未指定
     */
    public static <R, T, V> Map<R, V> toMap(
            Collection<T> source, Function<T, R> keyMapper, Function<T, V> valueMapper) {
        Map<R, V> result = new HashMap<>();
        if (source == null || keyMapper == null || valueMapper == null) {
            return result;
        }
        for (T element : source) {
            R key = keyMapper.apply(element);
            if (key != null) {
                V value = valueMapper.apply(element);
                /*
                 * 已存在的键即使对应空值，也仍然保留第一次映射的结果。
                 */
                if (!result.containsKey(key)) {
                    result.put(key, value);
                }
            }
        }
        return result;
    }

    /**
     * 按输入遍历顺序映射元素，过滤空元素及空结果。
     *
     * @param source 输入集合，可为空
     * @param mapper 元素映射函数，可为空
     * @param <R>    结果元素类型
     * @param <T>    源元素类型
     * @return 可修改的结果列表，集合或映射函数为空时返回空列表
     */
    public static <R, T> List<R> map(Collection<T> source, Function<T, R> mapper) {
        if (source == null || mapper == null) {
            return new ArrayList<>();
        }
        return source.stream()
                .filter(Objects::nonNull)
                .map(mapper)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(ArrayList::new));
    }

    /**
     * 按集合的遍历顺序拆成固定长度的连续分组，末组允许不足指定长度。
     * 列表输入使用原列表的子列表视图，其他集合先复制再拆分。
     *
     * @param source 输入集合，可为空
     * @param length 每组长度，小于等于零或大于元素个数时整组返回
     * @param <T>    元素类型
     * @return 可修改的外层列表，输入为列表时子列表与原列表共享存储，结构性变更可能使视图失效
     */
    public static <T> List<List<T>> partition(Collection<T> source, int length) {
        if (isEmpty(source)) {
            return new ArrayList<>();
        }
        List<T> elements = source instanceof List<T> list ? list : new ArrayList<>(source);
        int size = elements.size();
        if (size == 0) {
            return new ArrayList<>();
        }
        if (length <= 0 || length > size) {
            return singletonList(elements);
        }
        List<List<T>> result = new ArrayList<>(1 + (size - 1) / length);
        for (int start = 0; start < size; ) {
            int end = start + Math.min(length, size - start);
            result.add(elements.subList(start, end));
            start = end;
        }
        return result;
    }

    /**
     * 按固定长度惰性划分列表。外层视图在每次访问时按源列表的当前长度计算分组。
     *
     * @param source 非空源列表，调用方负责并发访问和视图的生命周期
     * @param length 每组的最大元素数，必须大于零
     * @param <T> 元素类型
     * @return 只读的外层视图，每组是支持源列表对应操作的子列表
     * @throws NullPointerException 源列表为空引用时抛出
     * @throws IllegalArgumentException 每组长度小于等于零时抛出
     */
    public static <T> List<List<T>> partitionView(List<T> source, int length) {
        Objects.requireNonNull(source, "源列表");
        if (length <= 0) {
            throw new IllegalArgumentException("分组长度必须大于零");
        }
        return ListViews.partition(source, length);
    }

    /**
     * 创建倒序读写视图，按源列表支持的操作同步增删和替换元素。
     *
     * @param source 非空源列表，调用方负责同步共享访问
     * @param <T> 元素类型
     * @return 倒序视图，传入本方法产生的倒序视图时返回其源列表
     * @throws NullPointerException 源列表为空引用时抛出
     */
    public static <T> List<T> reverse(List<T> source) {
        return ListViews.reverse(Objects.requireNonNull(source, "源列表"));
    }

    /**
     * 按访问顺序惰性映射源列表，每次访问元素时执行转换。删除操作会修改源列表。
     *
     * @param source 非空源列表，可含空元素
     * @param mapper 非空转换函数，须接受源列表可能包含的空值
     * @param <F> 源元素类型
     * @param <T> 目标元素类型
     * @return 与源列表共享结构的映射视图，支持读取和删除
     * @throws NullPointerException 源列表或转换函数为空时抛出
     */
    public static <F, T> List<T> transform(List<F> source, Function<? super F, ? extends T> mapper) {
        return ListViews.transform(
                Objects.requireNonNull(source, "源列表"), Objects.requireNonNull(mapper, "转换函数"));
    }

    /**
     * 按维度顺序生成笛卡尔积，最右侧维度变化最快。先复制各维度，再按下标惰性构建组合。
     *
     * @param axes 非空维度列表，各维度和其中的元素均不能为空
     * @param <T> 维度中的元素类型
     * @return 只读的组合列表。任一维度为空时返回空列表，无维度时包含一个空组合
     * @throws NullPointerException 读取的维度或元素为空时抛出
     * @throws IllegalArgumentException 组合数超过列表索引范围时抛出
     */
    public static <T> List<List<T>> cartesianProduct(List<? extends List<? extends T>> axes) {
        return ListViews.cartesianProduct(axes);
    }

    /**
     * 用可变参数指定笛卡尔积的维度，最右侧维度变化最快。
     *
     * @param axes 非空维度数组，各维度和其中的元素均不能为空
     * @param <T> 维度中的元素类型
     * @return 只读的组合列表。任一维度为空时返回空列表，无维度时包含一个空组合
     * @throws NullPointerException 维度数组、读取的维度或元素为空时抛出
     * @throws IllegalArgumentException 组合数超过列表索引范围时抛出
     */
    @SafeVarargs
    public static <T> List<List<T>> cartesianProduct(List<? extends T>... axes) {
        return cartesianProduct(Arrays.asList(axes));
    }

    /**
     * 按输入遍历顺序将集合均分，前面的组优先分得一个余数元素。
     * 对于非空集合，结果恰好包含指定份数和元素个数两者中的较小值。
     *
     * @param collection 待拆分的集合，可为空
     * @param parts      要均分的份数，输入非空时须大于零
     * @param <T>        元素类型
     * @return 包含独立可修改子列表的可修改列表，输入为空时返回不可修改的空列表
     * @throws IllegalArgumentException 输入非空且份数小于等于零时抛出
     */
    public static <T> List<List<T>> splitCollection(Collection<T> collection, int parts) {
        if (isEmpty(collection)) {
            return Collections.emptyList();
        }
        if (parts <= 0) {
            throw new IllegalArgumentException("parts 必须大于 0");
        }

        /*
         * 先获取一次快照，使支持并发修改的集合按实际读到的元素数均分。
         * 分组时直接读取数组，链表输入无需按下标寻址，也无需为切片创建临时副本。
         */
        Object[] snapshot = collection.toArray();
        int size = snapshot.length;
        if (size == 0) {
            return Collections.emptyList();
        }
        int groupCount = Math.min(parts, size);
        int groupSize = size / groupCount;
        int remainder = size % groupCount;
        List<List<T>> result = new ArrayList<>(groupCount);
        int offset = 0;
        /*
         * 将余数分散到前几组，使任意两组最多相差一个元素。
         */
        for (int group = 0; group < groupCount; group++) {
            int count = groupSize + (group < remainder ? 1 : 0);
            List<T> values = new ArrayList<>(count);
            for (int index = 0; index < count; index++) {
                @SuppressWarnings("unchecked")
                T element = (T) snapshot[offset++];
                values.add(element);
            }
            result.add(values);
        }
        return result;
    }

    /**
     * 按输入顺序收集满足条件的元素，输入的空元素同样交给条件处理。
     *
     * @param source    输入集合，可为空
     * @param predicate 元素条件，输入非空时必填
     * @param <T>       元素类型
     * @return 可修改的结果列表，输入为空时返回空列表
     * @throws NullPointerException 输入非空且条件为空时抛出
     */
    public static <T> List<T> filter(Collection<T> source, Predicate<T> predicate) {
        if (isEmpty(source)) {
            return new ArrayList<>();
        }
        return filter2(source, predicate);
    }

    /**
     * 按输入顺序收集满足条件的元素，始终校验过滤条件。
     *
     * @param source    输入集合，可为空
     * @param predicate 元素条件，不能为空
     * @param <T>       元素类型
     * @return 可修改的新列表
     * @throws NullPointerException 条件为空时抛出
     */
    public static <T> List<T> filter2(Collection<T> source, Predicate<T> predicate) {
        return asStream(source).filter(predicate).collect(Collectors.toCollection(ArrayList::new));
    }

    /**
     * 创建可修改的空数组列表，适用于需要按下标访问的场景。
     *
     * @param <T> 元素类型
     * @return 新建的数组列表
     */
    public static <T> ArrayList<T> newArrayList() {
        return new ArrayList<>();
    }

    /**
     * 复制可变参数到可修改的数组列表，保留顺序和空元素。
     *
     * @param elements 输入元素，显式传入的数组不能为空
     * @param <T> 元素类型
     * @return 独立数组列表
     * @throws NullPointerException 参数数组为空引用时抛出
     */
    @SafeVarargs
    public static <T> ArrayList<T> newArrayList(T... elements) {
        Objects.requireNonNull(elements, "元素数组");
        ArrayList<T> result = newArrayListWithExpectedSize(elements.length);
        Collections.addAll(result, elements);
        return result;
    }

    /**
     * 按遍历顺序复制元素到可修改的数组列表，保留空元素。集合输入直接走批量复制。
     *
     * @param elements 非空可迭代来源
     * @param <T> 元素类型
     * @return 独立数组列表
     * @throws NullPointerException 输入为空引用时抛出
     */
    public static <T> ArrayList<T> newArrayList(Iterable<? extends T> elements) {
        Objects.requireNonNull(elements, "元素来源");
        if (elements instanceof Collection<? extends T> collection) {
            return new ArrayList<>(collection);
        }
        return newArrayList(elements.iterator());
    }

    /**
     * 创建空数组列表，并为指定数量的元素预留存储空间。
     *
     * @param capacity 初始容量，必须大于等于零
     * @param <T> 元素类型
     * @return 新数组列表，元素数为零
     * @throws IllegalArgumentException 容量为负数时抛出
     */
    public static <T> ArrayList<T> newArrayListWithCapacity(int capacity) {
        return new ArrayList<>(capacity);
    }

    /**
     * 根据预期元素数创建空数组列表，额外预留少量空间以减少后续扩容。
     *
     * @param expectedSize 预期元素数，必须大于等于零
     * @param <T> 元素类型
     * @return 新数组列表，容量按预期元素数加十分之一再加五计算
     * @throws IllegalArgumentException 预期元素数为负数时抛出
     */
    public static <T> ArrayList<T> newArrayListWithExpectedSize(int expectedSize) {
        if (expectedSize < 0) {
            throw new IllegalArgumentException("预期元素数不能为负数");
        }
        int capacity = (int) Math.min(Integer.MAX_VALUE, 5L + expectedSize + expectedSize / 10);
        return newArrayListWithCapacity(capacity);
    }

    /**
     * 以列表接口创建可修改的空数组列表。
     *
     * @param <T> 元素类型
     * @return 新建的列表
     */
    public static <T> List<T> newList() {
        return new ArrayList<>();
    }

    /**
     * 创建可修改的空链表。
     *
     * @param <T> 元素类型
     * @return 新建的链表
     */
    public static <T> LinkedList<T> newLinkedList() {
        return new LinkedList<>();
    }

    /**
     * 创建写时复制列表，适用于读多写少且需要并发访问的场景。
     *
     * @param <T> 元素类型
     * @return 新建的线程安全列表
     */
    public static <T> CopyOnWriteArrayList<T> newCopyOnWriteArrayList() {
        return new CopyOnWriteArrayList<>();
    }

    /**
     * 复制输入元素到独立的写时复制列表，一次构建初始快照。
     *
     * @param elements 非空可迭代来源，可含空元素
     * @param <T> 元素类型
     * @return 按遍历顺序初始化的线程安全列表
     * @throws NullPointerException 输入为空引用时抛出
     */
    public static <T> CopyOnWriteArrayList<T> newCopyOnWriteArrayList(Iterable<? extends T> elements) {
        Objects.requireNonNull(elements, "元素来源");
        if (elements instanceof Collection<? extends T> collection) {
            return new CopyOnWriteArrayList<>(collection);
        }
        return new CopyOnWriteArrayList<>(newArrayList(elements));
    }

    /**
     * 按集合的遍历顺序复制元素到独立的可修改链表。
     *
     * @param collection 输入集合，不能为空
     * @param <T>        元素类型
     * @return 新建的链表
     * @throws NullPointerException 输入集合为空引用时抛出
     */
    public static <T> LinkedList<T> newLinkedList(Collection<? extends T> collection) {
        return new LinkedList<>(collection);
    }

    /**
     * 按遍历顺序复制元素到独立的链表，保留空元素。
     *
     * @param elements 非空可迭代来源
     * @param <T> 元素类型
     * @return 新建的可修改链表
     * @throws NullPointerException 输入为空引用时抛出
     */
    public static <T> LinkedList<T> newLinkedList(Iterable<? extends T> elements) {
        Objects.requireNonNull(elements, "元素来源");
        if (elements instanceof Collection<? extends T> collection) {
            return newLinkedList(collection);
        }
        LinkedList<T> result = newLinkedList();
        elements.forEach(result::add);
        return result;
    }

    /**
     * 消费迭代器中剩余的元素并保留遍历顺序。
     *
     * @param iterator 输入迭代器，可为空
     * @param <T>      元素类型
     * @return 可修改的数组列表，迭代器为空时返回空列表
     */
    public static <T> ArrayList<T> newArrayList(Iterator<? extends T> iterator) {
        ArrayList<T> result = new ArrayList<>();
        if (iterator != null) {
            iterator.forEachRemaining(result::add);
        }
        return result;
    }

    /**
     * 判断集合是否没有元素。
     *
     * @param collection 待判断的集合，可为空
     * @param <T>        元素类型
     * @return 集合为空引用或没有元素时返回 true
     */
    public static <T> boolean isEmpty(Collection<T> collection) {
        return collection == null || collection.isEmpty();
    }

    /**
     * 判断映射是否没有键值对。
     *
     * @param map 待判断的映射，可为空
     * @return 映射为空引用或没有键值对时返回 true
     */
    public static boolean isEmpty(Map<?, ?> map) {
        return map == null || map.isEmpty();
    }

    /**
     * 判断引用类型数组是否没有元素。
     *
     * @param array 待判断的数组，可为空
     * @return 数组为空引用或长度为零时返回 true
     */
    public static boolean isEmpty(Object[] array) {
        return array == null || array.length == 0;
    }

    /**
     * 判断整数数组是否没有元素。
     *
     * @param array 待判断的数组，可为空
     * @return 数组为空引用或长度为零时返回 true
     */
    public static boolean isEmpty(int[] array) {
        return array == null || array.length == 0;
    }

    /**
     * 判断字符数组是否没有元素。
     *
     * @param array 待判断的数组，可为空
     * @return 数组为空引用或长度为零时返回 true
     */
    public static boolean isEmpty(char[] array) {
        return array == null || array.length == 0;
    }

    /**
     * 判断双精度数组是否没有元素。
     *
     * @param array 待判断的数组，可为空
     * @return 数组为空引用或长度为零时返回 true
     */
    public static boolean isEmpty(double[] array) {
        return array == null || array.length == 0;
    }

    /**
     * 判断集合是否至少有一个元素。
     *
     * @param collection 待判断的集合，可为空
     * @param <T>        元素类型
     * @return 集合至少有一个元素时返回 true
     */
    public static <T> boolean isNotEmpty(Collection<T> collection) {
        return !isEmpty(collection);
    }

    /**
     * 判断引用类型数组是否至少有一个元素。
     *
     * @param array 待判断的数组，可为空
     * @param <T>   元素类型
     * @return 数组长度大于零时返回 true
     */
    public static <T> boolean isNotEmpty(T[] array) {
        return !isEmpty(array);
    }

    /**
     * 判断映射是否至少有一个键值对。
     *
     * @param map 待判断的映射，可为空
     * @return 映射至少有一个键值对时返回 true
     */
    public static boolean isNotEmpty(Map<?, ?> map) {
        return !isEmpty(map);
    }

    /**
     * 将可变参数复制到独立的可修改列表，包含参数中的空值。
     *
     * @param elements 输入元素，显式提供数组时数组本身不能为空
     * @param <T>      元素类型
     * @return 保留参数顺序的新列表
     * @throws NullPointerException 显式传入空数组引用时抛出
     */
    @SafeVarargs
    public static <T> List<T> asList(T... elements) {
        List<T> result = new ArrayList<>(elements.length);
        for (T element : elements) {
            result.add(element);
        }
        return result;
    }

    /**
     * 以固定首元素和尾数组组成只读列表视图，尾数组中的元素替换对视图可见。
     *
     * @param first 首元素，可为空
     * @param rest 非空尾数组，可含空元素
     * @param <T> 元素类型
     * @return 维持原顺序的只读视图
     * @throws NullPointerException 尾数组为空引用时抛出
     */
    public static <T> List<T> asListView(T first, T[] rest) {
        return ListViews.withPrefix(Collections.singletonList(first), rest);
    }

    /**
     * 以固定的前两个元素和尾数组组成只读列表视图，尾数组中的元素替换对视图可见。
     *
     * @param first 首元素，可为空
     * @param second 第二个元素，可为空
     * @param rest 非空尾数组，可含空元素
     * @param <T> 元素类型
     * @return 维持原顺序的只读视图
     * @throws NullPointerException 尾数组为空引用时抛出
     */
    public static <T> List<T> asListView(T first, T second, T[] rest) {
        return ListViews.withPrefix(Arrays.asList(first, second), rest);
    }

    /**
     * 将字符串的 UTF-16 码元逐个暴露为字符，支持按索引随机访问。
     *
     * @param text 非空字符串
     * @return 不可修改的字符列表，代理对以两个字符呈现
     * @throws NullPointerException 字符串为空引用时抛出
     */
    public static List<Character> charactersOf(String text) {
        return ListViews.characters(Objects.requireNonNull(text, "字符串"));
    }

    /**
     * 创建字符序列的只读 UTF-16 视图。读取时从源序列取值，源序列的修改对视图可见。
     *
     * @param text 非空字符序列，调用方负责同步共享访问
     * @return 反映当前字符序列内容的只读列表
     * @throws NullPointerException 字符序列为空引用时抛出
     */
    public static List<Character> charactersOf(CharSequence text) {
        return ListViews.characters(Objects.requireNonNull(text, "字符序列"));
    }

    /**
     * 按参数顺序收集有内容的元素，过滤空值、空字符串、空容器、空数组和空迭代器。
     *
     * @param elements 输入元素，显式提供数组时数组本身不能为空
     * @param <T>      元素类型
     * @return 可修改的新列表
     * @throws NullPointerException 显式传入空数组引用时抛出
     */
    @SafeVarargs
    public static <T> List<T> asNonNullList(T... elements) {
        List<T> result = new ArrayList<>();
        for (T element : elements) {
            if (hasContent(element)) {
                result.add(element);
            }
        }
        return result;
    }

    /**
     * 生成由随机单字符字符串组成的列表，每次从十进制数字及大小写英文字母中选取。
     * 使用当前线程的随机生成器，适用于无需密码学安全性的场景。
     *
     * @param length 结果长度，小于等于零时生成空列表
     * @return 可修改的随机字符串列表
     * @see StrUtil#randomStrList
     */
    public static List<String> randomStrList(int length) {
        return StrUtil.randomStrList(length);
    }

    /**
     * 按指定键对元素去重，保留键首次出现的位置和该键最后一次对应的元素。
     * 未提供取键函数时直接按元素相等性去重，保留第一次出现的等值元素。
     *
     * @param source    输入集合，可为空
     * @param keyMapper 取键函数，可为空，提供函数时空键会跳过，集合中的空元素由该函数处理
     * @param <T>       源元素类型
     * @param <R>       去重键类型
     * @return 可修改的新列表
     */
    public static <T, R> List<T> distinct(Collection<T> source, Function<T, R> keyMapper) {
        if (isEmpty(source)) {
            return new ArrayList<>();
        }
        if (keyMapper == null) {
            return new ArrayList<>(new LinkedHashSet<>(source));
        }
        Map<R, T> byKey = new LinkedHashMap<>();
        for (T item : source) {
            R key = keyMapper.apply(item);
            if (key != null) {
                byKey.put(key, item);
            }
        }
        return new ArrayList<>(byKey.values());
    }

    /**
     * 判断对象是否属于常用的基本值类型，包括字符串和可实例化的基本类型包装类。
     *
     * @param value 待判断的对象，可为空
     * @return 属于上述类型时返回 true
     */
    public static boolean isBasic(Object value) {
        return value instanceof String
                || value instanceof Boolean
                || value instanceof Character
                || value instanceof Byte
                || value instanceof Short
                || value instanceof Integer
                || value instanceof Long
                || value instanceof Float
                || value instanceof Double;
    }

    /**
     * 为每个输入元素创建一个目标对象并复制可读写的同名属性，必要时转换属性值。
     * 输入元素为空时仍创建目标对象，使输出位置与输入一一对应。
     *
     * @param source     输入集合，可为空
     * @param targetType 目标类型，输入非空时必须提供可构造的类型
     * @param <T>        源元素类型
     * @param <R>        目标元素类型
     * @return 保留输入顺序的可修改列表
     * @throws NullPointerException     输入非空且目标类型为空时抛出
     * @throws IllegalArgumentException 无法构造目标类型、复制或转换匹配属性时抛出
     */
    public static <T, R> List<R> copyList(Collection<T> source, Class<R> targetType) {
        return BeanUtil.copyList(source, targetType);
    }

    /**
     * 获取指定位置的元素，集合为空或位置越界时尝试构造默认对象。
     *
     * @param source      输入集合，可为空，位置按集合遍历顺序确定
     * @param index       从零开始的下标，负数视为越界
     * @param defaultType 缺失时使用的类型，可为空，提供时须能通过无参构造器实例化
     * @param <T>         元素类型
     * @return 对应元素或默认对象，下标有效且元素本身为空时直接返回 null
     * @throws IllegalArgumentException 需要默认对象但无法执行无参构造时抛出
     */
    public static <T> T getOrDefault(Collection<T> source, int index, Class<T> defaultType) {
        return getAt(source, index, () -> defaultType == null ? null : BeanUtil.newNoArgInstance(defaultType));
    }

    /**
     * 按迭代顺序获取元素，列表直接按下标读取。
     *
     * @param source 输入对象，可为空，非列表输入最多获取一次迭代器
     * @param index  从零开始的下标，负数视为越界
     * @param <T>    元素类型
     * @return 对应元素，输入为空或越界时返回 null
     */
    public static <T> T get(Iterable<T> source, int index) {
        return getAt(source, index, () -> null);
    }

    /**
     * 在数组下标有效时读取元素。
     *
     * @param source 输入数组，可为空
     * @param index  从零开始的下标，负数视为越界
     * @param <T>    元素类型
     * @return 对应元素，数组为空或越界时返回 null
     */
    public static <T> T get(T[] source, int index) {
        return source != null && index >= 0 && index < source.length ? source[index] : null;
    }

    /**
     * 获取指定位置的元素，集合为空或位置越界时返回指定的默认值。
     *
     * @param source       输入集合，可为空，位置按集合遍历顺序确定
     * @param index        从零开始的下标，负数视为越界
     * @param defaultValue 缺失时使用的默认值，可为空
     * @param <T>          元素类型
     * @return 对应元素或默认值，下标有效且元素本身为空时直接返回 null
     */
    public static <T> T get(Collection<T> source, int index, T defaultValue) {
        return getAt(source, index, () -> defaultValue);
    }

    /**
     * 读取指定位置，缺失时才计算默认值，以区分缺失元素与位置有效但元素为 null 的情况。
     *
     * @param source     输入对象，可为空，非列表对象只获取一次迭代器
     * @param index      从零开始的位置，负数视为越界
     * @param whenAbsent 位置缺失时计算默认值的操作
     * @param <T>        元素类型
     * @return 对应元素或计算出的默认值
     */
    private static <T> T getAt(Iterable<T> source, int index, Supplier<T> whenAbsent) {
        if (source == null || index < 0) {
            return whenAbsent.get();
        }
        if (source instanceof List<T> list) {
            /*
             * 列表直接读取下标。并发列表可能在检查尺寸后缩短，此时按位置缺失处理。
             */
            if (index < list.size()) {
                try {
                    return list.get(index);
                } catch (IndexOutOfBoundsException ignored) {
                    return whenAbsent.get();
                }
            }
            return whenAbsent.get();
        }
        for (T element : source) {
            if (index-- == 0) {
                return element;
            }
        }
        return whenAbsent.get();
    }

    /**
     * 按集合遍历顺序消费元素，包括集合中的空值。
     *
     * @param source   输入集合，可为空
     * @param consumer 消费函数，可为空，未提供时直接结束
     * @param <T>      元素类型
     */
    public static <T> void foreach(Collection<T> source, Consumer<T> consumer) {
        if (source != null && consumer != null) {
            source.forEach(consumer);
        }
    }

    /**
     * 合并多个数组并按元素相等性去重，保留每个元素首次出现的位置。
     *
     * @param arrays 待合并的数组，空数组引用会跳过，数组中的空元素可以保留一次
     * @param <T>    元素类型
     * @return 可修改的结果列表
     */
    @SafeVarargs
    public static <T> List<T> concat(T[]... arrays) {
        Set<T> result = new LinkedHashSet<>();
        if (arrays != null) {
            for (T[] array : arrays) {
                if (array != null) {
                    Collections.addAll(result, array);
                }
            }
        }
        return new ArrayList<>(result);
    }

    /**
     * 将数组、可迭代对象或映射遍历一层，其他非空对象作为单个值消费。
     * 基本类型数组的元素会被装箱，映射按自身的值视图遍历。
     *
     * @param source   待遍历对象，空引用时直接结束
     * @param consumer 消费函数，包含输入容器内部的空值
     * @throws NullPointerException 有待消费元素但消费函数为空时抛出
     */
    public static void loop(Object source, Consumer<Object> consumer) {
        if (source == null) {
            return;
        }
        if (source instanceof Object[] array) {
            for (Object element : array) {
                consumer.accept(element);
            }
        } else if (source.getClass().isArray()) {
            int length = Array.getLength(source);
            for (int index = 0; index < length; index++) {
                consumer.accept(Array.get(source, index));
            }
        } else if (source instanceof Iterable<?> iterable) {
            for (Object element : iterable) {
                consumer.accept(element);
            }
        } else if (source instanceof Map<?, ?> map) {
            for (Object element : map.values()) {
                consumer.accept(element);
            }
        } else {
            consumer.accept(source);
        }
    }

    /**
     * 将任意输入按 {@link #loop} 的一层遍历规则收集，并可选地映射其中的值。
     *
     * @param source 输入对象，可为空，也可为单值、数组、可迭代对象或映射
     * @param mapper 映射函数，为空时直接收集原值
     * @return 可修改的新列表，保留遍历顺序及映射产生的空值
     */
    public static List<Object> objectToListObject(Object source, Function<Object, Object> mapper) {
        List<Object> result = new ArrayList<>();
        if (mapper == null) {
            loop(source, result::add);
        } else {
            loop(source, element -> result.add(mapper.apply(element)));
        }
        return result;
    }

    /**
     * 展开多层引用数组，将可迭代元素展开一层，并按遍历顺序写入目标集合。
     * 基本类型数组作为单个元素添加，引用数组中的循环引用会跳过。
     *
     * @param array     输入数组，不能为空
     * @param flattened 可修改的结果集合，已有元素会保留，顺序和去重行为由集合自身决定
     * @throws NullPointerException 数组为空或发生追加时目标列表为空
     */
    public static void flatten(Object[] array, Collection<Object> flattened) {
        Deque<TraversalLevel<Object>> levels = new ArrayDeque<>();
        Set<Object> ancestors = Collections.newSetFromMap(new IdentityHashMap<>());
        ancestors.add(array);
        levels.push(new TraversalLevel<>(array, Arrays.asList(array).iterator()));
        while (!levels.isEmpty()) {
            TraversalLevel<Object> level = levels.peek();
            if (!level.iterator().hasNext()) {
                ancestors.remove(level.parent());
                levels.pop();
                continue;
            }

            Object element = level.iterator().next();
            if (element instanceof Object[] nested) {
                if (ancestors.add(nested)) {
                    levels.push(new TraversalLevel<>(nested, Arrays.asList(nested).iterator()));
                }
            } else if (element instanceof Iterable<?> iterable) {
                iterable.forEach(flattened::add);
            } else {
                flattened.add(element);
            }
        }
    }

    /**
     * 按 {@link #loop} 的一层遍历规则逐个映射，再转换为指定目标类型。
     *
     * @param source     输入对象，可为空，也可为单值、数组、可迭代对象或映射
     * @param targetType 目标类型，支持基本类型、常用 JDK 类型和 JavaBean，为空时保留映射后的类型
     * @param mapper     可选的预处理函数，为空时直接转换原值
     * @param <T>        目标元素类型
     * @return 保留遍历顺序及空值的可修改列表
     * @throws IllegalArgumentException 目标类型与元素值不兼容时抛出
     */
    public static <T> List<T> objectToListT(Object source, Class<T> targetType, Function<Object, Object> mapper) {
        List<T> result = new ArrayList<>();
        loop(source, element -> {
            Object mapped = mapper == null ? element : mapper.apply(element);
            result.add(Convert.convert(targetType, mapped));
        });
        return result;
    }

    /**
     * 将类型已知的集合映射为对象列表，保留输入遍历顺序及映射产生的空值。
     *
     * @param source 输入集合，可为空
     * @param mapper 元素映射函数，为空时直接复制原有元素
     * @param <T>    源元素类型
     * @return 可修改的新列表
     */
    public static <T> List<Object> objListToListObjectByT(Collection<T> source, Function<T, Object> mapper) {
        if (mapper == null) {
            return source == null ? new ArrayList<>() : new ArrayList<>(source);
        }
        return asStream(source).map(mapper).collect(Collectors.toCollection(ArrayList::new));
    }

    /**
     * 将类型已知的集合映射为字符串列表，保留映射产生的空值。
     *
     * @param source 输入集合，可为空
     * @param mapper 字符串映射函数，输入非空时必填
     * @param <T>    源元素类型
     * @return 可修改的新列表
     * @throws NullPointerException 输入非空且映射函数为空时抛出
     * @see StrUtil#tListToListString
     */
    public static <T> List<String> tListToListString(Collection<T> source, Function<T, String> mapper) {
        return StrUtil.tListToListString(source, mapper);
    }

    /**
     * 创建包含单个元素的可修改列表。
     *
     * @param value 唯一元素，可为空
     * @param <T>   元素类型
     * @return 可修改的新列表
     */
    public static <T> List<T> singletonList(T value) {
        List<T> result = new ArrayList<>(1);
        result.add(value);
        return result;
    }

    /**
     * 按集合遍历顺序连接非空元素的字符串表示。
     *
     * @param separator 分隔符，输入非空时必填
     * @param elements  待连接的集合，可为空，集合中的空元素会跳过
     * @return 拼接后的字符串，空集合返回空字符串
     * @throws NullPointerException 集合非空且分隔符为空时抛出
     * @see StrUtil#joinNonNull
     */
    public static String join(String separator, Collection<?> elements) {
        return StrUtil.joinNonNull(separator, elements);
    }

    /**
     * 按集合遍历顺序连接字符串，并按旧约定把空元素表示为 "null"。
     *
     * @param separator 分隔符，输入非空时必填
     * @param elements  待连接的集合，可为空
     * @return 拼接后的字符串，空集合返回空字符串
     * @throws NullPointerException 集合非空且分隔符为空时抛出
     * @see StrUtil#joinWithNulls
     */
    public static String join(String separator, Set<?> elements) {
        return StrUtil.joinWithNulls(separator, elements);
    }

    /**
     * 筛选可赋给目标类型且有内容的元素，保留输入顺序。
     *
     * @param source     输入集合，可为空
     * @param targetType 目标类型，可为空，匹配基本类型元素时使用包装类
     * @param <T>        目标元素类型
     * @return 可修改的新列表，目标类型为空时返回空列表
     */
    public static <T> List<T> pickByClass(Collection<?> source, Class<T> targetType) {
        List<T> result = new ArrayList<>();
        if (source == null || targetType == null) {
            return result;
        }
        for (Object element : source) {
            if (targetType.isInstance(element) && hasContent(element)) {
                result.add(targetType.cast(element));
            }
        }
        return result;
    }

    /**
     * 按字面分隔符拆分字符串，保留开头和中间的空段，丢弃末尾的空段。
     *
     * @param value     待拆分字符串，可为空
     * @param separator 字面分隔符，可为空，为空时将原字符串作为唯一元素
     * @return 拆分结果数组，输入字符串为空时返回空数组
     * @see StrUtil#splitLiteral
     */
    public static String[] split(String value, String separator) {
        return StrUtil.splitLiteral(value, separator);
    }

    /**
     * 按字面分隔符拆分字符串，以可修改的列表保留拆分顺序。
     *
     * @param value     待拆分字符串，可为空
     * @param separator 字面分隔符，可为空，为空时将原字符串作为唯一元素
     * @return 可修改的列表，丢弃末尾的空段，输入字符串为空时返回空列表
     * @see StrUtil#splitLiteralToList
     */
    public static List<String> splitToList(String value, String separator) {
        return StrUtil.splitLiteralToList(value, separator);
    }

    /**
     * 按原来的字面分隔符拆分，再使用新的分隔符连接。
     *
     * @param value        输入字符串，可为空
     * @param oldSeparator 原分隔符，可为空
     * @param newSeparator 新分隔符，拆分结果非空时必填
     * @return 用新分隔符连接的字符串，拆分规则与 {@link #splitToList} 相同
     * @throws NullPointerException 拆分结果非空且新分隔符为空时抛出
     * @see StrUtil#splitToStr
     */
    public static String splitToStr(String value, String oldSeparator, String newSeparator) {
        return StrUtil.splitToStr(value, oldSeparator, newSeparator);
    }

    /**
     * 将有内容的值加入目标集合，空容器和空字符串会跳过。
     *
     * @param target 目标集合，为空时直接结束
     * @param value  待追加的值，可为空
     * @param <T>    元素类型
     */
    public static <T> void add(Collection<T> target, T value) {
        if (target != null && hasContent(value)) {
            target.add(value);
        }
    }

    /**
     * 按输入遍历顺序批量追加非空元素，保留作为元素传入的空字符串及空容器。
     *
     * @param target 目标集合，可为空
     * @param source 输入对象，可为空，只获取一次迭代器
     * @param <T>    元素类型
     */
    public static <T> void addAll(Collection<T> target, Iterable<T> source) {
        if (target == null || source == null) {
            return;
        }
        /*
         * 先读完源对象再批量写入，使源对象为目标本身或目标视图时也可以安全复制。
         */
        List<T> values = new ArrayList<>();
        for (T element : source) {
            if (element != null) {
                values.add(element);
            }
        }
        if (!values.isEmpty()) {
            target.addAll(values);
        }
    }

    /**
     * 判断集合中是否存在与指定字符串忽略大小写相等的元素。
     *
     * @param values 待查找的集合，可为空
     * @param name   目标字符串，可为空，此时匹配集合中的空元素
     * @return 存在匹配元素时返回 true
     * @see StrUtil#equalIgnoreCase
     */
    public static boolean equalIgnoreCase(Collection<String> values, String name) {
        return StrUtil.equalIgnoreCase(values, name);
    }

    /**
     * 判断值是否有内容，沿用集合映射方法使用的广义空值规则。
     * 对于普通对象，零、false 和仅含空白字符的非空字符串均算作有内容。
     *
     * @param value 待判断的对象，可为空
     * @return 值有内容时返回 true，检查迭代器时不会取出元素
     */
    public static boolean hasContent(Object value) {
        if (value == null) {
            return false;
        }
        if (value instanceof CharSequence text) {
            return !text.isEmpty();
        }
        if (value instanceof Map<?, ?> map) {
            return !map.isEmpty();
        }
        if (value instanceof Collection<?> collection) {
            return !collection.isEmpty();
        }
        if (value instanceof Iterable<?> iterable) {
            Iterator<?> iterator = iterable.iterator();
            return iterator != null && iterator.hasNext();
        }
        if (value instanceof Iterator<?> iterator) {
            return iterator.hasNext();
        }
        return !value.getClass().isArray() || Array.getLength(value) > 0;
    }

    /**
     * 持有深度优先遍历的一层状态，退出该层时从当前路径中移除父对象。
     *
     * @param parent   当前层的父对象，根层可以为空
     * @param iterator 当前层中尚待处理的元素迭代器
     * @param <T>      当前层元素类型
     */
    private record TraversalLevel<T>(Object parent, Iterator<T> iterator) {
    }
}
