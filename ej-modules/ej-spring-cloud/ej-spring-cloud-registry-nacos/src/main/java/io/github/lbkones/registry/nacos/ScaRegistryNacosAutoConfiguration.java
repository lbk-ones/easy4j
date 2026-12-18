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
package io.github.lbkones.registry.nacos;

import io.github.lbkones.cloud.openfeign.ScaOpenFeignAutoConfiguration;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.web.client.RestClient;

/**
 * 在启用服务发现时装配当前应用的 Nacos 调用器及事件监听器。
 * 调用器随应用关闭，底层 HTTP 连接由 Feign 管理。
 */
@AutoConfiguration(after = ScaOpenFeignAutoConfiguration.class)
@ConditionalOnProperty(value = "spring.cloud.nacos.discovery.enabled", havingValue = "true", matchIfMissing = true)
public class ScaRegistryNacosAutoConfiguration {

    /**
     * 为当前应用建立调用器，避免多个容器共享命名客户端。
     *
     * @param restClient 复用应用 HC5 连接池的 Easy4j 客户端
     * @return 由 Spring 负责销毁的调用器
     */
    @Bean
    public NamingServerInvoker namingServerInvoker(@Qualifier("easy4jRestClient") RestClient restClient) {
        return NamingServerInvoker.createByEnv(restClient);
    }

    /**
     * 监听当前应用的服务注册事件。
     *
     * @return 当前应用的监听器
     */
    @Bean
    public NacosEventListener nacosEventListener() {
        return new NacosEventListener();
    }
}
