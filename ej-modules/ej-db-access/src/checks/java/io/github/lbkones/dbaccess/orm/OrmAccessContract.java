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
package io.github.lbkones.dbaccess.orm;

import io.github.lbkones.dbaccess.orm.conditions.IUpdateBuild;
import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.pure.collection.SetUtil;
import io.github.lbkones.pure.text.StrUtil;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 在 Maven 编译阶段对照两个 ORM 入口的公开操作，检查本次编译生成的接口及继承的方法。
 * 检查器由构建进程单独启动，只读取方法声明，不加载测试框架，不随应用打包。
 */
final class OrmAccessContract {

    /*
     * 按完整类型名对照泛型变量，不能把 List 名称中的某个字母也一并替换。
     * 保留包名中的点和内部类分隔符，支持嵌套参数、通配符、数组及递归上界。
     */
    private static final Pattern TYPE_NAME = Pattern.compile("[\\p{javaJavaIdentifierPart}.]+");
    private static final TypeVariable<?> ENTITY = IDBAccessBase.class.getTypeParameters()[0];

    /**
     * 双向比较方法签名，并在一次构建中列出两个接口分别缺少的操作。
     *
     * @param args 构建入口的命令行参数，无需传入
     * @throws IllegalStateException 两个接口的操作不一致、绑定后的重载冲突或缺少历史兼容入口
     */
    public static void main(String[] args) {
        /*
         * update(IUpdateBuild) 是绑定接口独有的兼容重载，先校验其存在，再只排除这个精确方法。
         */
        var legacyUpdate = ReflectUtil.getPublicMethod(IDBAccessBase.class, "update", IUpdateBuild.class);
        if (legacyUpdate == null || legacyUpdate.getReturnType() != int.class
                || Modifier.isStatic(legacyUpdate.getModifiers())) {
            throw new IllegalStateException("IDBAccessBase 应保留兼容重载 int update(IUpdateBuild)");
        }
        var access = signatures(IDBAccess.class, legacyUpdate);
        var bound = signatures(IDBAccessBase.class, legacyUpdate);
        if (!access.equals(bound)) {
            throw new IllegalStateException("请同步两个 ORM 接口及 DBAccess 的转发方法\n"
                    + "IDBAccessBase 缺少 " + SetUtil.difference(access, bound) + "\n"
                    + "IDBAccess 缺少对应操作 " + SetUtil.difference(bound, access));
        }
    }

    /**
     * 将公开实例方法转换为绑定实体后的签名。保留参数顺序、泛型、可变参数、返回类型和异常声明，
     * 避免擦除后将 List&lt;T&gt; 和 List&lt;Object&gt; 等不同声明视为相同。
     *
     * @param api 要检查的 ORM 入口，包含从公共父接口继承的方法
     * @param legacyUpdate 仅在绑定接口上保留的旧更新重载
     * @return 可直接对照的操作签名
     * @throws IllegalStateException 多个重载省略实体类型后出现相同签名
     */
    private static Set<String> signatures(Class<? extends IDBAccessCommon> api, Method legacyUpdate) {
        Set<String> signatures = SetUtil.newLinkedHashSet();
        for (Method method : ReflectUtil.getPublicMethods(api)) {
            if (Modifier.isStatic(method.getModifiers()) || method.isBridge() || method.equals(legacyUpdate)) {
                continue;
            }

            String signature = signature(method);
            if (!signatures.add(signature)) {
                throw new IllegalStateException(api.getSimpleName() + " 绑定后签名冲突 " + signature);
            }
        }
        return signatures;
    }

    /**
     * 将通用入口显式声明的实体和绑定入口的接口泛型都记作 T，其他方法泛型按声明顺序编号。
     * 旧版动态表接口中未参与任何签名的无界泛型不影响调用，允许继续保留。
     *
     * @param method 要投影为绑定形式的公开实例方法
     * @return 包含泛型上界、参数、返回值和异常声明的可读签名
     * @throws IllegalStateException 显式传入的实体类型比绑定接口多出或缺少泛型约束
     */
    private static String signature(Method method) {
        var parameters = ListTs.asList(method.getGenericParameterTypes());
        Map<String, String> names = MapUtil.newHashMap();
        TypeVariable<?> entity = null;
        if (method.getDeclaringClass() == IDBAccessBase.class) {
            names.put(ENTITY.getName(), "T");
        } else if (method.getDeclaringClass() == IDBAccess.class) {
            /*
             * 只移除一个以方法类型变量为参数的 Class。保留 Class<?>、具体投影类型和后续 Class 参数，
             * 支持实体类型出现在批次大小或可变参数之前。
             */
            for (int i = 0; i < parameters.size(); i++) {
                if (parameters.get(i) instanceof ParameterizedType type && type.getRawType() == Class.class
                        && type.getActualTypeArguments()[0] instanceof TypeVariable<?> variable
                        && variable.getGenericDeclaration().equals(method)) {
                    parameters.remove(i);
                    names.put(variable.getName(), "T");
                    entity = variable;
                    break;
                }
            }
        }
        int index = 0;
        for (var variable : method.getTypeParameters()) {
            if (!variable.equals(entity)) {
                names.put(variable.getName(), "M" + index++);
            }
        }
        /*
         * 先分配所有变量名再读取上界，使相互引用的泛型也能按同一规则对照。
         */
        StringBuilder signature = new StringBuilder();
        for (var variable : method.getTypeParameters()) {
            String bounds = bounds(variable, names);
            if (variable.equals(entity)) {
                String expected = bounds(ENTITY, Map.of(ENTITY.getName(), "T"));
                if (!expected.equals(bounds)) {
                    throw new IllegalStateException("IDBAccess." + method.getName() + " 实体类型上界 " + bounds
                            + " 与 IDBAccessBase 的 " + expected + " 不一致");
                }
            } else if (!bounds.equals(Object.class.getTypeName())) {
                signature.append('<').append(names.get(variable.getName())).append(" extends ")
                        .append(bounds).append("> ");
            }
        }

        String arguments = parameters.stream().map(type -> typeName(type, names)).collect(Collectors.joining(", "));
        if (method.isVarArgs()) {
            arguments = StrUtil.removeSuffix(arguments, "[]") + "...";
        }
        signature.append(typeName(method.getGenericReturnType(), names)).append(' ')
                .append(method.getName()).append('(').append(arguments).append(')');
        if (method.getExceptionTypes().length > 0) {
            signature.append(" throws ").append(Arrays.stream(method.getGenericExceptionTypes())
                    .map(type -> typeName(type, names)).sorted().collect(Collectors.joining(", ")));
        }
        return signature.toString();
    }

    /**
     * 按声明顺序对照交叉上界，第一个上界还决定类型擦除后的签名。
     *
     * @param variable 实体类型或方法级泛型变量
     * @param names 当前声明的泛型名称对照表
     * @return 完整的上界列表，无显式限制时为 Object 类型名
     */
    private static String bounds(TypeVariable<?> variable, Map<String, String> names) {
        return Arrays.stream(variable.getBounds()).map(type -> typeName(type, names))
                .collect(Collectors.joining(" & "));
    }

    /**
     * 在类型表达式中按完整名称替换泛型变量，不重复替换已经规范化的结果。
     *
     * @param type 方法中的参数、返回类型、异常或泛型上界
     * @param names 当前声明中泛型变量到规范名称的映射
     * @return 消除变量命名差异后的类型表达式
     */
    private static String typeName(Type type, Map<String, String> names) {
        return TYPE_NAME.matcher(type.getTypeName()).replaceAll(match ->
                Matcher.quoteReplacement(names.getOrDefault(match.group(), match.group())));
    }
}
