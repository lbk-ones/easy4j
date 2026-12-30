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

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.transaction.autoconfigure.TransactionManagerCustomizers;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 在 Hibernate 使用动态数据源时管理本地 JPA 事务，同时向 JDBC 和 MyBatis 暴露事务连接。
 * 实体管理器由 Spring 按事务或请求绑定，跨库期间挂起，原持有方负责最终释放。
 */
class DynamicJpaTransactionManager extends JpaTransactionManager implements RoutingTransactionSupport.Manager {

    private final DynamicDataSource routing;

    /**
     * 由 Spring 根据应用的实体管理器工厂解析 JPA 方言，绑定与其他持久层相同的数据源。
     *
     * @param routing 当前应用的首选路由数据源
     */
    private DynamicJpaTransactionManager(DynamicDataSource routing) {
        this.routing = routing;
        setDataSource(routing);
    }

    /**
     * 沿用 Spring Boot 的事务管理器定制流程。JPA 相关类型及定制回调留在此类，
     * 避免纯 JDBC 应用反射检查自动配置方法时加载可选的 JPA 实现。
     *
     * @param routing 业务使用的路由数据源
     * @param customizers 当前应用可用的 Spring Boot 定制器
     * @return 由 Spring 继续配置实体管理器工厂的本地事务管理器
     */
    static PlatformTransactionManager create(DynamicDataSource routing,
                                             ObjectProvider<TransactionManagerCustomizers> customizers) {
        var manager = new DynamicJpaTransactionManager(routing);
        customizers.ifAvailable(callbacks -> callbacks.customize(manager));
        return manager;
    }

    /**
     * 实体事务成功开启后记录目标池，标记与 Hibernate 暴露的事务连接一起生效。
     *
     * @param transaction Spring 创建的 JPA 事务对象
     * @param definition 本次事务的隔离级别、超时等属性
     */
    @Override
    protected void doBegin(Object transaction, TransactionDefinition definition) {
        var target = routing.currentTarget();
        super.doBegin(transaction, definition);
        RoutingTransactionSupport.bindTarget(this, transaction, target);
    }

    /**
     * 同时挂起外层实体管理器与 JDBC 连接，防止跨库复用一级缓存。
     *
     * @param active 当前线程是否存在本管理器开启的事务
     * @return 恢复原持久化上下文、连接与同步回调的操作
     */
    @Override
    public Runnable suspendOuter(boolean active) {
        /*
         * 请求绑定的实体管理器可能尚未加入事务，也需要隔离。
         * SUPPORTS 同步范围内由 Spring 注册了同步回调的持有者则交给回调处理。
         */
        Object holder = TransactionSynchronizationManager.getResource(getResourceFactory());
        boolean requestBound = holder instanceof EntityManagerHolder entity && !entity.isSynchronizedWithTransaction();
        Object transaction = active || requestBound ? doGetTransaction() : null;
        var resources = suspend(transaction);
        return () -> resume(transaction, resources);
    }

    /**
     * 先移除事务目标池标记，再由 Spring 清理或归还请求持有的实体管理器。
     *
     * @param transaction 已完成的 JPA 事务
     */
    @Override
    protected void doCleanupAfterCompletion(Object transaction) {
        RoutingTransactionSupport.unbindTarget(this, transaction);
        super.doCleanupAfterCompletion(transaction);
    }
}
