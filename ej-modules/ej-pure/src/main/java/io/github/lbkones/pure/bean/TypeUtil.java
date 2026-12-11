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
package io.github.lbkones.pure.bean;

import java.lang.reflect.Type;

/**
 * 保留改名前的源码入口。新增调用使用 Convert 的目标类型优先接口。
 */
@Deprecated
public final class TypeUtil {
    /**
     * 通过静态方法调用转换接口。
     */
    private TypeUtil() {
    }

    /**
     * 以改名前的参数顺序转换到指定类型。
     *
     * @param value 待转换值，可为空
     * @param targetType 目标类，可为空
     * @param <T> 目标类型
     * @return 转换结果
     */
    public static <T> T convert(Object value, Class<T> targetType) {
        return Convert.convert(targetType, value);
    }

    /**
     * 以改名前的参数顺序转换到指定的泛型类型。
     *
     * @param value 待转换值，可为空
     * @param targetType 目标类型，可为空
     * @return 转换结果
     */
    public static Object convert(Object value, Type targetType) {
        return Convert.convert(targetType, value);
    }

    /**
     * 获取泛型映射的键和值类型。
     *
     * @param type 映射声明，可为空
     * @return 键及值的类型，无法解析时返回 null
     */
    public static Class<?>[] getMapKeyAndValueType(Type type) {
        return Convert.getMapKeyAndValueType(type);
    }

    /**
     * 获取泛型 Set 的元素类型。
     *
     * @param type 集合声明，可为空
     * @return 元素类型，无法解析时返回 null
     */
    public static Class<?> getSetType(Type type) {
        return Convert.getSetType(type);
    }

    /**
     * 获取泛型集合的元素类型。
     *
     * @param type 集合声明，可为空
     * @return 元素类型，无法解析时返回 null
     */
    public static Class<?> getCollectionType(Type type) {
        return Convert.getCollectionType(type);
    }

    /**
     * 提取声明类型的原始类。
     *
     * @param type 类型声明，可为空
     * @return 原始类，无法解析时为 Object.class
     */
    public static Class<?> getClassFromType(Type type) {
        return Convert.getClassFromType(type);
    }
}
