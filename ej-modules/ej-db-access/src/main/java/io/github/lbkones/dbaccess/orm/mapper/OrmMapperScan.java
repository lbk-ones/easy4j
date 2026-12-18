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

import org.springframework.context.annotation.Import;

import java.lang.annotation.*;

/**
 * 在 Spring 配置类上启用 ORM 接口扫描。扫描范围内具体绑定了实体的 IDBAccessBase
 * 子接口会被注册为单例，仍带类型形参的公共父接口不单独注册。
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Import(OrmMapperRegistrar.class)
public @interface OrmMapperScan {
    /**
     * 指定包含 Mapper 的包及其子包。
     *
     * @return 包名列表，两个扫描选项均为空时使用配置类所在包
     */
    String[] value() default {};

    /**
     * 用标记类或 Mapper 接口定位扫描包，方便重构时同步调整。
     *
     * @return 标记类型列表，与显式包名取并集
     */
    Class<?>[] basePackageClasses() default {};

    /**
     * 多数据源应用可以为每组接口选择独立的 ORM 实例。
     *
     * @return IDBAccess Bean 名，留空时按类型及 Primary 规则选择
     */
    String dbAccessRef() default "";
}
