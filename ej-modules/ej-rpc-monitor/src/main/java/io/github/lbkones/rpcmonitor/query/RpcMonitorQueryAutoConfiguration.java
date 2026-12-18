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
package io.github.lbkones.rpcmonitor.query;

import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.base.properties.EjSysProperties;
import io.github.lbkones.base.properties.RpcMonitorQueryProperties;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotatedTypeMetadata;

import javax.sql.DataSource;
import java.util.Locale;
import java.util.Set;

/**
 * 装配监控后台的只读查询实现。
 * 查询端使用独立配置的连接，未提供查询地址时使用应用中可唯一选定的数据源。
 */
@AutoConfiguration(after = DataSourceAutoConfiguration.class)
@Conditional(RpcMonitorQueryAutoConfiguration.QueryEnabled.class)
public class RpcMonitorQueryAutoConfiguration {
    private static final Set<String> LEGACY_JDBC_TYPES = Set.of("mysql", "postgresql", "h2");

    /**
     * 按配置建立只读查询实现，同一个项目可提供自定义查询 Bean 替换默认实现。
     *
     * @param environment 提供查询配置及采集默认值的 Spring 环境
     * @param dataSources 显式 URL 缺省时可选的应用数据源
     * @return 可由控制台调用的已配置查询对象
     * @throws IllegalArgumentException 未提供受支持的查询后端类型，或地址不是 JDBC URL
     * @throws IllegalStateException 没有可供查询的数据源
     */
    @Bean
    @ConditionalOnMissingBean(RpcMonitorQuery.class)
    RpcMonitorQuery rpcMonitorQuery(Environment environment, ObjectProvider<DataSource> dataSources) {
        EjSysProperties configuration = Easy4j.getEjSysPropertiesFromEnv(environment);
        RpcMonitorQueryProperties properties = configuration.getRpcMonitor().getQuery();
        properties.applyDefaults(configuration.getRpc().getMonitor());
        properties.validate();
        var settings = properties.getDatasource();
        String type = settings.getType().trim().toLowerCase(Locale.ROOT);
        String url = settings.getUrl();
        if (!SysConstant.RPC_MONITOR_STORAGE_JDBC.equals(type) && !LEGACY_JDBC_TYPES.contains(type)) {
            throw new IllegalArgumentException("不支持的监控查询数据源类型，请使用 JDBC 类型或提供 RpcMonitorQuery 实现");
        }
        /*
         * 旧的数据库名称沿用同一个 JDBC 查询实现，实际方言由 ORM 根据连接识别。
         */
        if (url != null && !url.isBlank() && !url.startsWith("jdbc:")) {
            throw new IllegalArgumentException("监控查询数据源地址必须是 JDBC URL");
        }
        DataSource source = url == null || url.isBlank() ? dataSources.getIfUnique()
                : OrmFactory.getTempDataSource(url, settings.getUsername(), settings.getPassword());
        if (source == null) {
            throw new IllegalStateException("启用监控查询需要查询数据源 URL 或唯一的主数据源");
        }
        return new JdbcRpcMonitorQuery(source, properties);
    }

    /**
     * 评估查询开关。显式配置写入类型或地址时，查询端通过自己的开关启用。
     */
    static class QueryEnabled implements Condition {
        /**
         * 判断是否为当前应用提供监控查询。
         *
         * @param context Spring 条件评估上下文
         * @param metadata 被评估的配置类元数据
         * @return 查询开关启用，或符合随采集总开关启用的条件时返回 {@code true}
         */
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            EjSysProperties configuration = Easy4j.getEjSysPropertiesFromEnv(context.getEnvironment());
            return configuration.getRpcMonitor().getQuery().isQueryEnabled(configuration.getRpc().getMonitor());
        }
    }
}
