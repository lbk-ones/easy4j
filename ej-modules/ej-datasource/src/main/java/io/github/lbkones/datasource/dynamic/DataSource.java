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
package io.github.lbkones.datasource.dynamic;

import java.lang.annotation.*;

/**
 * 动态路由关闭或未配置时忽略本注解，单库应用沿用主库及原有事务传播规则。
 * 开启后通过 Spring 代理调用时切换当前线程的数据源，方法退出后恢复外层路由。
 * 显式库名必须与已注册的目标精确匹配，否则在执行业务前抛出 {@link IllegalStateException}。
 * 使用自动装配的本地事务管理器时，单独使用本注解或声明 REQUIRED 均可复用同库事务，
 * 跨库时挂起外层事务并在目标库独立提交或回滚。没有外层事务时单独使用本注解只切换路由。
 * 跨库时 REQUIRES_NEW 独立执行，SUPPORTS 和 NOT_SUPPORTED 非事务执行。
 * 已有其他库的事务时，MANDATORY、NESTED 和 NEVER 在进入业务方法前抛出事务状态异常。
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface DataSource {
    /**
     * 指定当前调用使用的动态数据源。
     *
     * @return 配置中的数据源标识，默认空字符串表示主库，非空名称不自动去除空格
     */
    String value() default "";
}
