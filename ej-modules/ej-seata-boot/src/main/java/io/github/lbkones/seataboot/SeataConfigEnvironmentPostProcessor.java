/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.lbkones.seataboot;

import io.github.lbkones.base.starter.env.EnvironmentRefreshPolicy;
import org.apache.seata.common.Constants;
import org.apache.seata.common.holder.ObjectHolder;
import org.apache.seata.rm.fence.SpringFenceConfig;
import org.apache.seata.saga.engine.StateMachineConfig;
import org.apache.seata.spring.boot.autoconfigure.properties.LogProperties;
import org.apache.seata.spring.boot.autoconfigure.properties.SagaAsyncThreadPoolProperties;
import org.apache.seata.spring.boot.autoconfigure.properties.SeataProperties;
import org.apache.seata.spring.boot.autoconfigure.properties.SeataTccProperties;
import org.apache.seata.spring.boot.autoconfigure.properties.ShutdownProperties;
import org.apache.seata.spring.boot.autoconfigure.properties.ThreadFactoryProperties;
import org.apache.seata.spring.boot.autoconfigure.properties.TransportProperties;
import org.apache.seata.spring.boot.autoconfigure.properties.client.LoadBalanceProperties;
import org.apache.seata.spring.boot.autoconfigure.properties.client.LockProperties;
import org.apache.seata.spring.boot.autoconfigure.properties.client.RmProperties;
import org.apache.seata.spring.boot.autoconfigure.properties.client.ServiceProperties;
import org.apache.seata.spring.boot.autoconfigure.properties.client.TmProperties;
import org.apache.seata.spring.boot.autoconfigure.properties.client.UndoCompressProperties;
import org.apache.seata.spring.boot.autoconfigure.properties.client.UndoProperties;
import org.apache.seata.spring.boot.autoconfigure.properties.config.ConfigApolloProperties;
import org.apache.seata.spring.boot.autoconfigure.properties.config.ConfigConsulProperties;
import org.apache.seata.spring.boot.autoconfigure.properties.config.ConfigCustomProperties;
import org.apache.seata.spring.boot.autoconfigure.properties.config.ConfigEtcd3Properties;
import org.apache.seata.spring.boot.autoconfigure.properties.config.ConfigFileProperties;
import org.apache.seata.spring.boot.autoconfigure.properties.config.ConfigNacosProperties;
import org.apache.seata.spring.boot.autoconfigure.properties.config.ConfigProperties;
import org.apache.seata.spring.boot.autoconfigure.properties.config.ConfigZooKeeperProperties;
import org.apache.seata.spring.boot.autoconfigure.properties.registry.RegistryConsulProperties;
import org.apache.seata.spring.boot.autoconfigure.properties.registry.RegistryCustomProperties;
import org.apache.seata.spring.boot.autoconfigure.properties.registry.RegistryEtcd3Properties;
import org.apache.seata.spring.boot.autoconfigure.properties.registry.RegistryEurekaProperties;
import org.apache.seata.spring.boot.autoconfigure.properties.registry.RegistryMetadataProperties;
import org.apache.seata.spring.boot.autoconfigure.properties.registry.RegistryNacosProperties;
import org.apache.seata.spring.boot.autoconfigure.properties.registry.RegistryNamingServerProperties;
import org.apache.seata.spring.boot.autoconfigure.properties.registry.RegistryProperties;
import org.apache.seata.spring.boot.autoconfigure.properties.registry.RegistryRaftProperties;
import org.apache.seata.spring.boot.autoconfigure.properties.registry.RegistryRedisProperties;
import org.apache.seata.spring.boot.autoconfigure.properties.registry.RegistrySofaProperties;
import org.apache.seata.spring.boot.autoconfigure.properties.registry.RegistryZooKeeperProperties;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.util.ClassUtils;

import static org.apache.seata.spring.boot.autoconfigure.StarterConstants.*;

/**
 * 合并适配 Apache Seata 2.5.0 的 SeataCoreEnvironmentPostProcessor 和
 * SeataClientEnvironmentPostProcessor，改用 Boot 4 接口并保留已有映射。
 * 为显式引入 Cloud 或 Dubbo 事务模块的应用恢复 Seata 2.5 客户端的属性类型登记。
 * Boot 4 已移除旧的环境处理器接口，但 Seata 的上下文初始化器在禁用事务时仍会读配置。
 * 属性类型和启动环境由 Seata 进程级注册表持有，刷新副本不替换启动环境。
 * 客户端和连接的启停仍由其自动配置负责。
 */
public final class SeataConfigEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    /**
     * 在 SeataPropertiesLoader 首次解析注册中心与配置来源之前完成类型登记。
     * 保留上游协议使用的驼峰键和已有扩展映射，不写入业务属性及配置来源默认值。
     * 独立使用适配层时沿用 Seata 原有的环境登记行为。
     *
     * @param environment 当前启动环境，交给 Seata 的原生属性读取器
     * @param application 正在启动的应用，不持有其引用
     */
    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        /*
         * Spring Cloud 在临时环境中重新执行处理器，失败时这份环境可能只加载了部分属性。
         * Seata 必须继续读取运行中的环境。先判断可选依赖，兼容未引入 ej-base 的应用。
         */
        if (ClassUtils.isPresent("io.github.lbkones.base.starter.env.EnvironmentRefreshPolicy",
                getClass().getClassLoader())
                && EnvironmentRefreshPolicy.isRefresh(environment)) {
            return;
        }
        /*
         * 按核心配置及客户端配置共用的前缀常量登记。原注册表是普通 HashMap，
         * 重复准备环境时只补缺失项，不覆盖调用方先行注册的类型。
         */
        synchronized (PROPERTY_BEAN_MAP) {
            PROPERTY_BEAN_MAP.putIfAbsent(CONFIG_PREFIX, ConfigProperties.class);
            PROPERTY_BEAN_MAP.putIfAbsent(CONFIG_FILE_PREFIX, ConfigFileProperties.class);
            PROPERTY_BEAN_MAP.putIfAbsent(REGISTRY_PREFIX, RegistryProperties.class);
            PROPERTY_BEAN_MAP.putIfAbsent(REGISTRY_METADATA_PREFIX, RegistryMetadataProperties.class);
            PROPERTY_BEAN_MAP.putIfAbsent(CONFIG_NACOS_PREFIX, ConfigNacosProperties.class);
            PROPERTY_BEAN_MAP.putIfAbsent(CONFIG_CONSUL_PREFIX, ConfigConsulProperties.class);
            PROPERTY_BEAN_MAP.putIfAbsent(CONFIG_ZK_PREFIX, ConfigZooKeeperProperties.class);
            PROPERTY_BEAN_MAP.putIfAbsent(CONFIG_APOLLO_PREFIX, ConfigApolloProperties.class);
            PROPERTY_BEAN_MAP.putIfAbsent(CONFIG_ETCD3_PREFIX, ConfigEtcd3Properties.class);
            PROPERTY_BEAN_MAP.putIfAbsent(CONFIG_CUSTOM_PREFIX, ConfigCustomProperties.class);
            PROPERTY_BEAN_MAP.putIfAbsent(REGISTRY_CONSUL_PREFIX, RegistryConsulProperties.class);
            PROPERTY_BEAN_MAP.putIfAbsent(REGISTRY_ETCD3_PREFIX, RegistryEtcd3Properties.class);
            PROPERTY_BEAN_MAP.putIfAbsent(REGISTRY_EUREKA_PREFIX, RegistryEurekaProperties.class);
            PROPERTY_BEAN_MAP.putIfAbsent(REGISTRY_NACOS_PREFIX, RegistryNacosProperties.class);
            PROPERTY_BEAN_MAP.putIfAbsent(REGISTRY_NAMINGSERVER_PREFIX, RegistryNamingServerProperties.class);
            PROPERTY_BEAN_MAP.putIfAbsent(REGISTRY_REDIS_PREFIX, RegistryRedisProperties.class);
            PROPERTY_BEAN_MAP.putIfAbsent(REGISTRY_SOFA_PREFIX, RegistrySofaProperties.class);
            PROPERTY_BEAN_MAP.putIfAbsent(REGISTRY_ZK_PREFIX, RegistryZooKeeperProperties.class);
            PROPERTY_BEAN_MAP.putIfAbsent(REGISTRY_CUSTOM_PREFIX, RegistryCustomProperties.class);
            PROPERTY_BEAN_MAP.putIfAbsent(REGISTRY_RAFT_PREFIX, RegistryRaftProperties.class);
            PROPERTY_BEAN_MAP.putIfAbsent(THREAD_FACTORY_PREFIX, ThreadFactoryProperties.class);
            PROPERTY_BEAN_MAP.putIfAbsent(TRANSPORT_PREFIX, TransportProperties.class);
            PROPERTY_BEAN_MAP.putIfAbsent(SHUTDOWN_PREFIX, ShutdownProperties.class);
            PROPERTY_BEAN_MAP.putIfAbsent(LOG_PREFIX, LogProperties.class);
            PROPERTY_BEAN_MAP.putIfAbsent(SEATA_PREFIX, SeataProperties.class);
            PROPERTY_BEAN_MAP.putIfAbsent(CLIENT_RM_PREFIX, RmProperties.class);
            PROPERTY_BEAN_MAP.putIfAbsent(CLIENT_TM_PREFIX, TmProperties.class);
            PROPERTY_BEAN_MAP.putIfAbsent(LOCK_PREFIX, LockProperties.class);
            PROPERTY_BEAN_MAP.putIfAbsent(SERVICE_PREFIX, ServiceProperties.class);
            PROPERTY_BEAN_MAP.putIfAbsent(UNDO_PREFIX, UndoProperties.class);
            PROPERTY_BEAN_MAP.putIfAbsent(COMPRESS_PREFIX, UndoCompressProperties.class);
            PROPERTY_BEAN_MAP.putIfAbsent(LOAD_BALANCE_PREFIX, LoadBalanceProperties.class);
            PROPERTY_BEAN_MAP.putIfAbsent(TCC_FENCE_PREFIX, SpringFenceConfig.class);
            PROPERTY_BEAN_MAP.putIfAbsent(SAGA_STATE_MACHINE_PREFIX, StateMachineConfig.class);
            PROPERTY_BEAN_MAP.putIfAbsent(SAGA_ASYNC_THREAD_POOL_PREFIX, SagaAsyncThreadPoolProperties.class);
            PROPERTY_BEAN_MAP.putIfAbsent(TCC_PREFIX, SeataTccProperties.class);
            ObjectHolder.INSTANCE.setObject(Constants.OBJECT_KEY_SPRING_CONFIGURABLE_ENVIRONMENT, environment);
        }
    }

    /**
     * 沿用 Seata 原环境处理器的优先级，保证后续环境扩展能读取原生配置。
     *
     * @return 最高排序优先级
     */
    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}
