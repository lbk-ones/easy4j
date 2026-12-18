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
package io.github.lbkones.base.starter.env;

import io.github.lbkones.pure.core.LogUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.system.SysConstant;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.PropertySource;
import java.util.Properties;

/**
 * debug 日志
 * @since 2.1.5
 */
@Order(value = ConfigDataEnvironmentPostProcessor.ORDER + 3000)
public class Easy4jEnvironmentDebug extends AbstractEasy4jEnvironment{

    @Override
    public String getName() {
        return "easy4j-module-base-debug";
    }

    @Override
    public Properties getProperties() {
        return null;
    }

    /**
     * 启用启动调试时输出属性源名称及可枚举属性数量，避免读取或展示具体值。
     *
     * @param environment 本次操作所属的 Spring 环境
     * @param application 本轮启动的 Spring 应用实例
     */
    @Override
    public void handlerEnvironMent(ConfigurableEnvironment environment, SpringApplication application) {
        if (StrUtil.equals("true", environment.getProperty(SysConstant.EASY4J_ENV_DEBUG))) {
            for (PropertySource<?> source : environment.getPropertySources()) {
                String description = source.getName();
                if (source instanceof EnumerablePropertySource<?> enumerable) {
                    description += " (" + enumerable.getPropertyNames().length + " properties)";
                }
                System.out.println(LogUtil.compact(description));
            }
        }
    }
}
