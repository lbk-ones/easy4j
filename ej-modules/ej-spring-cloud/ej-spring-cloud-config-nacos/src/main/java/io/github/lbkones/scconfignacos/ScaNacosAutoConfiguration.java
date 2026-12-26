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
package io.github.lbkones.scconfignacos;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/**
 * 为启用 SCA 配置中心的应用注册按键订阅和刷新异常处理。
 * 订阅随所属容器关闭而释放。
 */
@Configuration
@Import(NacosRefreshListenerPostProcessor.class)
@ConditionalOnProperty(value = "spring.cloud.nacos.config.enabled", havingValue = "true", matchIfMissing = true)
public class ScaNacosAutoConfiguration {

    /**
     * 保留原有启动器的 Bean 名称和类型，以兼容已有应用的依赖注入。
     *
     * @return 当前容器的启动器，订阅初值由应用初始化器提前准备
     */
    @Bean
    public ScaRunner scaRunner() {
        return new ScaRunner();
    }

}
