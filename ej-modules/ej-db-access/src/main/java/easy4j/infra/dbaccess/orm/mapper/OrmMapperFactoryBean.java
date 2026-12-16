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
package easy4j.infra.dbaccess.orm.mapper;

import easy4j.infra.dbaccess.orm.DBAccess;
import easy4j.infra.dbaccess.orm.IDBAccess;
import easy4j.infra.dbaccess.orm.IDBAccessBase;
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

/**
 * 将 Mapper 接口绑定到当前容器的 ORM。每个接口只创建一次代理和方法路由表。
 * 请求使用调用线程上的 Spring 事务，代理不保存连接、参数或查询结果。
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
     * @throws IllegalArgumentException 接口未声明具体实体
     */
    public OrmMapperFactoryBean(Class<?> mapper, IDBAccess access) {
        this.mapper = mapper;
        this.access = access;
        entity = ResolvableType.forClass(mapper).as(IDBAccessBase.class).getGeneric(0).resolve();
        if (entity == null || entity == Object.class) {
            throw new IllegalArgumentException("Mapper 未指定实体 " + mapper.getName());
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
     *
     * @return 由 Spring 作为单例保存的接口代理
     * @throws IllegalArgumentException 自定义方法没有匹配的执行器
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
        return Proxy.newProxyInstance(mapper.getClassLoader(), new Class<?>[]{mapper}, (proxy, method, args) -> {
            if (method.getDeclaringClass() == Object.class) {
                return switch (method.getName()) {
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    default -> "Easy4j Mapper " + mapper.getName();
                };
            }
            return routes.get(method).invoke(proxy, method, args == null ? EMPTY : args);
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
     * @throws IllegalArgumentException 无法解析方法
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
            Class<?> row = many ? result.getGeneric(0).resolve() : result.resolve();
            if (row == null || row == Object.class || row.isPrimitive() || row.isInterface()
                    || Collection.class.isAssignableFrom(row)) {
                throw new IllegalArgumentException("查询返回值应为实体或 List<实体> " + method);
            }
            String sql = query.value();
            return (proxy, ignored, args) -> many ? access.query(sql, row, args) : access.queryOne(sql, row, args);
        }
        throw new IllegalArgumentException("未绑定 Mapper 方法，请使用 default、@OrmQuery 或 OrmMethodResolver " + method);
    }
}
