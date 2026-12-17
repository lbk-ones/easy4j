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
package io.github.lbkones.cloud.openfeign;

import easy4j.infra.common.utils.json.JacksonUtil;
import feign.RequestInterceptor;
import org.apache.hc.client5.http.classic.HttpClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.web.client.RestTemplate;

import java.util.Collections;
import java.util.ListIterator;

/**
 * 为 Feign 添加透传拦截器，并在同一应用中复用 HC5 客户端提供同步 HTTP 调用。
 * 客户端的连接池由容器管理。
 */
@Configuration
public class ScaOpenFeignAutoConfiguration {

    @Bean
    public RequestInterceptor requestInterceptor(){
        return new OpenFeignRequestInterceptor();
    }

    // 配置 RestTemplate
    // 这里使用一下 openfeign的 hc5
    @Bean
    public RestTemplate restTemplate(HttpClient httpClient) {
        HttpComponentsClientHttpRequestFactory requestFactory = new HttpComponentsClientHttpRequestFactory(httpClient);

        RestTemplate restTemplate = new RestTemplate(requestFactory);
        initJackson(restTemplate); // 保持原有Jackson配置
        restTemplate.setInterceptors(Collections.singletonList(new RestTemplateLoggingRequestInterceptor())); // 保持原有拦截器

        return restTemplate;
    }

    /**
     * 使用 Easy4j 的既有 JSON 映射规则，保留跨版本节点之间的长整型和时间格式。
     *
     * @param restTemplate 只在创建阶段调整转换器顺序的同步客户端
     */
    private static void initJackson(RestTemplate restTemplate) {
        /*
         * Spring 7 默认注册 Jackson 3。请求会选择第一个可写转换器，
         * 因此需要替换原位置，不能将兼容转换器排在默认 JSON 转换器后面。
         */
        var json = new MappingJackson2HttpMessageConverter(JacksonUtil.getMapper());
        ListIterator<HttpMessageConverter<?>> converters = restTemplate.getMessageConverters().listIterator();
        while (converters.hasNext()) {
            var converter = converters.next();
            if (converter instanceof JacksonJsonHttpMessageConverter
                    || converter instanceof MappingJackson2HttpMessageConverter) {
                converters.set(json);
                return;
            }
        }
        converters.add(json);
    }

}
