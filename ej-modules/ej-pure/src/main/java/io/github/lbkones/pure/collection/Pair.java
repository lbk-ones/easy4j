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

/**
 * 保存一对关联的数据。
 *
 * @param key 键，可为空
 * @param value 值，可为空
 * @param <K> 键类型
 * @param <V> 值类型
 */
public record Pair<K, V>(K key, V value) {
    /**
     * 创建键值对。
     *
     * @param key 键，可为空
     * @param value 值，可为空
     * @param <K> 键类型
     * @param <V> 值类型
     * @return 新键值对
     */
    public static <K, V> Pair<K, V> of(K key, V value) {
        return new Pair<>(key, value);
    }

    /**
     * 获取键。
     *
     * @return 当前键
     */
    public K getKey() {
        return key;
    }

    /**
     * 获取值。
     *
     * @return 当前值
     */
    public V getValue() {
        return value;
    }
}
