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
package io.github.lbkones.common.i18n;

import org.springframework.boot.autoconfigure.AutoConfigureBefore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.context.MessageSourceAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.ReloadableResourceBundleMessageSource;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * 为未引入 Spring MVC 的 Servlet 应用提供框架和业务消息。
 * MVC 应用由 Config 继承同一组工厂方法，保持原有调用入口和容器内的单例语义。
 * 此类的方法签名不能引用 MVC 类型，确保容器在缺少该模块时仍能解析消息源。
 */
@Configuration
@AutoConfigureBefore(MessageSourceAutoConfiguration.class)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnMissingClass("org.springframework.web.servlet.config.annotation.WebMvcConfigurer")
public class ServletMessages {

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
     * @return Servlet 应用与业务层共享的 UTF-8 消息源
     */
    @Bean(name = "messageSource")
    public ReloadableResourceBundleMessageSource messageSource() {
        ReloadableResourceBundleMessageSource source = new ReloadableResourceBundleMessageSource();
        source.setBasenames("classpath:/i18n/sys", "classpath:/i18n/messages");
        source.setDefaultEncoding(StandardCharsets.UTF_8.name());
        source.setDefaultLocale(Locale.SIMPLIFIED_CHINESE);
        return source;
    }
}
