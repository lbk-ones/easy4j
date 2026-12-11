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

import java.lang.reflect.Array;
import java.util.Arrays;
import java.util.Objects;

/**
 * 提供引用数组和基本类型数组的常用操作。生成的新数组独立持有，数组元素仍按原引用共享。
 */
public final class ArrayUtil {
    /**
     * 通过静态方法使用数组工具。
     */
    private ArrayUtil() {
    }

    /**
     * 判断对象是否是任意类型的数组。
     *
     * @param value 待检查对象，可为空
     * @return 参数为数组时返回 true
     */
    public static boolean isArray(Object value) {
        return value != null && value.getClass().isArray();
    }

    /**
     * 检查数组是否没有元素。
     *
     * @param array 可为空的引用数组或基本类型数组
     * @return 空引用或长度为零时返回 true
     * @throws IllegalArgumentException 非空对象不是数组时抛出
     */
    public static boolean isEmpty(Object array) {
        return length(array) == 0;
    }

    /**
     * 检查数组是否含有元素。
     *
     * @param array 可为空的引用数组或基本类型数组
     * @return 至少有一个元素时返回 true
     * @throws IllegalArgumentException 非空对象不是数组时抛出
     */
    public static boolean isNotEmpty(Object array) {
        return length(array) != 0;
    }

    /**
     * 获取数组长度，引用数组直接读取长度字段。
     *
     * @param array 可为空的数组
     * @return 元素数量，空引用返回零
     * @throws IllegalArgumentException 非空对象不是数组时抛出
     */
    public static int length(Object array) {
        if (array instanceof Object[] values) {
            return values.length;
        }
        return array == null ? 0 : Array.getLength(array);
    }

    /**
     * 查找引用数组中首次出现的元素。
     *
     * @param array 原数组，可为空
     * @param target 待查元素，可为空
     * @param <T> 元素类型
     * @return 首个匹配下标，未找到时返回 -1
     */
    public static <T> int indexOf(T[] array, T target) {
        if (array != null) {
            for (int index = 0; index < array.length; index++) {
                if (Objects.equals(target, array[index])) {
                    return index;
                }
            }
        }
        return -1;
    }

    /**
     * 判断引用数组是否包含指定元素。
     *
     * @param array 原数组，可为空
     * @param target 待查元素，可为空
     * @param <T> 元素类型
     * @return 找到匹配项时返回 true
     */
    public static <T> boolean contains(T[] array, T target) {
        return indexOf(array, target) >= 0;
    }

    /**
     * 向数组末尾添加元素，只分配一个结果数组。
     *
     * @param array 原数组，可为空
     * @param values 追加元素，有效数组的元素类型应与原数组兼容
     * @param <T> 元素类型
     * @return 独立的新数组，两者均为空引用时返回 null
     */
    @SafeVarargs
    public static <T> T[] append(T[] array, T... values) {
        if (array == null) {
            return values == null ? null : values.clone();
        }
        if (values == null || values.length == 0) {
            return array.clone();
        }
        T[] result = Arrays.copyOf(array, Math.addExact(array.length, values.length));
        System.arraycopy(values, 0, result, array.length, values.length);
        return result;
    }

    /**
     * 按输入顺序拼接多个数组，跳过空引用。
     *
     * @param arrays 数组列表，可包含 null，各数组的元素须与调用时推断的类型兼容
     * @param <T> 公共元素类型
     * @return 新数组，元素类型取自可变参数数组的组件类型，空引用参数返回 null
     */
    @SafeVarargs
    @SuppressWarnings("unchecked")
    public static <T> T[] addAll(T[]... arrays) {
        if (arrays == null) {
            return null;
        }
        int length = 0;
        for (T[] array : arrays) {
            if (array != null) {
                length = Math.addExact(length, array.length);
            }
        }
        Class<?> arrayType = arrays.getClass().getComponentType();
        T[] first = arrays.length == 0 ? null : arrays[0];
        T[] result;
        int offset = 0;
        int start = 0;
        /*
         * 首个数组的运行时类型一致时，分配数组的同时复制首段。
         * 混合子类型则按公共类型创建结果，避免把结果错误收窄成首段类型。
         */
        if (first != null && first.getClass() == arrayType) {
            result = Arrays.copyOf(first, length);
            offset = first.length;
            start = 1;
        } else {
            result = (T[]) Array.newInstance(arrayType.getComponentType(), length);
        }
        for (int index = start; index < arrays.length; index++) {
            T[] array = arrays[index];
            if (array != null) {
                System.arraycopy(array, 0, result, offset, array.length);
                offset += array.length;
            }
        }
        return result;
    }

    /**
     * 读取数组元素，基本类型值会装箱。
     *
     * @param array 原数组，可为空
     * @param index 元素下标，负数从数组末尾向前计数
     * @return 元素值，空数组或越界时返回 null
     * @throws IllegalArgumentException 非空对象不是数组时抛出
     */
    public static Object get(Object array, int index) {
        int length = length(array);
        int normalized = index < 0 ? length + index : index;
        return normalized < 0 || normalized >= length ? null : Array.get(array, normalized);
    }
}
