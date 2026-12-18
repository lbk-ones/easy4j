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

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 将请求上下文拦截器注册到所有 MVC 路由，使用 Spring 默认的解析路径匹配规则。
 *
 * @author bokun.li
 * @date 2025-05
 */
public class WebMvcFilterConfig implements WebMvcConfigurer {

    @Autowired
    PerRequestInterceptor perRequestInterceptor;

    /**
     * 不限制路径，使上下文在其余业务拦截器执行前建立并在完成后清理。
     *
     * @param registry 当前应用的 MVC 拦截器注册表
     */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(perRequestInterceptor).order(Integer.MIN_VALUE);
    }
}
