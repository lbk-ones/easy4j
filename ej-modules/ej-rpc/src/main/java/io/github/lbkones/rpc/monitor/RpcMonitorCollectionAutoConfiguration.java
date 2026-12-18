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
package io.github.lbkones.rpc.monitor;

import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.base.properties.RpcCollectionProperties;
import io.github.lbkones.base.properties.RpcProperties;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.text.SP;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.AnyNestedCondition;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.env.Environment;

import javax.sql.DataSource;

/**
 * 在启用 RPC 监控采集的 Spring 应用中装配观测器。
 * Spring 管理后台任务和自定义存储的生命周期。
 */
@AutoConfiguration(after = DataSourceAutoConfiguration.class)
@ConditionalOnProperty(prefix = RpcMonitorCollectionAutoConfiguration.MONITOR_PREFIX,
        name = RpcMonitorCollectionAutoConfiguration.ENABLED, havingValue = SP.TRUE)
public class RpcMonitorCollectionAutoConfiguration {
    /**
     * 监控模块开关与采集开关共用的配置前缀。
     */
    static final String MONITOR_PREFIX = RpcProperties.PREFIX + ".monitor";
    /**
     * 监控模块总开关。
     */
    static final String ENABLED = "enabled";
    /**
     * 仅控制当前实例是否上报指标。
     */
    private static final String COLLECT = "collect";

    private static final Logger LOG = LoggerFactory.getLogger(RpcMonitorCollectionAutoConfiguration.class);

    /**
     * 在创建采集线程前判断存储是否可用。全局禁用时不启动内置 JDBC 写入和清理，
     * 应用自行提供的指标存储仍按原配置采集。
     */
    static class CollectionAllowed extends AnyNestedCondition {
        /**
         * 等待应用自定义的存储定义注册完毕再判断。
         */
        CollectionAllowed() {
            super(ConfigurationPhase.REGISTER_BEAN);
        }

        /**
         * 默认允许框架创建并维护指标表。
         */
        @ConditionalOnProperty(name = SysConstant.DISABLED_DB_AUTO_DDL, havingValue = SP.FALSE, matchIfMissing = true)
        static class AutomaticSchema {
        }

        /**
         * 应用提供独立的指标存储，无需框架建表。
         */
        @ConditionalOnBean(RpcMetricStore.class)
        static class CustomStorage {
        }
    }

    /**
     * 优先装配应用提供的存储，否则使用 JDBC 实现并在启动阶段尝试建表。
     * 内置 JDBC 存储使用独立配置的写入连接，未提供写入地址时使用应用中可唯一选定的数据源。
     * 已提供观测器时直接使用应用的采集策略。
     *
     * @param stores 已注册的自定义存储，可为空
     * @param dataSources 应用提供的数据源，可为空
     * @param environment 提供消费方应用名的 Spring 环境
     * @return 随容器关闭的指标采集器
     * @throws IllegalStateException 存储类型需要自定义实现或 JDBC 数据源缺失
     */
    @Bean(destroyMethod = "close")
    @Conditional(CollectionAllowed.class)
    @ConditionalOnMissingBean(RpcObserver.class)
    @ConditionalOnProperty(prefix = MONITOR_PREFIX, name = COLLECT, matchIfMissing = true, havingValue = SP.TRUE)
    RpcMonitorCollector rpcMonitorCollector(ObjectProvider<RpcMetricStore> stores,
                                            ObjectProvider<DataSource> dataSources, Environment environment) {
        RpcCollectionProperties properties = Easy4j.getEjSysPropertiesFromEnv(environment).getRpc().getMonitor();
        RpcMetricStore store = stores.getIfAvailable();
        if (store == null) {
            var settings = properties.getStorage();
            if (!SysConstant.RPC_MONITOR_STORAGE_JDBC.equalsIgnoreCase(settings.getType())) {
                throw new IllegalStateException("配置的 RPC 指标存储类型需要提供 RpcMetricStore 实现");
            }
            String url = settings.getUrl();
            DataSource source = url == null || url.isBlank() ? dataSources.getIfUnique()
                    : OrmFactory.getTempDataSource(url, settings.getUsername(), settings.getPassword());
            if (source == null) {
                throw new IllegalStateException("启用 RPC 指标写入需要监控 JDBC 地址或唯一的主数据源");
            }
            properties.validate();
            var jdbcStore = new JdbcRpcMetricStore(source, properties);
            /*
             * 控制台在首个采集窗口结束前也可查询空表。建表失败时保留后续批次的重试机会。
             */
            try {
                jdbcStore.initializeSchema();
            } catch (RuntimeException e) {
                LOG.warn("启动时初始化 RPC 监控表失败，将在后续采集时重试", e);
            }
            store = jdbcStore;
        }
        String application = environment.getProperty(SysConstant.SPRING_SERVER_NAME,
                RpcMonitorCollector.DEFAULT_APPLICATION);
        return new RpcMonitorCollector(store, properties, application);
    }
}
