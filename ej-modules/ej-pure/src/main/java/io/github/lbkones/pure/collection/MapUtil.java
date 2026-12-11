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

import io.github.lbkones.pure.bean.Convert;

import java.util.AbstractMap.SimpleImmutableEntry;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.BinaryOperator;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collector;

/**
 * 提供映射创建、按类型取值、筛选和变换。新建的结果由调用方持有，按方法约定保留遍历顺序。
 * 工具类无共享可变状态。输入 Map 的并发读取和原地修改仍遵循该 Map 自身的并发约定。
 */
public class MapUtil {

    /**
     * 供 Maps 等兼容入口继承，映射操作通过静态方法提供。
     */
    protected MapUtil() {
    }

    /**
     * 判断映射是否没有条目。
     *
     * @param map 待检查的映射，可为空
     * @return 映射为空引用或没有条目时返回 true
     */
    public static boolean isEmpty(Map<?, ?> map) {
        return ListTs.isEmpty(map);
    }

    /**
     * 判断映射是否至少有一个条目。
     *
     * @param map 待检查的映射，可为空
     * @return 至少有一个条目时返回 true
     */
    public static boolean isNotEmpty(Map<?, ?> map) {
        return !isEmpty(map);
    }

    /**
     * 创建同步访问的弱键映射，适合持有可丢弃键的缓存。
     *
     * @param <K> 键类型
     * @param <V> 值类型
     * @return 新弱键映射，遍历时应同步该映射
     */
    public static <K, V> Map<K, V> weakKeyMap() {
        return Collections.synchronizedMap(new WeakHashMap<>());
    }

    /**
     * 用共享的只读空映射替换空引用。
     *
     * @param map 可为空的原映射
     * @param <K> 键类型
     * @param <V> 值类型
     * @return 原映射，或一个只读空映射
     */
    public static <K, V> Map<K, V> emptyIfNull(Map<K, V> map) {
        return map == null ? Collections.emptyMap() : map;
    }

    /**
     * 用调用方提供的映射替换空引用和没有条目的映射。
     *
     * @param map          可为空的原映射
     * @param defaultValue 可为空的备用映射
     * @param <M>          两个映射共有的类型
     * @return 有条目时返回原映射，否则返回备用映射
     */
    public static <M extends Map<?, ?>> M defaultIfEmpty(M map, M defaultValue) {
        return isEmpty(map) ? defaultValue : map;
    }

    /**
     * 创建使用 JDK 默认容量的可修改哈希映射。
     *
     * @param <K> 键类型
     * @param <V> 值类型
     * @return 空哈希映射
     */
    public static <K, V> HashMap<K, V> newHashMap() {
        return new HashMap<>();
    }

    /**
     * 复制源映射到独立哈希表，可复制其中的空键和空值。
     *
     * @param source 非空源映射
     * @param <K> 键类型
     * @param <V> 值类型
     * @return 新建的可修改映射
     */
    public static <K, V> HashMap<K, V> newHashMap(Map<? extends K, ? extends V> source) {
        return new HashMap<>(source);
    }

    /**
     * 为预期条目数预留容量，并创建可修改的哈希映射。
     *
     * @param expectedSize 预期条目数，非负
     * @param <K> 键类型
     * @param <V> 值类型
     * @return 新建的空哈希映射
     * @throws IllegalArgumentException 预期条目数为负时抛出
     */
    public static <K, V> HashMap<K, V> newHashMapWithExpectedSize(int expectedSize) {
        return newHashMap(expectedSize);
    }

    /**
     * 创建按插入顺序遍历的空映射。
     *
     * @param <K> 键类型
     * @param <V> 值类型
     * @return 新建的可修改映射
     */
    public static <K, V> LinkedHashMap<K, V> newLinkedHashMap() {
        return new LinkedHashMap<>();
    }

    /**
     * 按源映射的遍历顺序复制条目，可复制空键和空值。
     *
     * @param source 非空源映射
     * @param <K> 键类型
     * @param <V> 值类型
     * @return 新建的有序映射
     */
    public static <K, V> LinkedHashMap<K, V> newLinkedHashMap(Map<? extends K, ? extends V> source) {
        return new LinkedHashMap<>(source);
    }

    /**
     * 创建按插入顺序遍历、已预留预期容量的映射。
     *
     * @param expectedSize 预期条目数，非负
     * @param <K> 键类型
     * @param <V> 值类型
     * @return 新建的空映射
     * @throws IllegalArgumentException 预期条目数为负时抛出
     */
    public static <K, V> LinkedHashMap<K, V> newLinkedHashMapWithExpectedSize(int expectedSize) {
        return new LinkedHashMap<>(hashCapacity(expectedSize));
    }

    /**
     * 创建供多个线程共享的映射。键和值均须非空。
     *
     * @param <K> 键类型
     * @param <V> 值类型
     * @return 新建的并发映射
     */
    public static <K, V> ConcurrentMap<K, V> newConcurrentMap() {
        return new ConcurrentHashMap<>();
    }

    /**
     * 按键的自然顺序创建有序映射。
     *
     * @param <K> 按自然顺序比较的键类型
     * @param <V> 值类型
     * @return 新建的空树映射
     */
    public static <K extends Comparable<? super K>, V> TreeMap<K, V> newTreeMap() {
        return new TreeMap<>();
    }

    /**
     * 复制有序映射中的条目，沿用其比较器。
     *
     * @param source 非空源映射
     * @param <K> 键类型
     * @param <V> 值类型
     * @return 新建的独立树映射
     */
    public static <K, V> TreeMap<K, V> newTreeMap(SortedMap<K, ? extends V> source) {
        return new TreeMap<>(source);
    }

    /**
     * 按指定的比较规则创建树映射。
     *
     * @param comparator 键比较器，为空时采用自然顺序
     * @param <K> 键类型
     * @param <V> 值类型
     * @return 新建的空树映射
     */
    public static <K, V> TreeMap<K, V> newTreeMap(Comparator<? super K> comparator) {
        return new TreeMap<>(comparator);
    }

    /**
     * 创建按枚举声明顺序遍历的映射。
     *
     * @param keyType 非空键枚举类型
     * @param <K> 枚举键类型
     * @param <V> 值类型
     * @return 新建的空枚举映射
     */
    public static <K extends Enum<K>, V> EnumMap<K, V> newEnumMap(Class<K> keyType) {
        return new EnumMap<>(keyType);
    }

    /**
     * 复制指定映射中的枚举键值对。空映射需提供可推断的枚举类型。
     *
     * @param source 非空源映射，普通映射至少包含一个枚举键
     * @param <K> 枚举键类型
     * @param <V> 值类型
     * @return 可修改的枚举映射
     * @throws IllegalArgumentException 空普通映射无法确定键类型时抛出
     */
    public static <K extends Enum<K>, V> EnumMap<K, V> newEnumMap(Map<K, ? extends V> source) {
        return new EnumMap<>(source);
    }

    /**
     * 创建用对象引用比较键的映射，用于跟踪访问过的对象实例。
     *
     * @param <K> 键类型
     * @param <V> 值类型
     * @return 新建的空身份映射
     */
    public static <K, V> IdentityHashMap<K, V> newIdentityHashMap() {
        return new IdentityHashMap<>();
    }

    /**
     * 复制枚举映射并按枚举声明顺序提供只读访问。
     *
     * @param source 非空源映射，键和值必须非空
     * @param <K> 枚举键类型
     * @param <V> 值类型
     * @return 不受源映射后续修改影响的只读快照
     */
    public static <K extends Enum<K>, V> Map<K, V> immutableEnumMap(Map<K, ? extends V> source) {
        if (source.isEmpty()) {
            return Map.of();
        }
        EnumMap<K, V> result = newEnumMap(source);
        result.values().forEach(Objects::requireNonNull);
        return Collections.unmodifiableMap(result);
    }

    /**
     * 创建枚举映射收集器。流归约结束后提供按枚举顺序遍历的只读快照。
     *
     * @param keyMapper 非空枚举键提取函数，结果不能为空
     * @param valueMapper 非空值提取函数，结果不能为空
     * @param <T> 输入元素类型
     * @param <K> 枚举键类型
     * @param <V> 值类型
     * @return 拒绝重复键的收集器
     */
    public static <T, K extends Enum<K>, V> Collector<T, ?, Map<K, V>> toImmutableEnumMap(
            Function<? super T, ? extends K> keyMapper,
            Function<? super T, ? extends V> valueMapper) {
        return toImmutableEnumMap(keyMapper, valueMapper, (left, right) -> {
            throw new IllegalArgumentException("枚举映射包含重复键");
        });
    }

    /**
     * 创建枚举映射收集器，重复键按提供的规则合并。
     *
     * @param keyMapper 非空枚举键提取函数，结果不能为空
     * @param valueMapper 非空值提取函数，结果不能为空
     * @param merge 非空合并函数，返回空值时移除该键
     * @param <T> 输入元素类型
     * @param <K> 枚举键类型
     * @param <V> 值类型
     * @return 生成按枚举顺序遍历的只读映射的收集器
     */
    public static <T, K extends Enum<K>, V> Collector<T, ?, Map<K, V>> toImmutableEnumMap(
            Function<? super T, ? extends K> keyMapper,
            Function<? super T, ? extends V> valueMapper,
            BinaryOperator<V> merge) {
        Objects.requireNonNull(keyMapper, "键提取函数");
        Objects.requireNonNull(valueMapper, "值提取函数");
        Objects.requireNonNull(merge, "值合并函数");
        return Collector.of(
                LinkedHashMap<K, V>::new,
                (map, item) -> map.merge(Objects.requireNonNull(keyMapper.apply(item)), valueMapper.apply(item), merge),
                (left, right) -> {
                    right.forEach((key, value) -> left.merge(key, value, merge));
                    return left;
                },
                MapUtil::immutableEnumMap);
    }

    /**
     * 使用迭代顺序构造键到计算值的只读映射。重复键保留最后一次计算的值。
     *
     * @param keys 非空键来源
     * @param valueMapper 非空值计算函数，结果不能为空
     * @param <K> 键类型
     * @param <V> 值类型
     * @return 按键首次出现的顺序遍历的只读映射
     */
    public static <K, V> Map<K, V> toMap(Iterable<K> keys, Function<? super K, ? extends V> valueMapper) {
        return toMap(keys.iterator(), valueMapper);
    }

    /**
     * 消费键迭代器并创建只读映射。
     *
     * @param keys 非空键迭代器，不能产生空键
     * @param valueMapper 非空值计算函数，结果不能为空
     * @param <K> 键类型
     * @param <V> 值类型
     * @return 按键首次出现的顺序遍历的只读映射
     */
    public static <K, V> Map<K, V> toMap(Iterator<K> keys, Function<? super K, ? extends V> valueMapper) {
        Objects.requireNonNull(valueMapper, "值计算函数");
        Map<K, V> result = newLinkedHashMap();
        keys.forEachRemaining(key -> {
            K nonNullKey = Objects.requireNonNull(key, "映射键");
            /*
             * LinkedHashMap 保留首次插入位置，重复出现时更新该键的值。
             */
            result.put(nonNullKey, Objects.requireNonNull(valueMapper.apply(nonNullKey), "映射值"));
        });
        return Collections.unmodifiableMap(result);
    }

    /**
     * 按计算出的唯一键构造只读索引。
     *
     * @param values 非空值来源
     * @param keyMapper 非空键计算函数，结果不能为空
     * @param <K> 键类型
     * @param <V> 值类型
     * @return 按值的遍历顺序构造的只读映射
     * @throws IllegalArgumentException 多个值产生相同键时抛出
     */
    public static <K, V> Map<K, V> uniqueIndex(Iterable<V> values, Function<? super V, ? extends K> keyMapper) {
        return uniqueIndex(values.iterator(), keyMapper);
    }

    /**
     * 消费值迭代器并按计算出的唯一键建立只读索引。
     *
     * @param values 非空值迭代器，不能产生空元素
     * @param keyMapper 非空键计算函数，结果不能为空
     * @param <K> 键类型
     * @param <V> 值类型
     * @return 有序的只读索引
     * @throws IllegalArgumentException 索引键重复时抛出
     */
    public static <K, V> Map<K, V> uniqueIndex(Iterator<V> values, Function<? super V, ? extends K> keyMapper) {
        Objects.requireNonNull(keyMapper, "键计算函数");
        Map<K, V> result = newLinkedHashMap();
        values.forEachRemaining(value -> {
            K key = Objects.requireNonNull(keyMapper.apply(value), "索引键");
            if (result.putIfAbsent(key, Objects.requireNonNull(value, "索引值")) != null) {
                throw new IllegalArgumentException("索引键重复：" + key);
            }
        });
        return Collections.unmodifiableMap(result);
    }

    /**
     * 复制配置的字符串属性，并包含从默认属性继承的条目。
     *
     * @param properties 非空属性表
     * @return 只读的字符串映射快照
     */
    public static Map<String, String> fromProperties(Properties properties) {
        return toMap(properties.stringPropertyNames(), properties::getProperty);
    }

    /**
     * 创建不可替换值的独立键值对。
     *
     * @param key 键，可为空
     * @param value 值，可为空
     * @param <K> 键类型
     * @param <V> 值类型
     * @return 只读键值对
     */
    public static <K, V> Map.Entry<K, V> immutableEntry(K key, V value) {
        return new SimpleImmutableEntry<>(key, value);
    }

    /**
     * 创建可导航映射的只读实时视图。
     *
     * @param source 非空源映射
     * @param <K> 键类型
     * @param <V> 值类型
     * @return 共享源数据的只读导航映射
     */
    public static <K, V> NavigableMap<K, V> unmodifiableNavigableMap(NavigableMap<K, ? extends V> source) {
        return Collections.unmodifiableNavigableMap(source);
    }

    /**
     * 包装需要同步访问的导航映射。
     *
     * @param source 非空源映射
     * @param <K> 键类型
     * @param <V> 值类型
     * @return 同步导航视图，遍历时应以返回的映射为锁
     */
    public static <K, V> NavigableMap<K, V> synchronizedNavigableMap(NavigableMap<K, V> source) {
        return Collections.synchronizedNavigableMap(source);
    }

    /**
     * 将集合的元素视为键，并在访问时计算对应的值。删除键会从源集合移除元素。
     *
     * @param keys 非空源集合
     * @param valueMapper 非空计算函数，允许返回空值
     * @param <K> 键类型
     * @param <V> 计算结果类型
     * @return 可读、可删除的实时视图
     */
    public static <K, V> Map<K, V> asMap(Set<K> keys, Function<? super K, ? extends V> valueMapper) {
        return new MapViews<>(keys, null, Objects.requireNonNull(valueMapper), null);
    }

    /**
     * 按访问顺序惰性转换源映射中的值，删除条目会修改源映射。
     *
     * @param source 非空源映射
     * @param mapper 非空值转换函数，须能处理源映射中的值
     * @param <K> 键类型
     * @param <V> 源值类型
     * @param <R> 转换后的值类型
     * @return 可读、可删除的实时转换视图
     */
    public static <K, V, R> Map<K, R> transformValues(Map<K, V> source, Function<? super V, ? extends R> mapper) {
        Objects.requireNonNull(mapper, "值转换函数");
        return transformEntries(source, (key, value) -> mapper.apply(value));
    }

    /**
     * 在读取条目时使用键和值计算新值。删除条目会修改源映射。
     *
     * @param source 非空源映射
     * @param transformer 非空条目转换函数，允许返回空值
     * @param <K> 键类型
     * @param <V> 源值类型
     * @param <R> 转换后的值类型
     * @return 可读、可删除的实时转换视图
     */
    public static <K, V, R> Map<K, R> transformEntries(
            Map<K, V> source, Maps.EntryTransformer<? super K, ? super V, ? extends R> transformer) {
        Objects.requireNonNull(transformer, "条目转换函数");
        return new MapViews<>(source.keySet(), null, key -> transformer.transformEntry(key, source.get(key)), null);
    }

    /**
     * 按键过滤源映射。经视图添加的键必须通过过滤条件。
     *
     * @param source 非空源映射
     * @param predicate 非空键筛选条件
     * @param <K> 键类型
     * @param <V> 值类型
     * @return 可读写的实时筛选视图
     */
    public static <K, V> Map<K, V> filterKeys(Map<K, V> source, Predicate<? super K> predicate) {
        Objects.requireNonNull(predicate, "键筛选条件");
        return filterEntries(source, entry -> predicate.test(entry.getKey()));
    }

    /**
     * 按值过滤源映射。经视图添加或替换的值必须通过过滤条件。
     *
     * @param source 非空源映射
     * @param predicate 非空值筛选条件
     * @param <K> 键类型
     * @param <V> 值类型
     * @return 可读写的实时筛选视图
     */
    public static <K, V> Map<K, V> filterValues(Map<K, V> source, Predicate<? super V> predicate) {
        Objects.requireNonNull(predicate, "值筛选条件");
        return filterEntries(source, entry -> predicate.test(entry.getValue()));
    }

    /**
     * 仅在视图中显示符合条件的条目，修改会传递给源映射。
     *
     * @param source 非空源映射
     * @param predicate 非空条目筛选条件，写操作也受该条件约束
     * @param <K> 键类型
     * @param <V> 值类型
     * @return 可读写的实时筛选视图
     */
    public static <K, V> Map<K, V> filterEntries(Map<K, V> source, Predicate<? super Map.Entry<K, V>> predicate) {
        return new MapViews<>(source.keySet(), Objects.requireNonNull(predicate), source::get, source::put);
    }

    /**
     * 按值相等规则比较两个映射，结果采用左侧的键顺序。
     *
     * @param left 非空左侧映射
     * @param right 非空右侧映射
     * @param <K> 键类型
     * @param <V> 值类型
     * @return 共同、不同和单侧条目的只读快照
     */
    public static <K, V> MapDifference<K, V> difference(
            Map<? extends K, ? extends V> left, Map<? extends K, ? extends V> right) {
        if (left instanceof SortedMap<? extends K, ? extends V> sorted) {
            @SuppressWarnings("unchecked")
            SortedMap<K, ? extends V> typed = (SortedMap<K, ? extends V>) sorted;
            return difference(typed, right);
        }
        return difference(left, right, Objects::equals);
    }

    /**
     * 使用调用方提供的规则比较同键条目的值。
     *
     * @param left 非空左侧映射
     * @param right 非空右侧映射
     * @param equivalent 非空值比较函数，值为空时由映射工具判断相等性
     * @param <K> 键类型
     * @param <V> 值类型
     * @return 只读差异快照
     */
    public static <K, V> MapDifference<K, V> difference(
            Map<? extends K, ? extends V> left,
            Map<? extends K, ? extends V> right,
            BiPredicate<? super V, ? super V> equivalent) {
        return new MapDifference<>(left, right, Objects.requireNonNull(equivalent),
                newLinkedHashMap(), newLinkedHashMap(right), newLinkedHashMap(), newLinkedHashMap());
    }

    /**
     * 按左侧映射的比较器生成有序差异。
     *
     * @param left 非空左侧有序映射
     * @param right 非空右侧映射，其键必须能按左侧规则比较
     * @param <K> 键类型
     * @param <V> 值类型
     * @return 按左侧规则排列的只读差异快照
     */
    public static <K, V> SortedMapDifference<K, V> difference(
            SortedMap<K, ? extends V> left, Map<? extends K, ? extends V> right) {
        Comparator<? super K> comparator = left.comparator();
        SortedMap<K, V> onlyRight = newTreeMap(comparator);
        onlyRight.putAll(right);
        return new SortedMapDifference<>(left, right, newTreeMap(comparator), onlyRight,
                newTreeMap(comparator), newTreeMap(comparator));
    }

    /**
     * 按预计条目数创建可修改的哈希映射。
     *
     * @param expectedSize 预计条目数，至少为零
     * @param <K>          键类型
     * @param <V>          值类型
     * @return 空哈希映射
     * @throws IllegalArgumentException 预计条目数为负数时抛出
     */
    public static <K, V> HashMap<K, V> newHashMap(int expectedSize) {
        return newHashMap(expectedSize, false);
    }

    /**
     * 按预计条目数创建普通或按插入顺序遍历的哈希映射。
     *
     * @param expectedSize 预计条目数，至少为零
     * @param linked       是否保留插入顺序
     * @param <K>          键类型
     * @param <V>          值类型
     * @return 可修改的空映射
     * @throws IllegalArgumentException 预计条目数为负数时抛出
     */
    public static <K, V> HashMap<K, V> newHashMap(int expectedSize, boolean linked) {
        int capacity = hashCapacity(expectedSize);
        return linked ? new LinkedHashMap<>(capacity) : new HashMap<>(capacity);
    }

    /**
     * 创建含一个键值对的可修改映射。
     *
     * @param key   键，可为空
     * @param value 值，可为空
     * @param <K>   键类型
     * @param <V>   值类型
     * @return 含指定条目的哈希映射
     */
    public static <K, V> HashMap<K, V> of(K key, V value) {
        HashMap<K, V> result = newHashMap(1);
        result.put(key, value);
        return result;
    }

    /**
     * 读取并转换指定键的值，缺失时返回 null。
     *
     * @param map  源映射，可为空
     * @param key  读取的键，可空性由源映射决定
     * @param type 非空的目标类型
     * @param <T>  返回值类型
     * @return 原值、转换后的值或 null
     * @throws IllegalArgumentException 非空键值无法转换为目标类型时抛出
     */
    public static <T> T get(Map<?, ?> map, Object key, Class<T> type) {
        return get(map, key, type, null);
    }

    /**
     * 读取并按项目的类型转换规则转换指定键的值。已经匹配目标类的值直接返回。
     *
     * @param map          源映射，可为空
     * @param key          读取的键，可空性由源映射决定
     * @param type         非空目标类
     * @param defaultValue 映射、键值或转换结果为空时使用的默认值，可为空
     * @param <T>          返回值类型
     * @return 原值、转换后的值或默认值
     * @throws IllegalArgumentException 非空键值无法转换为目标类型时抛出
     */
    public static <T> T get(Map<?, ?> map, Object key, Class<T> type, T defaultValue) {
        Objects.requireNonNull(type, "目标类型");
        Object value = map == null ? null : map.get(key);
        if (value == null) {
            return defaultValue;
        }
        if (type.isInstance(value)) {
            return type.cast(value);
        }
        T converted = Convert.convert(type, value);
        return converted == null ? defaultValue : converted;
    }

    /**
     * 读取指定键的字符串值，使用项目的文本转换规则。
     *
     * @param map 源映射，可为空
     * @param key 读取的键，可空性由源映射决定
     * @return 转换后的字符串，缺失值返回 null
     */
    public static String getStr(Map<?, ?> map, Object key) {
        return get(map, key, String.class, null);
    }

    /**
     * 读取指定键的整数值，数值转换遵循 Convert 的规则。
     *
     * @param map 源映射，可为空
     * @param key 读取的键，可空性由源映射决定
     * @return 转换后的整数，缺失值返回 null
     * @throws IllegalArgumentException 值无法转换为整数时抛出
     */
    public static Integer getInt(Map<?, ?> map, Object key) {
        return get(map, key, Integer.class, null);
    }

    /**
     * 读取指定键的长整数值，数值转换遵循 Convert 的规则。
     *
     * @param map 源映射，可为空
     * @param key 读取的键，可空性由源映射决定
     * @return 转换后的长整数，缺失值返回 null
     * @throws IllegalArgumentException 值无法转换为长整数时抛出
     */
    public static Long getLong(Map<?, ?> map, Object key) {
        return get(map, key, Long.class, null);
    }

    /**
     * 读取指定键的布尔值，布尔转换遵循 Convert 的规则。
     *
     * @param map 源映射，可为空
     * @param key 读取的键，可空性由源映射决定
     * @return 转换后的布尔值，缺失值返回 null
     */
    public static Boolean getBool(Map<?, ?> map, Object key) {
        return get(map, key, Boolean.class, null);
    }

    /**
     * 筛选条目并复制到新映射，结果按源映射的遍历顺序排列。
     *
     * @param map       源映射，可为空
     * @param predicate 非空筛选条件，可接收含空键或空值的条目
     * @param <K>       键类型
     * @param <V>       值类型
     * @return 独立且可修改的有序映射
     */
    public static <K, V> Map<K, V> filter(Map<K, V> map, Predicate<? super Map.Entry<K, V>> predicate) {
        Objects.requireNonNull(predicate, "条目筛选条件");
        Map<K, V> result = new LinkedHashMap<>();
        if (map != null) {
            for (Map.Entry<K, V> entry : map.entrySet()) {
                if (predicate.test(entry)) {
                    result.put(entry.getKey(), entry.getValue());
                }
            }
        }
        return result;
    }

    /**
     * 使用键和值计算新值，原键及其遍历顺序保留。
     *
     * @param map    源映射，可为空
     * @param mapper 非空新值计算函数，允许返回 null
     * @param <K>    键类型
     * @param <V>    原值类型
     * @param <R>    结果值类型
     * @return 独立且可修改的有序映射
     */
    public static <K, V, R> Map<K, R> map(Map<K, V> map, BiFunction<? super K, ? super V, ? extends R> mapper) {
        Objects.requireNonNull(mapper, "值映射函数");
        Map<K, R> result = newHashMap(map == null ? 0 : map.size(), true);
        if (map != null) {
            map.forEach((key, value) -> result.put(key, mapper.apply(key, value)));
        }
        return result;
    }

    /**
     * 交换映射的键和值，重复的新键采用最后一个值，并保留首次出现的位置。
     *
     * @param map 源映射，可为空，支持空键或空值
     * @param <K> 原键类型
     * @param <V> 原值类型
     * @return 独立且可修改的有序映射
     */
    public static <K, V> Map<V, K> reverse(Map<K, V> map) {
        Map<V, K> result = newHashMap(map == null ? 0 : map.size(), true);
        if (map != null) {
            map.forEach((key, value) -> result.put(value, key));
        }
        return result;
    }

    /**
     * 原地删除值为 null 的条目。
     *
     * @param map 支持通过条目迭代器删除的映射，可为空
     * @param <K> 键类型
     * @param <V> 值类型
     * @return 原映射，输入为空时返回 null
     * @throws UnsupportedOperationException 映射不支持所需的条目删除时抛出
     */
    public static <K, V> Map<K, V> removeNullValue(Map<K, V> map) {
        if (map != null) {
            map.values().removeIf(Objects::isNull);
        }
        return map;
    }

    /**
     * 按默认负载因子 0.75 计算可容纳预期条目的初始容量。
     *
     * @param expectedSize 预计条目数，至少为零
     * @return 容量，限制在 JDK 哈希表的最大容量以内
     * @throws IllegalArgumentException 预计条目数为负数时抛出
     */
    static int hashCapacity(int expectedSize) {
        if (expectedSize < 0) {
            throw new IllegalArgumentException("预计条目数不能为负数");
        }
        /*
         * 整数向上取整，避免刚好落在负载阈值时多申请一倍的表容量。
         */
        return (int) Math.min((expectedSize * 4L + 2) / 3, 1 << 30);
    }
}
