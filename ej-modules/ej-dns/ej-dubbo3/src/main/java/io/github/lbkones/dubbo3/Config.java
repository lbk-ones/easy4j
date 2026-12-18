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
package io.github.lbkones.dubbo3;

import io.github.lbkones.common.i18n.I18nBean;
import io.github.lbkones.common.i18n.I18nUtils;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnNotWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.ReloadableResourceBundleMessageSource;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * 为不启动 Servlet 容器的 Dubbo 应用补齐 EasyResult 依赖的消息解析入口。
 * MVC 应用沿用 ej-common 中原有的国际化配置，不额外加载 Web 拦截器。
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnNotWebApplication
public class Config {

    /**
     * 使用框架和应用已有消息文件，缺失语言时回落到中文。
     *
     * @return 供服务端业务异常翻译使用的消息入口
     */
    @Bean
    @ConditionalOnMissingBean
    public I18nBean dubboI18nBean() {
        var source = new ReloadableResourceBundleMessageSource();
        source.setBasenames("classpath:/i18n/sys", "classpath:/i18n/messages");
        source.setDefaultEncoding(StandardCharsets.UTF_8.name());
        source.setDefaultLocale(Locale.SIMPLIFIED_CHINESE);
        return new I18nBean(source);
    }

    /**
     * 通过原有注入入口为无 Web 容器的业务结果绑定消息源。
     *
     * @return 由 Spring 初始化的国际化工具
     */
    @Bean
    @ConditionalOnMissingBean
    public I18nUtils dubboI18nUtils() {
        return new I18nUtils();
    }
}
