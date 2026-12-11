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

import java.util.AbstractCollection;
import java.util.AbstractMap;
import java.util.AbstractSet;
import java.util.Collection;
import java.util.Iterator;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * 从源键集合提供计算、转换或筛选视图。删除沿用源集合的能力，只有筛选视图提供写回操作。
 * 视图持有源数据和回调。共享访问、键遍历和结构修改遵循源容器的约定。
 *
 * @param <K> 键类型
 * @param <V> 暴露给调用方的值类型
 */
final class MapViews<K, V> extends AbstractMap<K, V> {
    private final Set<K> keys;
    private final Predicate<? super Entry<K, V>> filter;
    private final Function<? super K, ? extends V> reader;
    private final BiFunction<? super K, ? super V, ? extends V> writer;

    /**
     * 保存视图在每次访问时使用的源键及操作。
     *
     * @param keys 非空源键集合
     * @param filter 筛选规则，空值表示所有键均可见
     * @param reader 非空值读取或计算函数
     * @param writer 写回函数，空值表示视图不支持写入
     */
    MapViews(Set<K> keys,
             Predicate<? super Entry<K, V>> filter,
             Function<? super K, ? extends V> reader,
             BiFunction<? super K, ? super V, ? extends V> writer) {
        this.keys = Objects.requireNonNull(keys, "源键集合");
        this.filter = filter;
        this.reader = reader;
        this.writer = writer;
    }

    /**
     * 判断来自源集合的键是否对视图可见。
     *
     * @param key 源集合中的键
     * @return 通过筛选条件时返回 true
     */
    private boolean visible(K key) {
        return filter == null || filter.test(MapUtil.immutableEntry(key, reader.apply(key)));
    }

    /**
     * 按源集合的匹配规则判断给定键是否在视图中。
     *
     * @param key 待检查的键，可空性由源集合决定
     * @return 源集合包含该键且筛选通过时返回 true
     */
    @Override
    @SuppressWarnings("unchecked")
    public boolean containsKey(Object key) {
        return keys.contains(key) && visible((K) key);
    }

    /**
     * 读取当前可见的条目值，惰性计算视图按此次访问执行转换。
     *
     * @param key 待查找的键
     * @return 当前值，缺少该键或计算结果为空时返回 null
     */
    @Override
    @SuppressWarnings("unchecked")
    public V get(Object key) {
        if (!keys.contains(key)) {
            return null;
        }
        K typedKey = (K) key;
        V value = reader.apply(typedKey);
        return filter == null || filter.test(MapUtil.immutableEntry(typedKey, value)) ? value : null;
    }

    /**
     * 只删除视图中的可见键，并返回其删除前的值。
     *
     * @param key 要删除的键
     * @return 移除前的值，键缺失或值为空时返回 null
     */
    @Override
    @SuppressWarnings("unchecked")
    public V remove(Object key) {
        if (!keys.contains(key)) {
            return null;
        }
        K typedKey = (K) key;
        V value = reader.apply(typedKey);
        if (filter == null || filter.test(MapUtil.immutableEntry(typedKey, value))) {
            keys.remove(key);
            return value;
        }
        return null;
    }

    /**
     * 校验写能力和筛选条件后将条目写入源映射。
     *
     * @param key 写入的键
     * @param value 写入的值
     * @return 源映射中的旧值
     * @throws UnsupportedOperationException 当前视图不支持写入时抛出
     * @throws IllegalArgumentException 写入的条目不满足筛选条件时抛出
     */
    @Override
    public V put(K key, V value) {
        checkWritable(key, value);
        return writer.apply(key, value);
    }

    /**
     * 批量写入前校验全部条目，避免遇到筛选拒绝后留下部分修改。
     *
     * @param values 非空待写入映射
     * @throws UnsupportedOperationException 当前视图不支持写入时抛出
     * @throws IllegalArgumentException 任一条目不满足筛选条件时抛出
     */
    @Override
    public void putAll(Map<? extends K, ? extends V> values) {
        if (values.isEmpty()) {
            return;
        }
        values.forEach(this::checkWritable);
        values.forEach(writer::apply);
    }

    /**
     * 检查给定条目能否写入源映射。
     *
     * @param key 写入的键
     * @param value 写入的值
     * @throws UnsupportedOperationException 当前视图不支持写入时抛出
     * @throws IllegalArgumentException 条目不满足筛选条件时抛出
     */
    private void checkWritable(K key, V value) {
        if (writer == null) {
            throw new UnsupportedOperationException();
        }
        if (!filter.test(MapUtil.immutableEntry(key, value))) {
            throw new IllegalArgumentException("条目不满足筛选条件");
        }
    }

    /**
     * 清除源集合中的可见键。
     */
    @Override
    public void clear() {
        if (filter == null) {
            keys.clear();
        } else {
            keys.removeIf(this::visible);
        }
    }

    /**
     * 计算视图的当前条目数。
     *
     * @return 当前可见的键数
     */
    @Override
    public int size() {
        if (filter == null) {
            return keys.size();
        }
        int count = 0;
        for (K key : keys) {
            if (visible(key)) {
                count++;
            }
        }
        return count;
    }

    /**
     * 查询是否存在任意可见键，无需统计全部条目。
     *
     * @return 可见键为空时返回 true
     */
    @Override
    public boolean isEmpty() {
        return filter == null ? keys.isEmpty() : !keyIterator().hasNext();
    }

    /**
     * 返回与源键集合关联的条目集合。
     *
     * @return 可遍历并删除条目的实时集合
     */
    @Override
    public Set<Entry<K, V>> entrySet() {
        return new SetView<>(this::entry,
                value -> value instanceof Entry<?, ?> entry
                        && containsKey(entry.getKey()) && Objects.equals(get(entry.getKey()), entry.getValue()),
                value -> value instanceof Entry<?, ?> entry && remove(entry.getKey(), entry.getValue()));
    }

    /**
     * 返回仅包含可见项的键集合。
     *
     * @return 与源数据同步变化的键集合
     */
    @Override
    public Set<K> keySet() {
        return new SetView<>(Function.identity(), this::containsKey, key -> containsKey(key) && keys.remove(key));
    }

    /**
     * 返回视图值集合，重复值保留，删除时修改源键集合。
     *
     * @return 当前可见值的实时集合
     */
    @Override
    public Collection<V> values() {
        return new Elements<>(reader);
    }

    /**
     * 创建在访问时读取值的条目。筛选视图的条目写操作遵循与映射相同的规则。
     *
     * @param key 可见键
     * @return 当前键的条目视图
     */
    private Entry<K, V> entry(K key) {
        return new Entry<>() {
            /**
             * 返回条目的源键。
             *
             * @return 键，可为空
             */
            @Override
            public K getKey() {
                return key;
            }

            /**
             * 读取条目的当前值并应用视图的转换。
             *
             * @return 当前值，可为空
             */
            @Override
            public V getValue() {
                return reader.apply(key);
            }

            /**
             * 向允许写入的视图替换条目值。
             *
             * @param value 写入的值
             * @return 源映射中的旧值
             */
            @Override
            public V setValue(V value) {
                return put(key, value);
            }

            /**
             * 按键和值比较两个条目。
             *
             * @param other 待比较对象，可为空
             * @return 对象为等价条目时返回 true
             */
            @Override
            public boolean equals(Object other) {
                return other instanceof Entry<?, ?> entry
                        && Objects.equals(key, entry.getKey()) && Objects.equals(getValue(), entry.getValue());
            }

            /**
             * 计算符合映射条目约定的哈希值。
             *
             * @return 键和值哈希的异或值
             */
            @Override
            public int hashCode() {
                return Objects.hashCode(key) ^ Objects.hashCode(getValue());
            }

            /**
             * 格式化当前条目的键和值。
             *
             * @return 键和值的文本表示
             */
            @Override
            public String toString() {
                return key + "=" + getValue();
            }
        };
    }

    /**
     * 沿用源键顺序创建迭代器。筛选迭代器会预读键，删除通过集合视图的操作完成。
     *
     * @return 可见键的迭代器
     */
    private Iterator<K> keyIterator() {
        Iterator<K> source = keys.iterator();
        if (filter == null) {
            return source;
        }
        return new Iterator<>() {
            private boolean ready;
            private K next;

            /**
             * 寻找并缓存下一个符合条件的键，空键同样可以被缓存。
             *
             * @return 有后继可见键时返回 true
             */
            @Override
            public boolean hasNext() {
                while (!ready && source.hasNext()) {
                    K candidate = source.next();
                    if (visible(candidate)) {
                        next = candidate;
                        ready = true;
                    }
                }
                return ready;
            }

            /**
             * 返回预读的键并重置缓存。
             *
             * @return 下一个可见键
             * @throws NoSuchElementException 没有可见键时抛出
             */
            @Override
            public K next() {
                if (!hasNext()) {
                    throw new NoSuchElementException();
                }
                ready = false;
                K result = next;
                next = null;
                return result;
            }
        };
    }

    /**
     * 将可见键投影成键、值或条目，并对源键执行集合删除操作。
     *
     * @param <E> 集合元素类型
     */
    private final class Elements<E> extends AbstractCollection<E> {
        private final Function<? super K, ? extends E> project;

        /**
         * 保存将键映射为集合元素的操作。
         *
         * @param project 非空投影函数
         */
        private Elements(Function<? super K, ? extends E> project) {
            this.project = project;
        }

        /**
         * 创建与源键顺序一致的投影迭代器。
         *
         * @return 可见元素迭代器
         */
        @Override
        public Iterator<E> iterator() {
            Iterator<K> iterator = keyIterator();
            return new Iterator<>() {
                /**
                 * 查询是否还有可见键。
                 *
                 * @return 还有元素时返回 true
                 */
                @Override
                public boolean hasNext() {
                    return iterator.hasNext();
                }

                /**
                 * 读取下一键并按需要生成结果。
                 *
                 * @return 下一个集合元素
                 */
                @Override
                public E next() {
                    return project.apply(iterator.next());
                }

                /**
                 * 删除上一个元素。筛选视图的源迭代器可能已经预读，须使用集合删除方法。
                 */
                @Override
                public void remove() {
                    iterator.remove();
                }
            };
        }

        /**
         * 返回当前视图元素数。
         *
         * @return 元素数
         */
        @Override
        public int size() {
            return MapViews.this.size();
        }

        /**
         * 移除第一个匹配的可见元素。
         *
         * @param value 待删除的元素，可为空
         * @return 匹配并删除元素时返回 true
         */
        @Override
        public boolean remove(Object value) {
            Iterator<K> iterator = keys.iterator();
            while (iterator.hasNext()) {
                K key = iterator.next();
                if (visible(key) && Objects.equals(value, project.apply(key))) {
                    iterator.remove();
                    return true;
                }
            }
            return false;
        }

        /**
         * 移除所有满足条件的可见元素。
         *
         * @param condition 非空删除条件
         * @return 至少移除一个元素时返回 true
         */
        @Override
        public boolean removeIf(Predicate<? super E> condition) {
            Objects.requireNonNull(condition, "删除条件");
            return keys.removeIf(key -> visible(key) && condition.test(project.apply(key)));
        }

        /**
         * 移除包含在指定集合中的可见元素。
         *
         * @param collection 非空元素集合
         * @return 至少移除一个元素时返回 true
         */
        @Override
        public boolean removeAll(Collection<?> collection) {
            return removeIf(collection::contains);
        }

        /**
         * 仅保留指定集合中出现的可见元素。
         *
         * @param collection 非空元素集合
         * @return 至少移除一个元素时返回 true
         */
        @Override
        public boolean retainAll(Collection<?> collection) {
            Objects.requireNonNull(collection, "保留集合");
            return removeIf(element -> !collection.contains(element));
        }

        /**
         * 移除所有可见元素。
         */
        @Override
        public void clear() {
            MapViews.this.clear();
        }
    }

    /**
     * 为唯一的投影元素提供标准集合相等性和哈希规则，沿用投影集合的源数据操作。
     *
     * @param <E> 集合元素类型
     */
    private final class SetView<E> extends AbstractSet<E> {
        private final Elements<E> elements;
        private final Predicate<Object> contains;
        private final Predicate<Object> remove;

        /**
         * 使用能够生成唯一元素的投影函数创建集合。
         *
         * @param project 非空投影函数
         * @param contains 按源映射的键匹配规则查询元素
         * @param remove 按源映射的键匹配规则删除元素
         */
        private SetView(Function<? super K, ? extends E> project, Predicate<Object> contains, Predicate<Object> remove) {
            elements = new Elements<>(project);
            this.contains = contains;
            this.remove = remove;
        }

        /**
         * 遍历当前可见元素。
         *
         * @return 实时投影迭代器
         */
        @Override
        public Iterator<E> iterator() {
            return elements.iterator();
        }

        /**
         * 返回当前元素数。
         *
         * @return 当前可见元素数
         */
        @Override
        public int size() {
            return elements.size();
        }

        /**
         * 按源映射的键规则查询可见元素。
         *
         * @param value 待查元素，可空性由源映射决定
         * @return 元素在视图中存在时返回 true
         */
        @Override
        public boolean contains(Object value) {
            return contains.test(value);
        }

        /**
         * 删除匹配的可见元素。
         *
         * @param value 待删除元素，可为空
         * @return 删除成功时返回 true
         */
        @Override
        public boolean remove(Object value) {
            return remove.test(value);
        }

        /**
         * 删除满足条件的可见元素。
         *
         * @param condition 非空删除条件
         * @return 至少移除一个元素时返回 true
         */
        @Override
        public boolean removeIf(Predicate<? super E> condition) {
            return elements.removeIf(condition);
        }

        /**
         * 删除指定集合中的可见元素。
         *
         * @param collection 非空集合
         * @return 至少移除一个元素时返回 true
         */
        @Override
        public boolean removeAll(Collection<?> collection) {
            return elements.removeAll(collection);
        }

        /**
         * 只保留指定集合中的可见元素。
         *
         * @param collection 非空集合
         * @return 至少移除一个元素时返回 true
         */
        @Override
        public boolean retainAll(Collection<?> collection) {
            return elements.retainAll(collection);
        }

        /**
         * 移除所有可见元素。
         */
        @Override
        public void clear() {
            elements.clear();
        }
    }
}
