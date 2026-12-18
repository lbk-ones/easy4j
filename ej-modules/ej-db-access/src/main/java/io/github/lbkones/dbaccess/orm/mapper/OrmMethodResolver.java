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

import io.github.lbkones.dbaccess.orm.IDBAccess;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;

/**
 * 扩展 Mapper 的自定义抽象方法。Spring 按 Order 顺序尝试各解析器，首个非空处理器生效。
 * 解析仅在创建代理时执行一次，返回的处理器由多线程共享，不能缓存请求参数或连接。
 */
@FunctionalInterface
public interface OrmMethodResolver {
    /**
     * 为应用定义的方法预先绑定执行逻辑。内置 CRUD 和默认方法由代理直接处理。
     *
     * @param mapperType 被扫描的具体接口
     * @param entityType 解析出的实体类型
     * @param method 自定义抽象方法，可能声明在泛型父接口上
     * @param access 该 Mapper 对应的 ORM 实例
     * @return 方法处理器，不能处理时返回空，继续尝试后续扩展
     */
    InvocationHandler resolve(Class<?> mapperType, Class<?> entityType, Method method, IDBAccess access);
}
