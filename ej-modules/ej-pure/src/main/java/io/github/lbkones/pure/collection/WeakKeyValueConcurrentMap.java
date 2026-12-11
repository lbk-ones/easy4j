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

import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.AbstractMap;
import java.util.AbstractSet;
import java.util.Iterator;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * 两端均弱引用的并发 Map，适合可重建的缓存条目。键使用 equals 和 hashCode，键值均须非空。
 * 任一端失去强引用后，访问此 Map 的线程会清理已入队的条目。缓存不创建维护线程。
 *
 * @param <K> 键类型，作为键使用期间应保持相等性和哈希不变
 * @param <V> 值类型
 */
public final class WeakKeyValueConcurrentMap<K, V> extends AbstractMap<K, V> implements ConcurrentMap<K, V> {
    private final ConcurrentMap<WeakKey<K>, WeakValue<K, V>> data;
    private final ReferenceQueue<K> keys = new ReferenceQueue<>();
    private final ReferenceQueue<V> values = new ReferenceQueue<>();

    /**
     * 以 JDK 默认容量创建空缓存。
     */
    public WeakKeyValueConcurrentMap() {
        data = new ConcurrentHashMap<>();
    }

    /**
     * 按预计条目数创建空缓存。
     *
     * @param initialCapacity 预计条目数，须非负
     */
    public WeakKeyValueConcurrentMap(int initialCapacity) {
        data = new ConcurrentHashMap<>(initialCapacity);
    }

    /**
     * 读取当前仍存活的值。
     *
     * @param key 非空查询键
     * @return 当前值，条目缺失或已回收时返回 null
     */
    @Override
    public V get(Object key) {
        purge();
        WeakValue<K, V> reference = data.get(new LookupKey(key));
        V value = reference == null ? null : reference.get();
        Reference.reachabilityFence(key);
        return value;
    }

    /**
     * 判断当前是否存在存活的映射。
     *
     * @param key 非空查询键
     * @return 键和值都仍可取得时返回 true
     */
    @Override
    public boolean containsKey(Object key) {
        return get(key) != null;
    }

    /**
     * 保存弱引用映射，替换任何已有值。
     *
     * @param key 非空键
     * @param value 非空值，使用方在需要它期间应持有强引用
     * @return 旧值，缺失或已回收时返回 null
     */
    @Override
    public V put(K key, V value) {
        Objects.requireNonNull(value, "缓存值");
        return update(key, (owner, current) -> new WeakValue<>(owner, value, values));
    }

    /**
     * 仅当不存在存活值时保存映射。
     *
     * @param key 非空键
     * @param value 非空值
     * @return 此前的存活值，成功写入时返回 null
     */
    @Override
    public V putIfAbsent(K key, V value) {
        Objects.requireNonNull(value, "缓存值");
        return update(key, (owner, current) -> current == null ? new WeakValue<>(owner, value, values) : null);
    }

    /**
     * 仅当不存在存活值时在同一键的原子更新中计算映射。
     *
     * @param key 非空键
     * @param factory 非空计算函数，返回 null 时保留缺失状态，不应递归更新此 Map
     * @return 已存在或刚算出的值，函数返回空值时返回 null
     */
    @Override
    public V computeIfAbsent(K key, Function<? super K, ? extends V> factory) {
        Objects.requireNonNull(factory, "缓存值计算函数");
        V cached = get(key);
        if (cached != null) {
            return cached;
        }
        Result<V> result = new Result<>();
        update(key, (owner, current) -> {
            result.value = current == null ? factory.apply(key) : current;
            return current == null && result.value != null ? new WeakValue<>(owner, result.value, values) : null;
        });
        return result.value;
    }

    /**
     * 删除整个键对应的映射。
     *
     * @param key 非空键
     * @return 已删除的值，缺失或已回收时返回 null
     */
    @Override
    public V remove(Object key) {
        purge();
        WeakValue<K, V> removed = data.remove(new LookupKey(key));
        V value = removed == null ? null : removed.get();
        Reference.reachabilityFence(key);
        return value;
    }

    /**
     * 仅删除仍与预期值相等的映射。
     *
     * @param key 非空键
     * @param value 预期值，为空时返回 false
     * @return 成功删除时返回 true
     */
    @Override
    public boolean remove(Object key, Object value) {
        if (value == null) {
            return false;
        }
        purge();
        LookupKey probe = new LookupKey(key);
        WeakValue<K, V> found = data.get(probe);
        while (found != null && value.equals(found.get())) {
            if (data.remove(probe, found)) {
                Reference.reachabilityFence(key);
                return true;
            }
            found = data.get(probe);
        }
        Reference.reachabilityFence(key);
        return false;
    }

    /**
     * 替换仍然存活的映射。
     *
     * @param key 非空键
     * @param value 非空新值
     * @return 替换掉的值，缺失或已回收时返回 null
     */
    @Override
    public V replace(K key, V value) {
        Objects.requireNonNull(value, "缓存值");
        return update(key, (owner, current) -> current == null ? null : new WeakValue<>(owner, value, values));
    }

    /**
     * 仅替换与预期值相等的映射。
     *
     * @param key 非空键
     * @param oldValue 非空预期值
     * @param newValue 非空新值
     * @return 成功替换时返回 true
     */
    @Override
    public boolean replace(K key, V oldValue, V newValue) {
        Objects.requireNonNull(oldValue, "预期值");
        Objects.requireNonNull(newValue, "缓存值");
        return oldValue.equals(update(key, (owner, current) ->
                oldValue.equals(current) ? new WeakValue<>(owner, newValue, values) : null));
    }

    /**
     * 清理已经入队的引用并返回估算大小。并发操作和回收阶段中的映射可能影响该值。
     *
     * @return 当前表中暂存的条目数
     */
    @Override
    public int size() {
        purge();
        return data.size();
    }

    /**
     * 删除当前缓存条目并清理已入队的引用。
     */
    @Override
    public void clear() {
        data.clear();
        purge();
    }

    /**
     * 提供支持删除的弱一致视图。迭代器跳过已经被回收的条目，读到的条目为只读快照。
     *
     * @return 由此 Map 支撑的条目视图
     */
    @Override
    public Set<Entry<K, V>> entrySet() {
        return new AbstractSet<>() {
            /**
             * 遍历仍存活的条目。
             *
             * @return 弱一致的迭代器
             */
            @Override
            public Iterator<Entry<K, V>> iterator() {
                purge();
                return new EntryIterator(data.entrySet().iterator());
            }

            /**
             * 查询缓存估算大小。
             *
             * @return 当前条目数
             */
            @Override
            public int size() {
                return WeakKeyValueConcurrentMap.this.size();
            }

            /**
             * 清空此视图对应的 Map。
             */
            @Override
            public void clear() {
                WeakKeyValueConcurrentMap.this.clear();
            }

            /**
             * 按键和值删除缓存条目。
             *
             * @param value 待删除的条目，可为空
             * @return 成功删除时返回 true
             */
            @Override
            public boolean remove(Object value) {
                return value instanceof Entry<?, ?> entry && entry.getKey() != null
                        && WeakKeyValueConcurrentMap.this.remove(entry.getKey(), entry.getValue());
            }
        };
    }

    /**
     * 以键为单位执行原子更新。已有条目沿用表中真实的键引用，供以后按值引用清理。
     *
     * @param key 非空键
     * @param operation 更新规则，返回 null 表示保留存活值
     * @return 更新开始时的存活值
     */
    private V update(K key, BiFunction<WeakKey<K>, V, WeakValue<K, V>> operation) {
        purge();
        WeakKey<K> candidate = new WeakKey<>(key, keys);
        Result<V> previous = new Result<>();
        data.compute(candidate, (ignored, old) -> {
            previous.value = old == null ? null : old.get();
            WeakKey<K> owner = old == null ? candidate : old.owner;
            WeakValue<K, V> replacement = operation.apply(owner, previous.value);
            return replacement != null ? replacement : previous.value == null ? null : old;
        });
        Reference.reachabilityFence(key);
        return previous.value;
    }

    /**
     * 删除已入队的弱引用。清理值时比较引用身份，避免旧值的回收事件移除后来写入的值。
     */
    private void purge() {
        Reference<? extends K> key;
        while ((key = keys.poll()) != null) {
            data.remove(key);
        }
        Reference<? extends V> value;
        while ((value = values.poll()) != null) {
            WeakValue<?, ?> stale = (WeakValue<?, ?>) value;
            data.remove(stale.owner, stale);
        }
    }

    /**
     * 保存一次同步映射计算期间的强引用结果。
     *
     * @param <T> 结果类型
     */
    private static final class Result<T> {
        private T value;
    }

    /**
     * 查询期间持有强引用，避免为每次查找分配 JVM 弱引用。
     *
     * @param value 非空的查询键
     */
    private record LookupKey(Object value) {
        /**
         * 校验和保存查询键。
         *
         * @param value 非空查询键
         */
        private LookupKey {
            Objects.requireNonNull(value, "缓存键");
        }

        /**
         * 取得与表中弱键一致的哈希值。
         *
         * @return 查询键的哈希值
         */
        @Override
        public int hashCode() {
            return value.hashCode();
        }

        /**
         * 使用仍然存活的键内容比较查找记录。
         *
         * @param other 比较对象，可为空
         * @return 两个键内容相等时返回 true
         */
        @Override
        public boolean equals(Object other) {
            if (other instanceof LookupKey lookup) {
                return value.equals(lookup.value);
            }
            if (other instanceof WeakKey<?> weak) {
                Object candidate = weak.get();
                return candidate != null && value.equals(candidate);
            }
            return false;
        }
    }

    /**
     * 弱键在回收后仍保留哈希，以便按自身身份从哈希表中删除。
     *
     * @param <T> 键类型
     */
    private static final class WeakKey<T> extends WeakReference<T> {
        private final int hash;

        /**
         * 缓存键的哈希并在回收队列中登记。
         *
         * @param key 非空键
         * @param queue 键的引用队列
         */
        private WeakKey(T key, ReferenceQueue<T> queue) {
            super(Objects.requireNonNull(key, "缓存键"), queue);
            hash = key.hashCode();
        }

        /**
         * 返回创建时保存的键哈希。
         *
         * @return 稳定的哈希值
         */
        @Override
        public int hashCode() {
            return hash;
        }

        /**
         * 判断是否为同一个引用，或两个引用是否仍指向相等的键。
         *
         * @param other 比较对象，可为空
         * @return 按弱键等价规则比较的结果
         */
        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            T mine = get();
            if (mine == null) {
                return false;
            }
            if (other instanceof WeakKey<?> key) {
                Object candidate = key.get();
                return candidate != null && mine.equals(candidate);
            }
            if (other instanceof LookupKey lookup) {
                return mine.equals(lookup.value());
            }
            return false;
        }
    }

    /**
     * 记录弱值及负责定位其槽位的弱键。
     *
     * @param <K> 键类型
     * @param <V> 值类型
     */
    private static final class WeakValue<K, V> extends WeakReference<V> {
        private final WeakKey<K> owner;

        /**
         * 注册能够按原槽位清理的弱值。
         *
         * @param owner 实际槽位的弱键
         * @param value 非空值
         * @param queue 值的引用队列
         */
        private WeakValue(WeakKey<K> owner, V value, ReferenceQueue<V> queue) {
            super(value, queue);
            this.owner = owner;
        }
    }

    /**
     * 读取弱一致的条目，并短暂保留预读条目的强引用。
     */
    private final class EntryIterator implements Iterator<Entry<K, V>> {
        private final Iterator<Entry<WeakKey<K>, WeakValue<K, V>>> backing;
        private Entry<K, V> next;
        private Entry<K, V> current;

        /**
         * 从并发表的迭代器读取缓存记录。
         *
         * @param backing 非空底层迭代器
         */
        private EntryIterator(Iterator<Entry<WeakKey<K>, WeakValue<K, V>>> backing) {
            this.backing = backing;
        }

        /**
         * 向前查找一个当前存活的条目。
         *
         * @return 还有可读条目时返回 true
         */
        @Override
        public boolean hasNext() {
            while (next == null && backing.hasNext()) {
                Entry<WeakKey<K>, WeakValue<K, V>> entry = backing.next();
                K key = entry.getKey().get();
                V value = entry.getValue().get();
                if (key != null && value != null) {
                    next = new SimpleImmutableEntry<>(key, value);
                }
            }
            return next != null;
        }

        /**
         * 读取下一个存活条目的只读快照。
         *
         * @return 下一个存活条目
         * @throws NoSuchElementException 迭代结束时抛出
         */
        @Override
        public Entry<K, V> next() {
            if (!hasNext()) {
                throw new NoSuchElementException();
            }
            current = next;
            next = null;
            return current;
        }

        /**
         * 删除最近返回且当前仍匹配的条目。
         *
         * @throws IllegalStateException 尚未读取条目或已执行过删除时抛出
         */
        @Override
        public void remove() {
            if (current == null) {
                throw new IllegalStateException("当前没有可删除的缓存条目");
            }
            WeakKeyValueConcurrentMap.this.remove(current.getKey(), current.getValue());
            current = null;
        }
    }
}
