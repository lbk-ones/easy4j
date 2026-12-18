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
package io.github.lbkones.dbaccess.orm.plugin;

import io.github.lbkones.dbaccess.orm.Access;
import io.github.lbkones.dbaccess.orm.RuntimeContext;

import javax.sql.DataSource;

/**
 * ORM 操作拦截器。实例在多线程间共享，单次状态应写入 Access 或 RuntimeContext。
 * 每次语句处理结束调用 afterStatement，分页可能执行统计和取数两条语句。
 * 同一上下文可处理多条语句，释放连接前仅调用一次 finish。
 */
public interface IPlugin {
    /**
     * 返回注册名称，用于配置选择与去重。
     *
     * @return 区分大小写的非空名称
     */
    String getName();

    /**
     * 连接获取前补充调用参数。
     *
     * @param access 本次操作的输入
     */
    default void init(Access<?> access) {
    }

    /**
     * 在打开连接前选择数据源，按顺序采用首个非空结果。
     *
     * @param access 本次操作的输入
     * @return 数据源，返回空表示不改变路由
     */
    default DataSource getDataSource(Access<?> access) {
        return null;
    }

    /**
     * SQL 构建前调整字段和过滤条件。
     *
     * @param context 当前操作的上下文
     */
    default void contextPrepared(RuntimeContext<?> context) {
    }

    /**
     * SQL 已构建、尚未送往 JDBC 时执行检查或设置执行选项。
     *
     * @param context 当前 SQL 上下文
     */
    default void beforeExecute(RuntimeContext<?> context) {
    }

    /**
     * 当前 SQL 成功后读取或修改执行结果。
     *
     * @param context 含结果的上下文
     */
    default void beforeReturn(RuntimeContext<?> context) {
    }

    /**
     * SQL 构造、校验或执行失败时接收原始异常。该回调不能吞掉业务异常。
     *
     * @param context 出错的上下文
     * @param failure 本次操作的异常
     */
    default void onError(RuntimeContext<?> context, Throwable failure) {
    }

    /**
     * 在本条语句的结果处理或异常通知结束后逆序调用，适合记录耗时与结果。
     * 语句构建或前置校验失败时也会收到通知，此时不能依赖上下文中的 SQL 或行数。
     * 上下文属于执行线程，回调应只读且不阻塞，不能持有连接或异步保留上下文。
     *
     * @param context 本次语句使用的上下文，分页或循环更新时可能继续复用
     * @param elapsedNanos 从语句准备到结果处理或异常通知完成的耗时，单位纳秒，不含连接借还
     * @param failure 本条语句的原始异常，成功时为空，后续事务仍可能回滚
     */
    default void afterStatement(RuntimeContext<?> context, long elapsedNanos, Throwable failure) {
    }

    /**
     * 释放插件在本次调用中持有的资源，连接和事务仍由框架管理。
     *
     * @param context 成功或失败的上下文
     */
    default void finish(RuntimeContext<?> context) {
    }
}
