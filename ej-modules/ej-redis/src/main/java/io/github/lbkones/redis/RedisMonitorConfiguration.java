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
package io.github.lbkones.redis;

import io.github.lbkones.base.properties.EjSysProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;

/**
 * 独立装配 Redis 监控。关闭 Redis 连接时仍能采集应用降级缓存的回源。
 */
@Configuration(proxyBeanMethods = false)
public class RedisMonitorConfiguration {
    /**
     * 创建当前应用私有的采样服务，容器负责启动及关闭。
     *
     * @param factories 当前应用配置的 Redis 连接工厂
     * @param properties Easy4j 统一绑定的配置
     * @return 当前应用的缓存和节点采样服务
     */
    @Bean(initMethod = "start", destroyMethod = "close")
    RedisMonitorService redisMonitorService(ObjectProvider<RedisConnectionFactory> factories, EjSysProperties properties) {
        return new RedisMonitorService(factories, properties);
    }
}
