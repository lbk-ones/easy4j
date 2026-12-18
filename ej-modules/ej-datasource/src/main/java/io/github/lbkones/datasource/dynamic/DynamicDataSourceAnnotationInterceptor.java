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
import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;

/**
 * 在事务通知获取连接前按方法或类上的注解切换当前线程的数据源。
 * 每层调用只保存自己的外层路由，方法返回或抛出异常时都恢复原先的标识。
 *
 * @author TaoYu
 * @since 1.2.0
 */
public class DynamicDataSourceAnnotationInterceptor implements MethodInterceptor {

    private final DynamicDataSourceClassResolver dynamicDataSourceClassResolver;

    /**
     * 创建当前切面共享的注解解析器。
     *
     * @param allowedPublicOnly 为真时仅解析公开方法上的数据源配置
     */
    public DynamicDataSourceAnnotationInterceptor(Boolean allowedPublicOnly) {
        dynamicDataSourceClassResolver = new DynamicDataSourceClassResolver(allowedPublicOnly);
    }

    /**
     * 仅在被代理调用期间覆盖路由。已有事务是否挂起由 Spring 的事务传播规则决定。
     *
     * @param invocation 当前方法及后续拦截器链
     * @return 被代理方法的返回值，无返回值时为空
     * @throws Throwable 原样传递事务创建、业务执行及事务结束时的异常
     */
    @Override
    public Object invoke(MethodInvocation invocation) throws Throwable {
        String dsKey = determineDatasourceKey(invocation);
        String previousKey = DataSourceContextHolder.getDataSourceKey();
        DataSourceContextHolder.setDataSourceKey(dsKey);
        try {
            return invocation.proceed();
        } finally {
            /*
             * 内层独立事务结束时 Spring 已恢复外层连接，后续新借的连接也应路由到外层库。
             * 最外层没有自定义标识时移除线程变量，避免在线程池中保留本次调用状态。
             */
            if (DataSourceContextHolder.DEFAULT_KEY.equals(previousKey)) {
                DataSourceContextHolder.clearDataSourceKey();
            } else {
                DataSourceContextHolder.setDataSourceKey(previousKey);
            }
        }
    }

    /**
     * 从被代理方法和目标类型解析路由标识。
     *
     * @param invocation 当前方法调用
     * @return 注解指定的标识，没有匹配配置时返回空字符串
     */
    private String determineDatasourceKey(MethodInvocation invocation) {
        return dynamicDataSourceClassResolver.findKey(invocation.getMethod(), invocation.getThis(), DataSource.class);
    }

}
