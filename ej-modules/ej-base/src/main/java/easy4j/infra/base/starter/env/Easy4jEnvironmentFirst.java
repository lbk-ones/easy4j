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
package easy4j.infra.base.starter.env;

import easy4j.infra.common.utils.SysConstant;
import io.github.lbkones.pure.Easy4jThreads;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.util.Map;
import java.util.Properties;

/**
 * 先于spring配置加载 所以这个时候配置得手动拿取
 */
@Order(value = ConfigDataEnvironmentPostProcessor.ORDER - 3)
public class Easy4jEnvironmentFirst extends AbstractEasy4jEnvironment {

    public static final String SCA_PROPERTIES_NAME = "easy4j-module-base-bootstrap";
    private static final String VIRTUAL_THREADS_SOURCE = "easy4j-virtual-threads";

    @Override
    public String getName() {
        return SCA_PROPERTIES_NAME;
    }

    @Override
    public Properties getProperties() {
        return null;
    }

    /**
     * 提前加载本地引导属性，在启用注入时登记启动类注解默认值。
     *
     * @param environment 本次操作所属的 Spring 环境
     * @param application 本轮启动的 Spring 应用实例
     */
    @Override
    public void handlerEnvironMent(ConfigurableEnvironment environment, SpringApplication application) {
        preLoadApplicationProfile();
        if (!isInjectionDisabled(environment)) {
            Easy4j.initExtProperties(environment, application);
        }
    }

    /**
     * 把 Easy4j 虚拟线程开关映射到当前 Spring 环境，关闭时移除派生属性源。
     *
     * @param environment 本次操作所属的 Spring 环境
     * @param enabled 当前 Spring 应用是否启用虚拟线程
     */
    private static void configureVirtualThreads(ConfigurableEnvironment environment, Boolean enabled) {
        if (Boolean.TRUE.equals(enabled)) {
            // 仅映射到当前 Spring 环境，避免影响同 JVM 中其他应用的线程选择。
            environment.getPropertySources().addFirst(new MapPropertySource(
                    VIRTUAL_THREADS_SOURCE, Map.of("spring.threads.virtual.enabled", true)));
        } else {
            environment.getPropertySources().remove(VIRTUAL_THREADS_SOURCE);
        }
    }

    @Order(ConfigDataEnvironmentPostProcessor.ORDER + 1)
    public static class ApplyConfigData implements EnvironmentPostProcessor {
        /**
         * 正式 Config Data 加载后整理派生属性，并将注解默认值移到集合末尾。
         *
         * @param environment 本次操作所属的 Spring 环境
         * @param application 本轮启动的 Spring 应用实例
         */
        @Override
        public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
            finishConfigData(environment);
            var sources = environment.getPropertySources();
            // 正式配置已到位，将注解默认属性移到末尾以保留其兜底优先级。
            var defaults = sources.remove(Easy4j.EJ_SYS_ANNOTATION_PROPERTIES);
            if (defaults != null && !isInjectionDisabled(environment)) {
                sources.addLast(defaults);
            }
        }
    }

    // Config Data can introduce settings from profile documents and imports after the early pass.
    @Order(ConfigDataEnvironmentPostProcessor.ORDER + 3)
    public static class AfterConfigData implements EnvironmentPostProcessor {
        /**
         * 在正式配置与远端配置可用后，将虚拟线程设置应用到当前 Spring 环境。
         *
         * @param environment 本次操作所属的 Spring 环境
         * @param application 本轮启动的 Spring 应用实例
         */
        @Override
        public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
            Boolean enabled = isInjectionDisabled(environment) ? null
                    : environment.getProperty(Easy4jThreads.ENABLE_PROPERTY, Boolean.class);
            configureVirtualThreads(environment, enabled);
        }
    }
}
