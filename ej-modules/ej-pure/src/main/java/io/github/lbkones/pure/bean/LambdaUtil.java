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

import java.beans.Introspector;
import java.io.Serializable;
import java.lang.invoke.SerializedLambda;
import java.lang.reflect.Method;
import java.util.Objects;

/**
 * 读取可序列化方法引用的元数据。按 Lambda 类缓存写替换方法和属性名，缓存随类卸载释放，并且仅保留元数据。
 */
public final class LambdaUtil {
    private static final ClassValue<Accessor> ACCESSORS = new ClassValue<>() {
        /**
         * 查找当前 Lambda 类用于导出元数据的私有写替换方法。
         *
         * @param type Lambda 实现类
         * @return 当前实现类的访问器
         */
        @Override
        protected Accessor computeValue(Class<?> type) {
            try {
                return new Accessor(ReflectUtil.setAccessible(type.getDeclaredMethod("writeReplace")));
            } catch (NoSuchMethodException failure) {
                throw new IllegalArgumentException("对象不是可序列化 Lambda " + type.getName(), failure);
            }
        }
    };

    /**
     * 保存 Lambda 类的可复用反射方法和已计算的属性名。
     */
    private static final class Accessor {
        private final Method method;
        private volatile String fieldName;

        /**
         * 保存已开放反射访问的写替换方法。
         *
         * @param method 非空方法
         */
        private Accessor(Method method) {
            this.method = method;
        }
    }

    /**
     * 通过静态方法使用 Lambda 工具。
     *
     */
    private LambdaUtil() {

    }

    /**
     * 通过 Lambda 的写替换方法读取元数据。
     *
     * @param function 非空可序列化 Lambda 或方法引用
     * @return 本次 Lambda 的元数据，包含运行时捕获参数
     * @throws IllegalArgumentException 对象不是可序列化 Lambda 或无法访问元数据时抛出
     */
    public static SerializedLambda resolve(Serializable function) {
        Accessor accessor = ACCESSORS.get(Objects.requireNonNull(function, "Lambda").getClass());
        Object result = ReflectUtil.invoke(function, accessor.method);
        if (result instanceof SerializedLambda serialized) {
            return serialized;
        }
        throw new IllegalArgumentException("对象没有可用的 Lambda 元数据");
    }

    /**
     * 读取 Lambda 最终引用的实现方法名称。
     *
     * @param function 非空可序列化 Lambda 或方法引用
     * @return 实现方法名称
     */
    public static String getMethodName(Serializable function) {
        return resolve(function).getImplMethodName();
    }

    /**
     * 从 JavaBean getter 或 setter 方法引用计算属性名，保留 URL 等标准 JavaBean 大写缩写。
     *
     * @param function 非空可序列化方法引用
     * @param <T> 接收对象类型
     * @param <R> 方法返回类型
     * @return JavaBean 属性名
     * @throws IllegalArgumentException 无法读取元数据或引用名称不满足 JavaBean 访问器约定时抛出
     */
    public static <T, R> String getFieldName(SFunction<T, R> function) {
        Accessor accessor = ACCESSORS.get(Objects.requireNonNull(function, "方法引用").getClass());
        String name = accessor.fieldName;
        if (name == null) {
            String methodName = getMethodName(function);
            int prefix = methodName.startsWith("is") ? 2 :
                    methodName.startsWith("get") || methodName.startsWith("set") ? 3 : 0;
            if (prefix == 0 || methodName.length() == prefix) {
                throw new IllegalArgumentException("需要 JavaBean 访问方法引用 " + methodName);
            }
            name = Introspector.decapitalize(methodName.substring(prefix));
            accessor.fieldName = name;
        }
        return name;
    }

}
