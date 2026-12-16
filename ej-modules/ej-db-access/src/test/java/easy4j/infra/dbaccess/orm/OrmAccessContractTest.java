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
package easy4j.infra.dbaccess.orm;

import easy4j.infra.dbaccess.orm.conditions.IUpdateBuild;
import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.collection.SetUtil;
import io.github.lbkones.pure.text.StrUtil;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.util.Arrays;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 比较通用 ORM 与绑定实体后的公开操作。只读取接口声明，无需启动 Spring 或连接数据库。
 * 增删重载或修改签名时，失败信息指出需要同步的接口和操作。
 */
class OrmAccessContractTest {

    /**
     * 两个方向都要检查，防止只有 Mapper 新增方法时漏报。
     * 旧版 update(IUpdateBuild) 是绑定接口独有的兼容入口，只排除该精确重载。
     */
    @Test
    void accessInterfacesExposeSameOperations() {
        var legacyUpdate = ReflectUtil.getPublicMethod(IDBAccessBase.class, "update", IUpdateBuild.class);
        assertNotNull(legacyUpdate, "IDBAccessBase 应保留兼容重载 update(IUpdateBuild)");
        var access = signatures(IDBAccess.class, legacyUpdate);
        var bound = signatures(IDBAccessBase.class, legacyUpdate);
        assertTrue(access.equals(bound), () ->
                "请同步两个 ORM 接口及 DBAccess 的转发方法\n"
                        + "IDBAccessBase 缺少 " + SetUtil.difference(access, bound) + "\n"
                        + "IDBAccess 缺少对应操作 " + SetUtil.difference(bound, access));
    }

    /**
     * 将公开实例方法转换为绑定实体后的签名。保留参数顺序、泛型、可变参数、返回类型和异常声明，
     * 避免擦除后将 List&lt;T&gt; 和 List&lt;Object&gt; 等不同声明视为相同。
     *
     * @param api 要检查的 ORM 入口，包含从公共父接口继承的方法
     * @param legacyUpdate 仅在绑定接口上保留的旧更新重载
     * @return 可直接对照的操作签名，多个重载绑定后冲突时用例失败
     */
    private Set<String> signatures(Class<?> api, Method legacyUpdate) {
        Set<String> signatures = SetUtil.newLinkedHashSet();
        for (Method method : ReflectUtil.getPublicMethods(api)) {
            if (Modifier.isStatic(method.getModifiers()) || method.isBridge() || method.equals(legacyUpdate)) {
                continue;
            }

            /*
             * 实体类型可能在批次大小或 SQL 可变参数之前。只移除通用入口的一个 Class<T>，
             * 保留 Class<?> 等业务参数，也不改变公共父接口的方法。
             */
            var parameters = ListTs.map(ListTs.asList(method.getGenericParameterTypes()), Type::getTypeName);
            if (method.getDeclaringClass() == IDBAccess.class) {
                parameters.remove("java.lang.Class<T>");
            }
            String arguments = ListTs.join(", ", parameters);
            if (method.isVarArgs()) {
                arguments = StrUtil.removeSuffix(arguments, "[]") + "...";
            }
            String signature = method.getGenericReturnType().getTypeName()
                    + " " + method.getName() + "(" + arguments + ")";
            /*
             * 调用方需要处理的异常也要保持同步，声明顺序不影响调用。
             */
            if (method.getExceptionTypes().length > 0) {
                var exceptions = Arrays.stream(method.getGenericExceptionTypes())
                        .map(Type::getTypeName)
                        .sorted()
                        .toList();
                signature += " throws " + ListTs.join(", ", exceptions);
            }
            assertTrue(signatures.add(signature), api.getSimpleName() + " 绑定后签名冲突 " + signature);
        }
        return signatures;
    }
}
