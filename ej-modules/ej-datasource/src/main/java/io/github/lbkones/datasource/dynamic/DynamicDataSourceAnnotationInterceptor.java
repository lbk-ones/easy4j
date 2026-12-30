/*
 * Copyright © 2018 organization baomidou
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.lbkones.datasource.dynamic;

import io.github.lbkones.context.DataSourceContextHolder;
import io.github.lbkones.pure.text.StrUtil;
import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;

import java.util.function.Supplier;

/**
 * 在 Spring 事务通知前按方法或类上的注解切换路由。
 * 跨库时交给所属应用的本地事务管理器隔离外层连接，同库保留原传播行为。
 * 拦截器由单个应用共享，每次调用在退出时恢复当前线程原有的路由标识。
 *
 * @author TaoYu
 * @since 1.2.0
 */
public class DynamicDataSourceAnnotationInterceptor implements MethodInterceptor {

    private final DynamicDataSourceClassResolver dynamicDataSourceClassResolver;
    private final Supplier<DynamicDataSource> routingDataSource;
    private final Supplier<RoutingTransactionSupport> transactions;

    /**
     * 保留独立创建拦截器时只切换路由标识的行为。
     *
     * @param allowedPublicOnly 为真时仅解析公开方法上的数据源配置
     */
    public DynamicDataSourceAnnotationInterceptor(Boolean allowedPublicOnly) {
        this(allowedPublicOnly, () -> null, () -> null);
    }

    /**
     * 在创建代理时准备路由解析器，延迟到业务调用时获取所属应用的路由表和事务管理器。
     *
     * @param allowedPublicOnly 为真时仅解析公开方法上的数据源配置
     * @param routingDataSource 当前应用的路由数据源提供者，独立创建拦截器时返回空
     * @param transactions 当前应用的事务路由支持，未集成事务管理时返回空
     */
    DynamicDataSourceAnnotationInterceptor(Boolean allowedPublicOnly,
                                           Supplier<DynamicDataSource> routingDataSource,
                                           Supplier<RoutingTransactionSupport> transactions) {
        this.dynamicDataSourceClassResolver = new DynamicDataSourceClassResolver(allowedPublicOnly);
        this.routingDataSource = routingDataSource;
        this.transactions = transactions;
    }

    /**
     * 在被代理调用期间切换路由。自动装配时先校验目标池，内层退出后恢复外层路由。
     * 跨库时仅声明数据源或使用 REQUIRED 都会独立提交或回滚。
     *
     * @param invocation 当前方法及后续拦截器链
     * @return 被代理方法的返回值，无返回值时为空
     * @throws IllegalStateException 注解指定的目标池未注册
     * @throws Throwable 原样传递事务创建、业务执行及事务结束时的异常
     */
    @Override
    public Object invoke(MethodInvocation invocation) throws Throwable {
        String dsKey = determineDatasourceKey(invocation);
        /*
         * 校验独立于事务传播。即使没有事务、方法没有 SQL 或应用使用其他事务管理器，
         * 也必须在业务产生副作用前拒绝未注册的名称。
         */
        DynamicDataSource routing = routingDataSource.get();
        var target = routing == null ? null : routing.requireTarget(dsKey);
        String previousKey = DataSourceContextHolder.getDataSourceKey();
        /*
         * Spring 挂起和恢复同步回调时也可能借连接。先挂起再切库，退出时先还原标识
         * 再由资源关闭动作恢复外层事务，避免回调借到内层库的连接。
         */
        var support = transactions.get();
        try (var suspended = target != null && support != null ? support.suspendForRoute(invocation, target) : null) {
            DataSourceContextHolder.setDataSourceKey(dsKey);
            try {
                return suspended == null ? invocation.proceed() : suspended.invoke(invocation);
            } finally {
                if (DataSourceContextHolder.DEFAULT_KEY.equals(previousKey)) {
                    DataSourceContextHolder.clearDataSourceKey();
                } else {
                    DataSourceContextHolder.setDataSourceKey(previousKey);
                }
            }
        }
    }

    /**
     * 从被代理方法和目标类型解析路由标识。只转换缺省名称，保留拼写错误供严格路由报错。
     *
     * @param invocation 当前方法调用
     * @return 注解指定的标识，未指定名称时返回主库保留标识
     */
    private String determineDatasourceKey(MethodInvocation invocation) {
        String key = dynamicDataSourceClassResolver.findKey(
                invocation.getMethod(), invocation.getThis(), DataSource.class);
        return StrUtil.isEmpty(key) ? DataSourceContextHolder.DEFAULT_KEY : key;
    }

}
