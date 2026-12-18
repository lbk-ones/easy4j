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
package io.github.lbkones.scopenfeign;

import io.github.lbkones.common.utils.json.JacksonUtil;
import feign.RequestInterceptor;
import org.apache.hc.client5.http.classic.HttpClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.web.client.RestClient;

/**
 * 为 Feign 透传请求头，提供供业务和 Nacos 调用的同步客户端。
 * RestClient 与 Feign 复用容器管理的 HC5 连接池，调用方无需关闭客户端。
 */
@Configuration(proxyBeanMethods = false)
public class ScaOpenFeignAutoConfiguration {

    /**
     * 创建从当前线程复制公共请求头的 Feign 拦截器。
     *
     * @return 可在不同请求之间共享的拦截器
     */
    @Bean
    public RequestInterceptor requestInterceptor() {
        return new OpenFeignRequestInterceptor();
    }

    /**
     * 沿用 Boot 的客户端定制项，只替换传输层和 JSON 转换器。
     *
     * @param httpClient Feign 提供的共享客户端，由容器关闭
     * @param builders 可选的 Boot 构建器，未启用自动配置时使用 Spring 默认值
     * @return 当前应用共享的同步 HTTP 客户端
     */
    @Bean
    public RestClient easy4jRestClient(HttpClient httpClient, ObjectProvider<RestClient.Builder> builders) {
        /*
         * 单独定制 JSON，保留原生字符串、表单和二进制转换器的顺序。
         * 复制应用提供的构建器，避免影响同进程中的其他客户端。
         */
        return builders.getIfAvailable(RestClient::builder).clone()
                .requestFactory(new HttpComponentsClientHttpRequestFactory(httpClient))
                .requestInterceptor(new RestClientLoggingRequestInterceptor())
                .configureMessageConverters(converters ->
                        converters.withJsonConverter(new JacksonJsonHttpMessageConverter(JacksonUtil.getMapper())))
                .build();
    }
}
