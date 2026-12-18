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
package io.github.lbkones.dubbo3;

import io.github.lbkones.base.starter.env.AbstractEasy4jEnvironment;
import io.github.lbkones.pure.system.SysConstant;
import org.springframework.boot.SpringApplication;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.ConfigurableEnvironment;

import java.util.Properties;

/**
 * 在本地与远端配置加载完成后为 Dubbo 提供当前应用名。
 * 只向当前环境末尾添加默认属性，协议、扫描范围和端口由应用控制。
 */
@Order(14)
public class Dubbo3Environment extends AbstractEasy4jEnvironment {

    /**
     * 标识本处理器注入的低优先级属性。
     *
     * @return Dubbo 模块属性源名称
     */
    @Override
    public String getName() {
        return "easy4j-module-dubbo3";
    }

    /**
     * 使用 Spring 应用名作为 Dubbo 的缺省应用名，允许原生配置覆盖。
     *
     * @return 当前环境可用的缺省属性，未配置应用名时为空
     */
    @Override
    public Properties getProperties() {
        Properties defaults = new Properties();
        setProperties(defaults, "dubbo.application.name", getProperty(SysConstant.SPRING_SERVER_NAME));
        return defaults;
    }

    /**
     * 保留基类的属性优先级，不改写其他配置源。
     *
     * @param environment 当前应用环境
     * @param application 本次启动的应用
     */
    @Override
    public void handlerEnvironMent(ConfigurableEnvironment environment, SpringApplication application) {
    }
}
