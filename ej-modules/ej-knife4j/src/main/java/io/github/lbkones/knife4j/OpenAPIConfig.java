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
package io.github.lbkones.knife4j;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/**
 * 提供接口文档的默认元信息，避免重复编码文档响应或为普通请求创建文档认证会话。
 */
@Configuration
@Import({OpenApiResponseAdvice.class, Knife4jFilterPostProcessor.class})
public class OpenAPIConfig {

    /**
     * 为当前应用创建基础文档，具体接口和分组仍由 Springdoc 扫描。
     *
     * @return 包含默认标题、描述和版本的文档
     */
    @Bean
    public OpenAPI customOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("OpenApiDoc")
                        .description("api 文档")
                        .version("1.0.0"));
    }

}
