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
package io.github.lbkones.pure.core;

import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.pure.text.StrUtil;

import java.lang.reflect.Array;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.Iterator;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.function.Supplier;

/**
 * 提供通用对象的判空、比较和默认值处理。字符串、容器和数组各按其自身的数据形态判断。
 * 工具类无共享可变状态。检查迭代器时只查看是否还有元素。
 */
public final class ObjectUtil {

    /**
     * 通过静态方法使用对象工具。
     */
    private ObjectUtil() {
    }

    /**
     * 判断引用是否为 null。
     *
     * @param value 待检查的对象，可为空
     * @return 引用为空时返回 true
     */
    public static boolean isNull(Object value) {
        return value == null;
    }

    /**
     * 判断引用是否指向对象。
     *
     * @param value 待检查的对象，可为空
     * @return 引用非空时返回 true
     */
    public static boolean isNotNull(Object value) {
        return value != null;
    }

    /**
     * 判断对象是否没有内容。仅包含空白字符的文本、零和 false 均视为有内容。
     *
     * @param value 待检查的对象，可为空
     * @return 空引用、零长度的文本及数组、空容器、空 Optional 或无剩余元素的迭代器返回 true
     */
    public static boolean isEmpty(Object value) {
        if (value == null) {
            return true;
        }
        if (value instanceof CharSequence text) {
            return StrUtil.isEmpty(text);
        }
        if (value instanceof Collection<?> collection) {
            return collection.isEmpty();
        }
        if (value instanceof Map<?, ?> map) {
            return MapUtil.isEmpty(map);
        }
        if (value instanceof Iterable<?> iterable) {
            return !iterable.iterator().hasNext();
        }
        if (value instanceof Iterator<?> iterator) {
            return !iterator.hasNext();
        }
        if (value instanceof Optional<?> optional) {
            return optional.isEmpty();
        }
        if (value instanceof OptionalInt optional) {
            return optional.isEmpty();
        }
        if (value instanceof OptionalLong optional) {
            return optional.isEmpty();
        }
        if (value instanceof OptionalDouble optional) {
            return optional.isEmpty();
        }
        return value.getClass().isArray() && Array.getLength(value) == 0;
    }

    /**
     * 判断对象是否有内容。
     *
     * @param value 待检查的对象，可为空
     * @return 按 isEmpty 判定为有内容时返回 true
     */
    public static boolean isNotEmpty(Object value) {
        return !isEmpty(value);
    }

    /**
     * 检查是否至少有一个参数没有内容。
     *
     * @param values 待检查的对象，可包含 null，空引用参数数组按没有提供参数处理
     * @return 存在空对象时返回 true
     */
    public static boolean hasEmpty(Object... values) {
        if (values != null) {
            for (Object value : values) {
                if (isEmpty(value)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 统计没有内容的参数数量。
     *
     * @param values 待检查的对象，可包含 null，空引用参数数组按没有提供参数处理
     * @return 按 isEmpty 判定为空的参数数目
     */
    public static int emptyCount(Object... values) {
        int count = 0;
        if (values != null) {
            for (Object value : values) {
                if (isEmpty(value)) {
                    count++;
                }
            }
        }
        return count;
    }

    /**
     * 以备用值替换 null 引用。
     *
     * @param value        原值，可为空
     * @param defaultValue 备用值，可为空
     * @param <T>          返回值类型
     * @return 非空原值或备用值
     */
    public static <T> T defaultIfNull(T value, T defaultValue) {
        return value == null ? defaultValue : value;
    }

    /**
     * 仅在原值为 null 时计算备用值。
     *
     * @param value    原值，可为空
     * @param supplier 默认值提供者，仅在原值为空时必须提供，结果可为空
     * @param <T>      返回值类型
     * @return 非空原值或延迟计算的备用值
     */
    public static <T> T defaultIfNull(T value, Supplier<? extends T> supplier) {
        return value == null ? supplier.get() : value;
    }

    /**
     * 以备用值替换没有内容的对象。
     *
     * @param value        原值，可为空
     * @param defaultValue 备用值，可为空
     * @param <T>          返回值类型
     * @return 有内容的原值或备用值
     */
    public static <T> T defaultIfEmpty(T value, T defaultValue) {
        return isEmpty(value) ? defaultValue : value;
    }

    /**
     * 以备用文本替换空引用、空字符串及纯空白文本，空白规则沿用 StrUtil。
     *
     * @param value        原文本，可为空
     * @param defaultValue 备用文本，可为空
     * @param <T>          文本类型
     * @return 有非空白字符的原文本或备用文本
     */
    public static <T extends CharSequence> T defaultIfBlank(T value, T defaultValue) {
        return StrUtil.isBlank(value) ? defaultValue : value;
    }

    /**
     * 比较两个对象，同类型 BigDecimal 按数值比较，其余对象按各自的 equals 比较。
     *
     * @param first  第一个对象，可为空
     * @param second 第二个对象，可为空
     * @return 两个对象相等时返回 true
     */
    public static boolean equal(Object first, Object second) {
        if (first == second) {
            return true;
        }
        if (first instanceof BigDecimal left && second instanceof BigDecimal right) {
            return left.compareTo(right) == 0;
        }
        return first != null && first.equals(second);
    }

    /**
     * 用与 equal 相同的规则比较对象。
     *
     * @param first  第一个对象，可为空
     * @param second 第二个对象，可为空
     * @return 两个对象相等时返回 true
     */
    public static boolean equals(Object first, Object second) {
        return equal(first, second);
    }

    /**
     * 比较数组内容，支持基本类型数组和嵌套数组。其他对象按 JDK 的 equals 规则比较。
     *
     * @param first  第一个对象，可为空
     * @param second 第二个对象，可为空
     * @return 深度比较结果
     */
    public static boolean deepEquals(Object first, Object second) {
        return Objects.deepEquals(first, second);
    }

    /**
     * 按对象的自然顺序比较，null 排在所有非空值之前。
     *
     * @param first  第一个对象，可为空
     * @param second 第二个对象，可为空
     * @param <T>    支持自然顺序的类型
     * @return 第一个值较小、相等、较大时分别返回负数、零或正数
     */
    public static <T extends Comparable<? super T>> int compare(T first, T second) {
        return compare(first, second, false);
    }

    /**
     * 按自然顺序比较，同时指定空值的位置。
     *
     * @param first       第一个对象，可为空
     * @param second      第二个对象，可为空
     * @param nullGreater 是否将 null 排在所有非空值之后
     * @param <T>         支持自然顺序的类型
     * @return 第一个值较小、相等、较大时分别返回负数、零或正数
     */
    public static <T extends Comparable<? super T>> int compare(T first, T second, boolean nullGreater) {
        if (first == second) {
            return 0;
        }
        if (first == null) {
            return nullGreater ? 1 : -1;
        }
        if (second == null) {
            return nullGreater ? -1 : 1;
        }
        return first.compareTo(second);
    }
}
