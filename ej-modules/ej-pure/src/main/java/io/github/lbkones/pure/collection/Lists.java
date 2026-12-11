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

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;

/**
 * 用于从 Guava Lists 迁移的静态入口。通用集合操作继承自 ListTs，视图跟随各自的源数据。
 * 类本身不持有状态，调用方负责同步共享源数据的访问。
 */
public final class Lists extends ListTs {
    /**
     * 通过静态入口使用集合工具。
     */
    private Lists() {
    }

    /**
     * 消费非空迭代器中剩余的元素，按遍历顺序创建可修改的数组列表。
     *
     * @param elements 非空迭代器，可产生空元素
     * @param <T> 元素类型
     * @return 独立数组列表
     * @throws NullPointerException 迭代器为空引用时抛出
     */
    public static <T> ArrayList<T> newArrayList(Iterator<? extends T> elements) {
        return ListTs.newArrayList(Objects.requireNonNull(elements, "源迭代器"));
    }

    /**
     * 创建一个首元素加尾数组的只读视图。
     *
     * @param first 首元素，可为空
     * @param rest 非空尾数组，替换数组元素会反映在视图中
     * @param <T> 元素类型
     * @return 只读随机访问列表
     * @throws NullPointerException 尾数组为空引用时抛出
     */
    public static <T> List<T> asList(T first, T[] rest) {
        return asListView(first, rest);
    }

    /**
     * 创建两个首元素加尾数组的只读视图。
     *
     * @param first 首元素，可为空
     * @param second 第二个元素，可为空
     * @param rest 非空尾数组，替换数组元素会反映在视图中
     * @param <T> 元素类型
     * @return 只读随机访问列表
     * @throws NullPointerException 尾数组为空引用时抛出
     */
    public static <T> List<T> asList(T first, T second, T[] rest) {
        return asListView(first, second, rest);
    }

    /**
     * 按固定长度生成惰性分组，外层大小随源列表变化。
     *
     * @param source 非空源列表
     * @param length 每组的最大元素数，必须大于零
     * @param <T> 元素类型
     * @return 只读的外层列表，组内操作委托给源列表的子列表
     * @throws NullPointerException 源列表为空引用时抛出
     * @throws IllegalArgumentException 分组长度小于等于零时抛出
     */
    public static <T> List<List<T>> partition(List<T> source, int length) {
        return partitionView(source, length);
    }
}
