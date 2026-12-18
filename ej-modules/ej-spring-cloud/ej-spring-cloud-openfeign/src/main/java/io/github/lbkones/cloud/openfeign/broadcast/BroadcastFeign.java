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
package io.github.lbkones.cloud.openfeign.broadcast;

import feign.hc5.ApacheHttp5Client;
import org.apache.hc.client5.http.classic.HttpClient;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 通过 {@code @FeignClient(configuration = BroadcastFeign.class)} 为单个客户端开启广播。
 * 广播线程池随 Feign 子容器关闭，底层 HC5 连接池仍由父容器管理。
 */
@Configuration(proxyBeanMethods = false)
public class BroadcastFeign {

    /**
     * 将发现的实例直接交给 HC5，避免负载均衡器对实例地址二次寻址。
     *
     * @param httpClient 与常规 Feign 和 RestClient 共用的传输客户端
     * @param discoveryClient 当前应用的服务发现入口
     * @return 当前 Feign 子容器独享的广播客户端
     */
    @Bean
    public BroadcastFeignClient feignClient(HttpClient httpClient, DiscoveryClient discoveryClient) {
        return new BroadcastFeignClient(new ApacheHttp5Client(httpClient), discoveryClient);
    }
}
