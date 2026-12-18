/*
 * Copyright 2013-present the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package io.github.lbkones.scopenfeign;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

/**
 * 在 Feign 子容器中按客户端标识选择降级工厂，避免多个同类型工厂按类型查找时发生歧义。
 * 本类只通过 Feign 默认配置加载。工厂由父容器创建和管理，子容器仅持有引用。
 */
public class FeignFallbackConfiguration {

    /**
     * 在 Feign 创建客户端前，复用注册器以 contextId 或服务名注册的工厂。
     * 显式声明的客户端工厂优先，未启用通用降级的客户端继续使用框架默认查找规则。
     *
     * @param environment 当前 Feign 子容器的环境，包含客户端标识
     * @return 仅在当前子容器初始化时执行一次的后处理器
     */
    @Bean
    public static BeanFactoryPostProcessor easy4jFeignFallbackBinding(Environment environment) {
        String name = environment.getProperty("spring.cloud.openfeign.client.name");
        return beans -> {
            var parent = beans.getParentBeanFactory();
            /*
             * 父容器的同名对象可能是业务 Bean。先核实类型，并保留子容器自定义工厂，
             * 避免其他服务的降级处理器被错误绑定到当前客户端。
             */
            if (name == null || parent == null || beans.containsLocalBean(name)
                    || beans.getBeanNamesForType(Easy4jOpenFeignFallbackFactory.class, true, false).length > 0
                    || !parent.containsBean(name) || !parent.isTypeMatch(name, Easy4jOpenFeignFallbackFactory.class)) {
                return;
            }
            beans.registerSingleton(name, parent.getBean(name, Easy4jOpenFeignFallbackFactory.class));
        };
    }
}
