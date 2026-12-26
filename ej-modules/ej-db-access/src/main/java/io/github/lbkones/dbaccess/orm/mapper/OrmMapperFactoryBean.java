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
package io.github.lbkones.dbaccess.orm.mapper;

import io.github.lbkones.base.diagnostics.StartupFailure;
import io.github.lbkones.dbaccess.jdbc.BoundSql;
import io.github.lbkones.dbaccess.orm.DBAccess;
import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.pure.collection.SetUtil;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.IDBAccessBase;
import io.github.lbkones.dbaccess.orm.runner.LogSql;
import io.github.lbkones.pure.text.StrUtil;
import org.springframework.beans.factory.FactoryBean;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ResolvableType;

import java.lang.invoke.MethodHandles;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.StringJoiner;

/**
 * 将 Mapper 接口绑定到当前容器的 ORM。每个接口只创建一次代理和方法路由表。
 * 请求使用调用线程上的 Spring 事务，SQL 日志归属当前业务接口，代理不保存连接、参数或查询结果。
 */
public final class OrmMapperFactoryBean implements FactoryBean<Object> {
    private static final Object[] EMPTY = {};
    private final Class<?> mapper;
    private final IDBAccess access;
    private final Class<?> entity;
    @Autowired
    private ObjectProvider<OrmMethodResolver> resolvers;

    /**
     * 沿多层泛型父接口解析实体，拒绝未绑定的原始接口。
     *
     * @param mapper 业务接口
     * @param access 注入的 ORM 实例
     * @throws StartupFailure.InvalidArgument 接口未声明具体实体
     */
    public OrmMapperFactoryBean(Class<?> mapper, IDBAccess access) {
        this.mapper = mapper;
        this.access = access;
        entity = ResolvableType.forClass(mapper).as(IDBAccessBase.class).getGeneric(0).resolve();
        if (entity == null || entity == Object.class) {
            throw new StartupFailure.InvalidArgument(
                    "Mapper 接口 " + mapper.getName() + " 未绑定具体的实体类型。",
                    "在接口继承的 IDBAccessBase<T> 或泛型父接口上指定实体类，避免省略类型参数或使用 Object。");
        }
    }

    /**
     * 为自动注入和条件装配提供最终接口。
     *
     * @return 业务 Mapper 接口
     */
    @Override
    public Class<?> getObjectType() {
        return mapper;
    }

    /**
     * 预先校验方法签名。默认方法在代理上执行，其内部调用可继续进入同一代理。
     * 所有业务方法共用当前 Mapper 的日志类别，Object 方法不参与 SQL 日志切换。
     *
     * @return 由 Spring 作为单例保存的接口代理
     * @throws IllegalArgumentException 自定义方法没有匹配的执行器，或注解查询声明不合法
     * @throws IllegalAccessException 默认方法所在模块不允许访问
     */
    @Override
    public Object getObject() throws IllegalAccessException {
        var delegate = new DBAccess<>(access, entity);
        Map<Method, InvocationHandler> routes = new HashMap<>();
        var extensions = resolvers.orderedStream().toList();
        for (Method method : mapper.getMethods()) {
            if (Modifier.isStatic(method.getModifiers())) continue;
            routes.put(method, bind(method, delegate, extensions));
        }
        /*
         * 继承的 CRUD 方法由公共父接口声明，必须按扫描注册的具体业务接口确定日志类别。
         */
        InvocationHandler dispatch = LogSql.forMapper(mapper,
                (proxy, method, args) -> routes.get(method).invoke(proxy, method, args));
        return Proxy.newProxyInstance(mapper.getClassLoader(), new Class<?>[]{mapper}, (proxy, method, args) -> {
            if (method.getDeclaringClass() == Object.class) {
                return switch (method.getName()) {
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    default -> "Easy4j Mapper " + mapper.getName();
                };
            }
            return dispatch.invoke(proxy, method, args == null ? EMPTY : args);
        });
    }

    /**
     * 将基础接口及其父接口的方法交给绑定对象执行。业务默认方法在代理上执行，
     * 业务抽象方法按扩展顺序查找，最后处理原生查询注解。
     *
     * @param method 待绑定的接口方法
     * @param extensions 本次创建代理时按 Spring 顺序解析的扩展
     * @param delegate 已封装具体实体的调用对象
     * @return 可并发复用的执行逻辑
     * @throws IllegalAccessException 未开放默认方法所在的包
     * @throws StartupFailure.InvalidArgument 找不到执行器，或注解查询的返回类型、命名参数不合法
     */
    private InvocationHandler bind(Method method, DBAccess<?> delegate,
                                   List<OrmMethodResolver> extensions) throws IllegalAccessException {
        /*
         * 继承的方法保留原声明接口。只沿 IDBAccessBase 向上查找，避免拦截业务 Mapper 的扩展方法。
         */
        if (method.getDeclaringClass().isAssignableFrom(IDBAccessBase.class)) {
            return (proxy, ignored, args) -> {
                try {
                    return method.invoke(delegate, args);
                } catch (InvocationTargetException error) {
                    throw error.getCause();
                }
            };
        }
        if (method.isDefault()) {
            var declaring = method.getDeclaringClass();
            if (Modifier.isPublic(declaring.getModifiers())) {
                return InvocationHandler::invokeDefault;
            }
            var handle = MethodHandles.privateLookupIn(declaring, MethodHandles.lookup())
                    .unreflectSpecial(method, declaring).asFixedArity();
            return (proxy, ignored, args) -> handle.bindTo(proxy).invokeWithArguments(args);
        }
        for (var resolver : extensions) {
            var handler = resolver.resolve(mapper, entity, method, access);
            if (handler != null) return handler;
        }
        OrmQuery query = method.getAnnotation(OrmQuery.class);
        if (query != null && StrUtil.isNotBlank(query.value())) {
            var result = ResolvableType.forMethodReturnType(method, mapper);
            boolean many = result.resolve() == List.class;
            boolean optional = result.resolve() == Optional.class;
            Class<?> row = many || optional ? result.getGeneric(0).resolve() : result.resolve();
            if (row == null || row == Object.class || row == void.class || row == Void.class || row.isInterface()
                    || row == Optional.class || Collection.class.isAssignableFrom(row)) {
                throw new StartupFailure.InvalidArgument(
                        "Mapper 方法 " + methodLocation(method) + " 的返回类型不受 @OrmQuery 支持。",
                        "将返回类型改为具体的实体类、投影类或标量类型。返回 List<T> 或 Optional<T> 时请指定具体的行类型 T。");
            }
            String sql = query.value();
            String[] names = queryParameterNames(method, sql);
            return (proxy, ignored, args) -> {
                Object[] parameters = args;
                if (names != null) {
                    Map<String, Object> values = MapUtil.newHashMapWithExpectedSize(names.length);
                    for (int i = 0; i < names.length; i++) values.put(names[i], args[i]);
                    parameters = new Object[]{values};
                }
                if (many) return access.query(sql, row, parameters);
                Object value = access.queryOne(sql, row, parameters);
                if (value == null && row.isPrimitive()) {
                    throw new IllegalStateException("查询结果为空，建议使用包装类型或 Optional " + method);
                }
                return optional ? Optional.ofNullable(value) : value;
            };
        }
        throw new StartupFailure.InvalidArgument(
                "Mapper 方法 " + methodLocation(method) + " 没有绑定执行器。",
                "为该方法提供 default 实现，或为查询方法声明非空的 @OrmQuery。自定义执行方式请注册匹配的 OrmMethodResolver Bean。");
    }

    /**
     * 仅在代理绑定失败时定位具体 Mapper 的方法。泛型父接口可由多个 Mapper 继承，
     * 因此使用本次注册的接口名，附上区分重载所需的参数类型，不读取注解内容。
     *
     * @param method 绑定失败的接口方法
     * @return 具体 Mapper 的全名、方法名和形参类型列表
     */
    private String methodLocation(Method method) {
        StringJoiner parameters = new StringJoiner(", ", "(", ")");
        for (Class<?> type : method.getParameterTypes()) {
            parameters.add(type.getSimpleName());
        }
        return mapper.getName() + "." + method.getName() + parameters;
    }

    /**
     * 在创建代理时解析参数名，避免每次查询都读取反射信息。位置参数和单 Map 参数原样转交。
     *
     * @param method 声明查询的 Mapper 方法
     * @param sql 注解声明的固定查询
     * @return 按形参顺序排列的名称，无需重新组织参数时返回 null
     * @throws StartupFailure.InvalidArgument 未保留参数名且没有显式注解，或名称为空、重复
     */
    private String[] queryParameterNames(Method method, String sql) {
        if (!BoundSql.isNamed(sql)) return null;
        var parameters = method.getParameters();
        if (parameters.length == 1 && Map.class.isAssignableFrom(parameters[0].getType())
                && !parameters[0].isAnnotationPresent(OrmParam.class)) return null;
        String[] names = new String[parameters.length];
        var used = SetUtil.<String>newHashSet();
        for (int i = 0; i < parameters.length; i++) {
            var parameter = parameters[i];
            var annotation = parameter.getAnnotation(OrmParam.class);
            if (annotation == null && !parameter.isNamePresent()) {
                throw new StartupFailure.InvalidArgument(
                        "Mapper 方法 " + methodLocation(method) + " 的第 " + (i + 1) + " 个参数缺少命名查询所需的参数名。",
                        "为该参数添加 @OrmParam，或使用 -parameters 重新编译声明该方法的接口。");
            }
            String name = annotation == null ? parameter.getName() : annotation.value();
            /*
             * 形参的绑定名必须唯一，同一占位符仍可在查询中重复使用。
             * 用形参序号定位问题，避免在启动诊断中回显查询或注解值。
             */
            boolean blank = StrUtil.isBlank(name);
            if (blank || !used.add(name)) {
                throw new StartupFailure.InvalidArgument(
                        "Mapper 方法 " + methodLocation(method) + " 的第 " + (i + 1) + " 个参数的绑定名"
                                + (blank ? "为空。" : "与前面的参数重复。"),
                        "为每个形参指定非空且唯一的 @OrmParam 名称，并与 @OrmQuery 中对应的命名占位符保持一致。");
            }
            names[i] = name;
        }
        return names;
    }
}
