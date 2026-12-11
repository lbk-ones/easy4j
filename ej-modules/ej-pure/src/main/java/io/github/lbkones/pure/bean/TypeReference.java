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

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;

/**
 * 捕获匿名子类声明的泛型目标，例如 new TypeReference&lt;List&lt;Integer&gt;&gt;() {}。
 * 实例只保存不可变的反射声明，可在线程间复用。
 *
 * @param <T> 目标类型
 */
public abstract class TypeReference<T> implements Type {
    private final Type type;

    /**
     * 从子类的泛型父类中读取目标参数，逐层查找到 TypeReference。
     *
     * @throws IllegalArgumentException 子类没有提供可解析的目标类型参数时抛出
     */
    protected TypeReference() {
        Type declaration = getClass().getGenericSuperclass();
        while (declaration instanceof Class<?> typeClass && typeClass != TypeReference.class) {
            declaration = typeClass.getGenericSuperclass();
        }
        if (declaration instanceof ParameterizedType parent) {
            Type resolved = parent.getRawType() == TypeReference.class ? parent.getActualTypeArguments()[0]
                    : new ConvertTypeBindings(parent).resolve(TypeReference.class.getTypeParameters()[0]);
            if (!(resolved instanceof TypeVariable<?>)) {
                type = resolved;
                return;
            }
        }
        throw new IllegalArgumentException("需要声明 TypeReference 的目标类型参数");
    }

    /**
     * 获取捕获的完整泛型声明。
     *
     * @return 类型声明，包含嵌套容器的信息
     */
    public final Type getType() {
        return type;
    }

    /**
     * 获取捕获类型的可读名称。
     *
     * @return 完整的类型名称
     */
    @Override
    public final String getTypeName() {
        return type.getTypeName();
    }
}
