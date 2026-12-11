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

import java.lang.reflect.Array;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 按目标的类型声明解析 Bean 属性中的泛型变量。
 * 解析器在建立属性元数据或执行一次转换时使用，持有类型信息。
 */
final class ConvertTypeBindings {
    private final Map<TypeVariable<?>, Type> variables = new HashMap<>();

    /**
     * 收集目标类、外部类与继承层级的泛型参数。
     *
     * @param target 非空的目标类型声明，可以是具体类或带实参的参数化类型
     */
    ConvertTypeBindings(Type target) {
        bind(target, new HashSet<>());
    }

    /**
     * 解析单个属性类型的变量和容器内的参数。
     *
     * @param type 非空属性类型声明
     * @return 绑定后的目标类型，未确定的部分保留原声明
     */
    Type resolve(Type type) {
        if (type instanceof TypeVariable<?> variable) {
            return variables.getOrDefault(variable, variable);
        }
        if (type instanceof ParameterizedType parameterized) {
            Type[] arguments = parameterized.getActualTypeArguments();
            boolean changed = false;
            for (int index = 0; index < arguments.length; index++) {
                Type argument = arguments[index];
                arguments[index] = resolve(argument);
                changed |= arguments[index] != argument;
            }
            Type owner = parameterized.getOwnerType();
            Type resolvedOwner = owner == null ? null : resolve(owner);
            if (changed || owner != resolvedOwner) {
                return new ResolvedType(parameterized.getRawType(), resolvedOwner, arguments);
            }
        } else if (type instanceof GenericArrayType array) {
            Type original = array.getGenericComponentType();
            Type component = resolve(original);
            if (component instanceof Class<?> typeClass) {
                return Array.newInstance(typeClass, 0).getClass();
            }
            if (component != original) {
                return (GenericArrayType) () -> component;
            }
        } else if (type instanceof WildcardType wildcard) {
            Type[] lower = wildcard.getLowerBounds();
            return resolve(lower.length == 0 ? wildcard.getUpperBounds()[0] : lower[0]);
        }
        return type;
    }

    /**
     * 将声明方的类型变量映射到具体参数，再沿类层级继续解析。
     *
     * @param declaration 当前类型声明，可为空，接口不存在父类时为空
     * @param visited 已遍历的原始类，避免重复遍历共有接口
     */
    private void bind(Type declaration, Set<Class<?>> visited) {
        Class<?> rawType;
        if (declaration instanceof ParameterizedType parameterized
                && parameterized.getRawType() instanceof Class<?> raw) {
            rawType = raw;
            if (parameterized.getOwnerType() instanceof ParameterizedType owner) {
                bind(owner, visited);
            }
            TypeVariable<?>[] parameters = raw.getTypeParameters();
            Type[] arguments = parameterized.getActualTypeArguments();
            for (int index = 0; index < parameters.length; index++) {
                variables.put(parameters[index], resolve(arguments[index]));
            }
        } else if (declaration instanceof Class<?> raw) {
            rawType = raw;
        } else {
            return;
        }
        if (visited.add(rawType)) {
            bind(rawType.getGenericSuperclass(), visited);
            for (Type parent : rawType.getGenericInterfaces()) {
                bind(parent, visited);
            }
        }
    }

    /**
     * 表示已经替换过内部变量的参数化属性类型。
     *
     * @param raw 原始类型
     * @param owner 所属类型，可为空
     * @param arguments 已解析的类型参数
     */
    private record ResolvedType(Type raw, Type owner, Type[] arguments) implements ParameterizedType {
        /**
         * 获取原始类型。
         *
         * @return 泛型声明对应的原始类型
         */
        @Override
        public Type getRawType() {
            return raw;
        }

        /**
         * 获取所属类型。
         *
         * @return 所属类型，顶级类型返回 null
         */
        @Override
        public Type getOwnerType() {
            return owner;
        }

        /**
         * 获取类型参数的独立数组。
         *
         * @return 参数类型列表
         */
        @Override
        public Type[] getActualTypeArguments() {
            return arguments.clone();
        }
    }
}
