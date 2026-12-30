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

import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionDefinition;

/**
 * 管理动态数据源上的本地 JDBC 事务，使用 Spring 的连接持有者标识实际连接池。
 * 每个应用共享一个实例，Spring 负责连接的借还和线程绑定。
 */
class DynamicDataSourceTransactionManager extends DataSourceTransactionManager
        implements RoutingTransactionSupport.Manager {

    private final DynamicDataSource routing;

    /**
     * 使用业务和 MyBatis 会话共用的首选路由数据源。
     *
     * @param routing 当前应用的路由数据源
     */
    DynamicDataSourceTransactionManager(DynamicDataSource routing) {
        super(routing);
        this.routing = routing;
    }

    /**
     * 成功开启 JDBC 事务后记录目标池，加入已有事务或创建保存点时无需重复登记。
     *
     * @param transaction Spring 创建的 JDBC 事务对象
     * @param definition 本次事务的隔离级别、超时等属性
     */
    @Override
    protected void doBegin(Object transaction, TransactionDefinition definition) {
        var target = routing.currentTarget();
        super.doBegin(transaction, definition);
        RoutingTransactionSupport.bindTarget(this, transaction, target);
    }

    /**
     * 仅在有实际事务时挂起 JDBC 事务对象，非事务连接由同步回调释放和恢复。
     *
     * @param active 当前线程是否存在本管理器开启的事务
     * @return 恢复外层连接和同步回调的操作
     */
    @Override
    public Runnable suspendOuter(boolean active) {
        Object transaction = active ? doGetTransaction() : null;
        var resources = suspend(transaction);
        return () -> resume(transaction, resources);
    }

    /**
     * 在释放连接前清理目标池标记，避免在线程中保留已结束的事务。
     *
     * @param transaction 已完成的 JDBC 事务
     */
    @Override
    protected void doCleanupAfterCompletion(Object transaction) {
        RoutingTransactionSupport.unbindTarget(this, transaction);
        super.doCleanupAfterCompletion(transaction);
    }
}
