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

import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

/**
 * 创建用于多值返回的异构元组。元组固定长度和成员引用，成员对象由调用方管理。
 */
public final class TupleUtil {
    /**
     * 通过静态方法创建元组。
     */
    private TupleUtil() {
    }

    /**
     * 创建元组，对参数数组做防御性复制。
     *
     * @param elements 有序成员列表，可以包含 null
     * @return 独立的元组
     */
    public static Tuple of(Object... elements) {
        return new Tuple(elements);
    }

    /**
     * 提供只读访问和基于成员的值比较。
     */
    public static final class Tuple implements Iterable<Object> {
        private final Object[] elements;

        /**
         * 保存成员数组的独立副本。
         *
         * @param elements 非空成员数组，可包含 null
         */
        public Tuple(Object... elements) {
            this.elements = elements.clone();
        }

        /**
         * 取得指定成员。
         *
         * @param index 从零开始的下标
         * @return 成员，可为空
         */
        public Object get(int index) {
            return elements[index];
        }

        /**
         * 取得指定成员，并检查它符合预期类型。
         *
         * @param index 从零开始的下标
         * @param type 非空目标类型
         * @param <T> 目标类型
         * @return 成员，可为空
         */
        public <T> T get(int index, Class<T> type) {
            return type.cast(get(index));
        }

        /**
         * 查询成员数量。
         *
         * @return 元组长度
         */
        public int size() {
            return elements.length;
        }

        /**
         * 取得支持 null 的只读列表视图。
         *
         * @return 按元组顺序遍历的列表
         */
        public List<Object> toList() {
            return Collections.unmodifiableList(Arrays.asList(elements));
        }

        /**
         * 按元组顺序遍历成员。
         *
         * @return 只读迭代器
         */
        @Override
        public Iterator<Object> iterator() {
            return toList().iterator();
        }

        /**
         * 比较元组成员是否按顺序相等。
         *
         * @param other 比较对象，可为空
         * @return 具有相同成员序列时返回 true
         */
        @Override
        public boolean equals(Object other) {
            return this == other || other instanceof Tuple tuple && Arrays.equals(elements, tuple.elements);
        }

        /**
         * 计算当前成员的组合哈希。
         *
         * @return 成员序列的哈希值
         */
        @Override
        public int hashCode() {
            return Arrays.hashCode(elements);
        }

        /**
         * 将成员按相同顺序转换为文本。
         *
         * @return 可读的成员列表
         */
        @Override
        public String toString() {
            return Arrays.toString(elements);
        }
    }
}
