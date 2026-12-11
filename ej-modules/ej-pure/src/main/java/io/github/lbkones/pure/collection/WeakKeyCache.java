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
import java.util.WeakHashMap;
import java.util.concurrent.TimeUnit;

/**
 * 使用弱键和访问后过期规则缓存可重建的数据。所有操作在同一缓存实例上同步，读取时清理过期数据。
 *
 * @param <K> 键类型
 * @param <V> 值类型
 */
public final class WeakKeyCache<K, V> {
    private final Map<K, Entry<V>> cache = new WeakHashMap<>();
    private final long timeoutNanos;
    private long lastPruned = System.nanoTime();

    /**
     * 创建按访问时间过期的缓存。
     *
     * @param timeoutMs 有效期毫秒数，必须为正数
     */
    public WeakKeyCache(long timeoutMs) {
        if (timeoutMs <= 0) {
            throw new IllegalArgumentException("缓存有效期必须为正数");
        }
        timeoutNanos = TimeUnit.MILLISECONDS.toNanos(timeoutMs);
    }

    /**
     * 读取未过期的缓存条目，并刷新其访问时间。
     *
     * @param key 缓存键
     * @return 缓存值，缺失或过期时返回 null
     */
    public synchronized V get(K key) {
        long now = System.nanoTime();
        prune(now);
        Entry<V> entry = cache.get(key);
        if (entry == null) {
            return null;
        }
        if (now - entry.lastAccess >= timeoutNanos) {
            cache.remove(key);
            return null;
        }
        entry.lastAccess = now;
        return entry.value;
    }

    /**
     * 保存值并更新访问时间。
     *
     * @param key 缓存键
     * @param value 缓存值
     */
    public synchronized void put(K key, V value) {
        long now = System.nanoTime();
        prune(now);
        cache.put(key, new Entry<>(value, now));
    }

    /**
     * 按有效期节流整理任务，缓存无访问时无需调度线程。
     *
     * @param now 单调时钟纳秒值
     */
    private void prune(long now) {
        if (now - lastPruned >= timeoutNanos) {
            cache.values().removeIf(entry -> now - entry.lastAccess >= timeoutNanos);
            lastPruned = now;
        }
    }

    /**
     * 保存值和访问时间。
     *
     * @param <V> 值类型
     */
    private static final class Entry<V> {
        private final V value;
        private long lastAccess;

        /**
         * 创建缓存记录。
         *
         * @param value 数据
         * @param lastAccess 初次访问的单调时间
         */
        private Entry(V value, long lastAccess) {
            this.value = value;
            this.lastAccess = lastAccess;
        }
    }
}
