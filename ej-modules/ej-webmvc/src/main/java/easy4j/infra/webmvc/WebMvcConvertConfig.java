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
package easy4j.infra.webmvc;


import easy4j.infra.common.utils.json.JacksonUtil;
import org.springframework.http.converter.HttpMessageConverters;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.http.converter.xml.JacksonXmlHttpMessageConverter;
import org.springframework.http.converter.xml.MappingJackson2XmlHttpMessageConverter;
import org.springframework.util.ClassUtils;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 在 Spring MVC 默认转换器的基础上保留 Easy4j 的 JSON 报文格式。
 * 转换器由当前 Servlet 容器管理，不修改其他应用或客户端使用的映射器。
 *
 * @author bokun.li
 * @date 2025-05
 */
public class WebMvcConvertConfig implements WebMvcConfigurer {

    /**
     * 在默认列表构建后调整 JSON 优先级，并移除会影响内容协商的 Jackson XML 转换器。
     * Spring Boot Admin 服务端仍使用自己的 JSON 配置。
     *
     * @param builder 当前应用的服务端消息转换器构建器
     */
    @Override
    public void configureMessageConverters(HttpMessageConverters.ServerBuilder builder) {
        boolean adminServer = ClassUtils.isPresent(
                "de.codecentric.boot.admin.server.config.AdminServerAutoConfiguration", getClass().getClassLoader());
        /*
         * Spring 7 在旧版列表回调写入元素后会跳过整个默认构建流程。推迟到构建完成后再调整，
         * 使二进制、纯文本、表单和 Springdoc YAML 仍由对应的原生转换器处理。
         */
        builder.configureMessageConvertersList(converters -> {
            converters.removeIf(converter -> converter instanceof MappingJackson2XmlHttpMessageConverter
                    || converter instanceof JacksonXmlHttpMessageConverter);
            if (!adminServer) {
                /*
                 * 保持 JSON 优先于通用字符串转换器，避免根字符串丢失引号。
                 * 复用公共映射器，保留大整数、日期、文本字节数组和空值的原有约定。
                 */
                converters.removeIf(MappingJackson2HttpMessageConverter.class::isInstance);
                converters.add(0, new MappingJackson2HttpMessageConverter(JacksonUtil.getMapper2()));
            }
        });
    }
}
