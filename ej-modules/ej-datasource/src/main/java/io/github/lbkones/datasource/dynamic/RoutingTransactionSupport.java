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

import org.aopalliance.intercept.MethodInvocation;
import org.jspecify.annotations.Nullable;
import org.springframework.aop.support.AopUtils;
import org.springframework.jdbc.datasource.JdbcTransactionObjectSupport;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionManager;
import org.springframework.transaction.interceptor.DefaultTransactionAttribute;
import org.springframework.transaction.interceptor.TransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.ResourceTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;
import java.util.function.Supplier;

/**
 * 在 JDBC 和 JPA 的本地事务之间共用路由判断与传播规则。
 * 每个应用共用一个实例，连接池信息随当前线程中的事务持有者登记和清理。
 * 具体管理器负责挂起和恢复自身的资源，业务事务仍通过 Spring 事务通知执行。
 */
final class RoutingTransactionSupport {

    /**
     * 使用 Spring 事务管理器自身的挂起机制，以便同时处理事务资源和同步回调。
     */
    interface Manager extends ResourceTransactionManager {

        /**
         * 在切换数据源前挂起外层事务或非事务同步范围。
         *
         * @param active 是否存在由当前管理器开启的本地事务
         * @return 在原路由下恢复资源的操作，由调用线程执行一次
         */
        Runnable suspendOuter(boolean active);
    }

    private final DynamicDataSource routing;
    private final Manager manager;
    private final Supplier<TransactionAttributeSource> transactionAttributes;
    private final TransactionInterceptor requiresNew;

    /**
     * 按当前持有者区分嵌套事务，挂起后内层不会读到外层池的标记。
     *
     * @param holder Spring 为本次事务绑定的连接或实体管理器持有者
     */
    private record RouteKey(Object holder) {
    }

    /**
     * 为仅声明数据源的跨库调用准备独立事务通知，使用 Spring 默认的异常回滚规则。
     *
     * @param routing 当前应用的路由数据源
     * @param manager 当前应用管理 JDBC 或 JPA 资源的本地事务管理器
     * @param transactionAttributes 声明式事务所用的属性源提供者，未开启声明式事务时返回空
     */
    RoutingTransactionSupport(DynamicDataSource routing, Manager manager,
                              Supplier<TransactionAttributeSource> transactionAttributes) {
        this.routing = routing;
        this.manager = manager;
        this.transactionAttributes = transactionAttributes;
        var attribute = new DefaultTransactionAttribute(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.requiresNew = new TransactionInterceptor((TransactionManager) manager, (method, type) -> attribute);
    }

    /**
     * 仅在实际事务开启成功后记录连接池。即使关闭事务同步或其他管理器占用同步范围，
     * 仍可通过当前事务的资源持有者找到实际使用的连接池。
     *
     * @param manager 刚刚开启事务的管理器
     * @param transaction 本次事务对象，用于获取实际的连接持有者
     * @param target 事务开始时选中的目标池
     */
    static void bindTarget(Manager manager, Object transaction, DataSource target) {
        TransactionSynchronizationManager.bindResource(transactionKey(manager, transaction), target);
    }

    /**
     * 在 Spring 释放事务持有者前移除对应池的标记，不影响已挂起的其他事务。
     *
     * @param manager 即将清理已结束事务的管理器
     * @param transaction 原先用于登记目标池的事务对象
     */
    static void unbindTarget(Manager manager, Object transaction) {
        TransactionSynchronizationManager.unbindResourceIfPossible(transactionKey(manager, transaction));
    }

    /**
     * JDBC 和 Hibernate 的事务对象都保留原连接持有者。JPA 允许临时解绑实体管理器，
     * 用原连接定位标记可避免清理时遗漏。未暴露 JDBC 连接的方言沿用管理器自身的资源。
     *
     * @param manager 当前应用的本地事务管理器
     * @param transaction 正在开始或结束的事务对象
     * @return 事务绑定的目标池标识
     */
    private static RouteKey transactionKey(Manager manager, Object transaction) {
        if (transaction instanceof JdbcTransactionObjectSupport jdbc && jdbc.hasConnectionHolder()) {
            return new RouteKey(jdbc.getConnectionHolder());
        }
        return new RouteKey(TransactionSynchronizationManager.getResource(manager.getResourceFactory()));
    }

    /**
     * 在切换线程标识前按目标池和内层事务声明决定是否挂起外层资源。
     * 挂起回调仍使用原路由，同库调用保留原传播规则。
     *
     * @param invocation 当前代理调用，用于解析实际生效的事务声明
     * @param target 路由通知已校验并解析的目标连接池
     * @return 跨库调用的挂起资源，须在恢复原路由后关闭。无外层资源或同库时返回空
     * @throws IllegalTransactionStateException 跨库时无法满足加入事务、保存点或禁止已有事务的要求
     */
    @Nullable
    SuspendedRoute suspendForRoute(MethodInvocation invocation, DataSource target) {
        Object holder = TransactionSynchronizationManager.getResource(routing);
        if (holder == null && manager.getResourceFactory() != routing) {
            holder = TransactionSynchronizationManager.getResource(manager.getResourceFactory());
        }
        Object outer = holder == null ? null : TransactionSynchronizationManager.getResource(new RouteKey(holder));
        if (outer == target) {
            return null;
        }
        if (outer == null) {
            /*
             * SUPPORTS 同步范围、请求绑定的实体管理器和外部手工绑定的连接都可能缓存资源。
             * 即使尚未借连接，也不能把内层首次借出的连接留给外层继续使用。
             */
            boolean bound = holder != null || TransactionSynchronizationManager.isSynchronizationActive();
            return bound && routing.currentTarget() != target ? new SuspendedRoute(false, false) : null;
        }
        var source = transactionAttributes.get();
        var attribute = source == null ? null : source.getTransactionAttribute(
                invocation.getMethod(), AopUtils.getTargetClass(invocation.getThis()));
        if (attribute == null) {
            return new SuspendedRoute(true, true);
        }

        /*
         * 仅挂起外层事务，让原事务通知按原始属性处理目标库，避免改写共享的注解缓存。
         * 此时 REQUIRED 在目标库开启事务，SUPPORTS 不开启事务，显式新事务也只会开启一次。
         * 需要外层连接、保存点或禁止外层事务的调用必须在进入业务之前拒绝。
         */
        return switch (attribute.getPropagationBehavior()) {
            case TransactionDefinition.PROPAGATION_REQUIRED, TransactionDefinition.PROPAGATION_REQUIRES_NEW,
                 TransactionDefinition.PROPAGATION_SUPPORTS, TransactionDefinition.PROPAGATION_NOT_SUPPORTED ->
                    new SuspendedRoute(true, false);
            case TransactionDefinition.PROPAGATION_MANDATORY ->
                    throw new IllegalTransactionStateException("MANDATORY 无法加入其他数据源的事务");
            case TransactionDefinition.PROPAGATION_NESTED ->
                    throw new IllegalTransactionStateException("NESTED 无法在其他数据源的连接上创建保存点");
            case TransactionDefinition.PROPAGATION_NEVER ->
                    throw new IllegalTransactionStateException("NEVER 不允许在已有事务中跨库调用");
            default -> throw new IllegalTransactionStateException(
                    "无法识别跨库调用的事务传播方式 " + attribute.getPropagationBehavior());
        };
    }

    /**
     * 保存一次跨库调用挂起的连接、实体管理器和同步回调，仅由发起调用的线程持有。
     * 拦截器必须先恢复原路由再关闭，确保恢复回调重新借用连接时选中外层库。
     */
    final class SuspendedRoute implements AutoCloseable {

        private final Runnable resume;
        private final boolean startTransaction;

        /**
         * 在外层数据源标识仍有效时挂起事务和同步回调。
         *
         * @param active 当前持有者是否属于已开启的事务
         * @param startTransaction 只标注数据源且有外层事务时为真，需补充独立事务通知
         */
        private SuspendedRoute(boolean active, boolean startTransaction) {
            this.startTransaction = startTransaction;
            this.resume = manager.suspendOuter(active);
        }

        /**
         * 在目标路由执行一次业务调用，声明式事务由后续 Spring 通知处理。
         *
         * @param invocation 当前方法和后续拦截器链
         * @return 被代理方法的返回值，无返回值时为空
         * @throws IllegalTransactionStateException 挂起后仍绑定了外部连接或实体管理器
         * @throws Throwable 业务执行或事务处理失败时保留原异常
         */
        @Nullable
        Object invoke(MethodInvocation invocation) throws Throwable {
            /*
             * 外部代码直接绑定的连接可能没有注册挂起回调，不能复用它，也不能替持有方关闭。
             */
            if (TransactionSynchronizationManager.hasResource(routing)
                    || TransactionSynchronizationManager.hasResource(manager.getResourceFactory())) {
                throw new IllegalTransactionStateException("切换数据源时无法挂起原有的事务资源");
            }
            return startTransaction ? requiresNew.invoke(invocation) : invocation.proceed();
        }

        /**
         * 在原路由下恢复外层连接和同步回调，每次跨库调用由拦截器关闭一次。
         */
        @Override
        public void close() {
            resume.run();
        }
    }
}
