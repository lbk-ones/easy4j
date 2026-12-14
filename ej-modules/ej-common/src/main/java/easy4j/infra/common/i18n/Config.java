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
package easy4j.infra.common.i18n;

import org.springframework.boot.autoconfigure.AutoConfigureBefore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.context.MessageSourceAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.ReloadableResourceBundleMessageSource;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.i18n.LocaleChangeInterceptor;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * 为 Servlet 应用注册框架与业务消息源，并支持通过 lang 请求参数切换语言。
 * 消息源由容器共享，单次请求使用的语言由 MVC 的语言解析器决定。
 *
 * @author bokun.li
 * @date 2023/11/23
 */
@Configuration
@AutoConfigureBefore(MessageSourceAutoConfiguration.class)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class Config {

    /**
     * 使用容器管理的消息源解析框架和业务提示。
     *
     * @return 共享的国际化消息查询入口
     */
    @Bean
    public I18nBean i18nBean() {
        return new I18nBean(messageSource());
    }

    /**
     * 注册供 EasyResult 等静态调用方使用的国际化工具。
     *
     * @return 由容器注入消息查询入口的工具实例
     */
    @Bean
    public I18nUtils i18nUtils() {
        return new I18nUtils();
    }

    /**
     * 优先加载系统码，再查找应用消息。缺少目标语言资源时使用简体中文资源。
     *
     * @return MVC 与业务层共享的 UTF-8 消息源
     */
    @Bean(name = "messageSource")
    public ReloadableResourceBundleMessageSource messageSource() {
        ReloadableResourceBundleMessageSource source = new ReloadableResourceBundleMessageSource();
        source.setBasenames("classpath:/i18n/sys", "classpath:/i18n/messages");
        source.setDefaultEncoding(StandardCharsets.UTF_8.name());
        source.setDefaultLocale(Locale.SIMPLIFIED_CHINESE);
        return source;
    }

    /**
     * 向支持动态切换语言的 MVC 解析器传递 lang，非法参数不应中断业务请求。
     *
     * @return 在当前 Servlet 应用注册语言拦截器的配置
     */
    @Bean
    public WebMvcConfigurer localeInterceptor() {
        return new WebMvcConfigurer() {
            /**
             * 无法解析的参数沿用请求入口选定的语言，避免覆盖有效请求头或默认配置。
             *
             * @param registry 当前 MVC 应用的拦截器注册表
             */
            @Override
            public void addInterceptors(InterceptorRegistry registry) {
                LocaleChangeInterceptor interceptor = new LocaleChangeInterceptor();
                interceptor.setParamName("lang");
                interceptor.setIgnoreInvalidLocale(true);
                registry.addInterceptor(interceptor);
            }
        };
    }
}
