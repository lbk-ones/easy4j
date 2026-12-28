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
package io.github.lbkones.scpurenacos;

import org.jspecify.annotations.NonNull;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.ConfigurableEnvironment;

/**
 * Spring Boot 4 的独立 Nacos 配置入口，保留原有环境处理器接口和执行顺序。
 * 仅此类依赖新版接口，旧版应用使用环境准备事件进入同一加载流程。
 */
@Order(ConfigDataEnvironmentPostProcessor.ORDER + 2)
public class NacosConfigCenterEnvironment extends NacosConfigLoader implements EnvironmentPostProcessor {

    /**
     * 在 Boot 4 完成本地配置加载后，沿用各版本共用的配置解析和订阅规则。
     *
     * @param environment 接收远程属性源的应用环境
     * @param application 供加载器检查启用注解的当前应用
     * @throws RuntimeException 首次加载 Nacos 配置失败
     */
    @Override
    public void postProcessEnvironment(@NonNull ConfigurableEnvironment environment,
                                       @NonNull SpringApplication application) {
        super.postProcessEnvironment(environment, application);
    }

}
