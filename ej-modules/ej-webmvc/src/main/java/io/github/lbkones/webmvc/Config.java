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
package io.github.lbkones.webmvc;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.webmvc.filter.RequestWrapperFilter;
import org.springframework.boot.autoconfigure.AutoConfigureBefore;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.LocaleResolver;

import java.util.HashMap;
import java.util.Map;

/**
 * 在 Spring Boot 的 MVC 自动配置前注册请求包装过滤器及 MVC 扩展。
 * 过滤器与各扩展的生命周期由当前应用容器管理。
 */
@Configuration(proxyBeanMethods = false)
@AutoConfigureBefore(value = {WebMvcAutoConfiguration.class})
public class Config {

    @Bean
    FilterRegistrationBean<RequestWrapperFilter> requestWrapperFilterFilterRegistrationBean() {
        RequestWrapperFilter requestWrapperFilter = new RequestWrapperFilter();
        FilterRegistrationBean<RequestWrapperFilter> filterFilterRegistrationBean = new FilterRegistrationBean<>();
        filterFilterRegistrationBean.setFilter(requestWrapperFilter);
        filterFilterRegistrationBean.addUrlPatterns("/*");

        // 设置初始化参数
        Map<String, String> initParams = new HashMap<>();

        String property = Easy4j.getProperty(SysConstant.EASY4J_CACHE_CONTENT_LENGTH);

        initParams.put(SysConstant.EASY4J_CACHE_CONTENT_LENGTH, property);
        filterFilterRegistrationBean.setInitParameters(initParams);
        return filterFilterRegistrationBean;
    }


    /**
     * 开启跨域
     *
     * @return
     * @parameters
     * @method Config#webMvcCorsConfig
     * @author bokun.li
     * @date 2025-06-08 17:56:37
     */
    @Bean
    public WebMvcCorsConfig webMvcCorsConfig() {
        return new WebMvcCorsConfig();
    }

    /**
     * 移除请求结果受xml的影响
     *
     * @return
     * @parameters
     * @method Config#webMvcConvertConfig
     * @author bokun.li
     * @date 2025-06-08 17:56:14
     */
    @Bean
    public WebMvcConvertConfig webMvcConvertConfig() {
        return new WebMvcConvertConfig();
    }

    /**
     * mvc 拦截器
     *
     * @author bokun.li
     * @date 2025-06-08 17:54:55
     */
    @Bean
    public PerRequestInterceptor perRequestInterceptor() {
        return new PerRequestInterceptor();
    }

    /**
     * 响应拦截器
     * @return
     */
    @Bean
    public CommonResponseBodyAdvice commonResponseBodyAdvice() {
        return new CommonResponseBodyAdvice();
    }

    /**
     *请求拦截器
     *
     * @author bokun.li
     * @date 2025-06-08 17:54:55
     */
    @Bean
    public CommonRequestBodyAdvice commonRequestBodyAdvice() {
        return new CommonRequestBodyAdvice();
    }

    /**
     * mvc 拦截器  配置
     *
     * @author bokun.li
     * @date 2025-06-08 17:54:55
     */
    @Bean
    public WebMvcFilterConfig webMvcFilterConfig() {
        return new WebMvcFilterConfig();
    }

    @Bean
    public GlobalExceptionHandler globalExceptionHandler() {
        return new GlobalExceptionHandler();
    }

    /**
     * 默认解析器 其中locale表示默认语言
     */
    @Bean("localeResolver")
    public LocaleResolver localeResolver() {
        return new EasyLocaleResolver();
    }


}
