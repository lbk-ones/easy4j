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
 * 为使用 Guava Maps 调用习惯的代码提供导入入口。方法由 MapUtil 实现，类本身不持有状态。
 */
public final class Maps extends MapUtil {
    /**
     * 通过静态方法使用映射工具。
     */
    private Maps() {
    }

    /**
     * 根据源条目的键和值计算视图中的值。转换按访问发生，回调应无副作用。
     *
     * @param <K> 源键类型
     * @param <V> 源值类型
     * @param <R> 转换后的值类型
     */
    @FunctionalInterface
    public interface EntryTransformer<K, V, R> {
        /**
         * 计算给定键值对的结果。
         *
         * @param key 源键，可空性由源映射决定
         * @param value 源值，可空性由源映射决定
         * @return 转换结果，可为空
         */
        R transformEntry(K key, V value);
    }
}
