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
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.CommandLinePropertySource;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.util.Map;
import java.util.Properties;

/**
 * 先于spring配置加载 所以这个时候配置的手动拿取
 */
@Order(value = ConfigDataEnvironmentPostProcessor.ORDER - 3)
public class Easy4jEnvironmentFirst extends AbstractEasy4jEnvironment {

    public static final String SCA_PROPERTIES_NAME = "easy4j-environment-first";
    private static final String VIRTUAL_THREADS_SOURCE = "easy4j-virtual-threads";

    @Override
    public String getName() {
        return SCA_PROPERTIES_NAME;
    }

    @Override
    public Properties getProperties() {
        return null;
    }

    @Override
    public void handlerEnvironMent(ConfigurableEnvironment environment, SpringApplication application) {
        preLoadApplicationProfile();
        // Let Config Data apply profile activation and imports for this setting.
        if (environment.getPropertySources().get(FIRST_ENV_NAME) instanceof MapPropertySource earlySource) {
            earlySource.getSource().remove(Easy4jThreads.ENABLE_PROPERTY);
        }
        MutablePropertySources startupSources = new MutablePropertySources();
        for (PropertySource<?> source : environment.getPropertySources()) {
            if (source instanceof CommandLinePropertySource<?>
                    || StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME.equals(source.getName())
                    || StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME.equals(source.getName())) {
                startupSources.addLast(source);
            }
        }
        Boolean enabled = ConfigurationPropertySources.createPropertyResolver(startupSources)
                .getProperty(Easy4jThreads.ENABLE_PROPERTY, Boolean.class);
        configureVirtualThreads(environment, enabled);
    }

    private static void configureVirtualThreads(ConfigurableEnvironment environment, Boolean enabled) {
        if (enabled == null) {
            return;
        }
        System.setProperty(Easy4jThreads.ENABLE_PROPERTY, enabled.toString());
        if (enabled) {
            environment.getPropertySources().addFirst(new MapPropertySource(
                    VIRTUAL_THREADS_SOURCE, Map.of("spring.threads.virtual.enabled", true)));
        } else {
            environment.getPropertySources().remove(VIRTUAL_THREADS_SOURCE);
        }
    }

    // Config Data can introduce settings from profile documents and imports after the early pass.
    @Order(ConfigDataEnvironmentPostProcessor.ORDER + 1)
    public static class AfterConfigData implements EnvironmentPostProcessor {
        @Override
        public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
            if (!"true".equals(getInitParameterValue(SysConstant.DISABLED_ENV_INJECT))) {
                configureVirtualThreads(environment, environment.getProperty(Easy4jThreads.ENABLE_PROPERTY, Boolean.class));
            }
        }
    }
}
