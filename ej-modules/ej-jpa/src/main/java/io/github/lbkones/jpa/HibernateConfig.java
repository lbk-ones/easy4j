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
package io.github.lbkones.jpa;

import org.hibernate.jpa.boot.spi.IntegratorProvider;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;

import java.util.Collections;
import java.util.Map;


/**
 * 将 Easy4j 的表和字段注释集成器提供给 Spring Boot 的 Hibernate 自动配置。
 *
 * @author bokun.li
 * @date 2025-05
 */
public class HibernateConfig implements HibernatePropertiesCustomizer {
    /**
     * 会话工厂创建前设置集成器提供方，沿用模块共享的无状态实例。
     *
     * @param hibernateProperties Spring Boot 将传递给 Hibernate 的可写配置
     */
    @Override
    public void customize(Map<String, Object> hibernateProperties) {
        hibernateProperties.put("hibernate.integrator_provider",
                (IntegratorProvider) () -> Collections.singletonList(CommentIntegrator.INSTANCE));
    }
}
