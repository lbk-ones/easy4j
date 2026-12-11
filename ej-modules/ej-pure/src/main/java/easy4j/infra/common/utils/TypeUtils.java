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
package easy4j.infra.common.utils;

import io.github.lbkones.pure.bean.Convert;
import java.lang.reflect.Type;

/**
 * 保留旧包中的泛型类型工具入口，具体解析由 ej-pure 的 Convert 负责。
 */
public class TypeUtils {

    /**
     * 保留旧类的公开无参构造器。
     */
    public TypeUtils() {
    }

    /**
     * 读取参数化映射声明中的键类型和值类型。
     *
     * @param mapType 映射的声明类型，可为空
     * @return 按键、值顺序排列的类型数组，非参数化映射返回 null
     */
    public static Class<?>[] getMapKeyAndValueType(Type mapType) {
        return Convert.getMapKeyAndValueType(mapType);
    }

    /**
     * 读取参数化 Set 声明中的元素类型。
     *
     * @param setType Set 的声明类型，可为空
     * @return 元素类型，非参数化 Set 返回 null
     */
    public static Class<?> getSetType(Type setType) {
        return Convert.getSetType(setType);
    }

    /**
     * 读取参数化集合声明中的元素类型。
     *
     * @param collectionType 集合的声明类型，可为空
     * @return 元素类型，非参数化集合返回 null
     */
    public static Class<?> getCollectionType(Type collectionType) {
        return Convert.getCollectionType(collectionType);
    }

    /**
     * 从具体类或参数化声明中取得原始类。
     *
     * @param type 待解析的反射类型，可为空
     * @return 解析出的类，无法确定时返回 Object.class
     */
    public static Class<?> getClassFromType(Type type) {
        return Convert.getClassFromType(type);
    }
}
