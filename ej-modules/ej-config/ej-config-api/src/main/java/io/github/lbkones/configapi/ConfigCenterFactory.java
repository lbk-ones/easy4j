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
package io.github.lbkones.configapi;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.base.starter.env.EnvironmentResource;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.core.env.PropertySource;

import java.util.Map;
import java.util.Set;

public class ConfigCenterFactory {
    private static final String RESOURCE_NAME = "easy4j-config-subscriptions";

    /**
     * 根据当前 Easy4j 环境获取配置订阅中心。
     *
     * @return 当前环境的订阅中心
     */
    public static ConfigCenter get() {
        return get(Easy4j.currentEnvironment());
    }

    /**
     * 根据指定环境获取配置订阅中心，供回调显式指定归属。
     *
     * @param environment 本次操作所属的 Spring 环境
     * @return 所属环境的订阅中心
     */
    public static ConfigCenter get(Environment environment) {
        return center(environment);
    }

    /**
     * 更新指定环境的订阅缓存，删除已失效的键再合并当前配置。
     *
     * @param environment 本次操作所属的 Spring 环境
     * @param removed 候选删除的订阅键集合
     * @param values 待写入的配置键值
     */
    public static void replace(Environment environment, Set<String> removed, Map<String, String> values) {
        center(environment).replace(removed, values);
    }

    /**
     * 在环境中查找或创建唯一的订阅中心，并把清理动作纳入环境资源生命周期。
     *
     * @param environment 本次操作所属的 Spring 环境
     * @return 与环境关联的订阅中心
     */
    private static DefaultConfigCenter center(Environment environment) {
        if (environment instanceof ConfigurableEnvironment configurable) {
            var sources = configurable.getPropertySources();
            synchronized (sources) {
                PropertySource<?> source = sources.get(RESOURCE_NAME);
                if (source != null && source.getSource() instanceof DefaultConfigCenter center) {
                    return center;
                }
                DefaultConfigCenter center = new DefaultConfigCenter(environment);
                // 订阅中心跟随所属环境关闭，共享环境中的应用复用同一个中心。
                EnvironmentResource.install(configurable, new EnvironmentResource<>(RESOURCE_NAME, center,
                        current -> center.close()));
                return center;
            }
        }
        return Standalone.INSTANCE;
    }

    private static final class Standalone {
        private static final DefaultConfigCenter INSTANCE = new DefaultConfigCenter();
    }
}
