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

import com.alibaba.druid.pool.DruidDataSource;
import com.zaxxer.hikari.HikariDataSource;
import io.github.lbkones.context.DataSourceContextHolder;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.jdbc.datasource.lookup.AbstractRoutingDataSource;
import org.jspecify.annotations.Nullable;

/**
 * 按当前线程的路由标识选择连接池。动态库由本实例持有，随 Spring 容器关闭，
 * 主库由其独立的 Bean 管理，路由不重复释放。
 */
@Slf4j
public class DynamicDataSource extends AbstractRoutingDataSource implements DisposableBean {

    /**
     * 获取连接时读取当前线程的标识，路由未配置时由父类回退到默认目标。
     *
     * @return 当前路由标识，线程未指定时返回主库保留标识
     */
    @Override
    @Nullable
    protected Object determineCurrentLookupKey() {
        String dataSourceKey = DataSourceContextHolder.getDataSourceKey();
        if (log.isDebugEnabled()) {
            log.debug("【current thread " + Thread.currentThread().getId() + " 】change datasource to：" + dataSourceKey);
        }
        return dataSourceKey;
    }

    /**
     * 容器销毁路由时关闭动态库的连接和后台线程。
     * 这些池由配置类逐个创建，没有独立的 Spring 销毁回调。
     */
    @Override
    public void destroy() {
        for (var target : getResolvedDataSources().values()) {
            if (target instanceof HikariDataSource hikari) {
                hikari.close();
            } else if (target instanceof DruidDataSource druid) {
                druid.close();
            }
        }
    }
}
