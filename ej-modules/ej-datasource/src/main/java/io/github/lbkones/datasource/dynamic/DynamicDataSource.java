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
import io.github.lbkones.pure.text.StrUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.jdbc.datasource.lookup.AbstractRoutingDataSource;
import org.jspecify.annotations.Nullable;

import javax.sql.DataSource;

/**
 * 按当前线程的路由标识严格选择连接池。动态库由本实例持有，随 Spring 容器关闭，
 * 主库由其独立的 Bean 管理，路由不重复释放。事务切换按目标池实例判断。
 */
@Slf4j
public class DynamicDataSource extends AbstractRoutingDataSource implements DisposableBean {

    /**
     * 创建严格匹配的路由数据源，禁止 Spring 将未命中的显式标识回退到主库。
     * 目标池和默认池由装配方在初始化前设置。
     */
    public DynamicDataSource() {
        setLenientFallback(false);
    }

    /**
     * 读取当前线程的标识。严格路由下只有空查找键可以使用 Spring 的默认目标。
     *
     * @return 未指定、空串或主库保留标识返回空，其他名称保持原样精确查找
     */
    @Override
    @Nullable
    protected Object determineCurrentLookupKey() {
        String dataSourceKey = DataSourceContextHolder.getDataSourceKey();
        if (log.isDebugEnabled()) {
            log.debug("当前线程选择数据源 [{}]", dataSourceKey);
        }
        return StrUtil.isEmpty(dataSourceKey) || DataSourceContextHolder.DEFAULT_KEY.equals(dataSourceKey)
                ? null : dataSourceKey;
    }

    /**
     * 在进入业务或挂起事务前，按注解的最终标识校验实际注册的目标池。
     * 配置不完整而跳过的库与未配置的库同样处理，校验不向池借用连接。
     *
     * @param key 已将空串转换为主库保留标识的路由键
     * @return 当前应用已注册的目标连接池
     * @throws IllegalStateException 路由未初始化或目标未注册
     */
    DataSource requireTarget(String key) {
        DataSource target = DataSourceContextHolder.DEFAULT_KEY.equals(key)
                ? getResolvedDefaultDataSource() : getResolvedDataSources().get(key);
        if (target == null) {
            throw new IllegalStateException("未注册数据源 [" + key + "]，请检查 easy4j.dynamic-data-source.datasource 配置");
        }
        return target;
    }

    /**
     * 解析当前线程实际使用的目标池，供本地事务记录连接归属，不额外借用连接。
     *
     * @return 当前路由实际选中的连接池
     * @throws IllegalStateException 路由表尚未初始化或没有可用的目标数据源
     */
    DataSource currentTarget() {
        return determineTargetDataSource();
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
