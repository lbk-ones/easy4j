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
package io.github.lbkones.rpc.integrated.spring;

import io.github.lbkones.base.properties.NacosPropetiesParse;
import io.github.lbkones.base.properties.RpcProperties;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.rpc.config.E4jRpcConfig;
import io.github.lbkones.rpc.integrated.config.AbstractRpcConfig;
import io.github.lbkones.rpc.integrated.config.DefaultRpcConfig;
import io.github.lbkones.rpc.monitor.RpcObserver;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.BeanNameAware;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;
import org.springframework.core.env.Environment;

/**
 * 在 Spring 容器内为 RPC 调用提供当前应用的运行配置。
 * 与容器共享生命周期，按调用读取环境，调用之间不共享可变配置。
 *
 * @since 2.0.1
 */
public class SpringE4jRpcConfig extends AbstractRpcConfig implements ApplicationContextAware, BeanNameAware {

    String beanName;

    ApplicationContext context;

    @Override
    public void setBeanName(String name) {
        beanName = name;
    }

    @Override
    public void setApplicationContext(ApplicationContext applicationContext) throws BeansException {
        context = applicationContext;

    }

    /**
     * 绑定当前 Spring 应用的 RPC 配置，并装配可选观测器。
     * 独立监控模块负责观测器的启动和关闭。
     *
     * @return 本次读取的 RPC 配置
     * @throws BindException 当前 RPC 或注册所需配置无法绑定时抛出
     * @throws IllegalArgumentException 注册类型或地址简写无效时抛出
     */
    @Override
    public E4jRpcConfig getConfig() {
        Environment environment = context.getEnvironment();
        /*
         * URL 调用和服务引用会在请求线程上读取配置。按所属应用的环境绑定所需子项，
         * 避免重复构建完整配置树，并保留配置源更新后下一次读取生效的行为。
         */
        RpcProperties rpc = Easy4j.getRpcPropertiesFromEnv(environment);
        boolean autoDdlDisabled = Easy4j.getDisabledPropertiesFromEnv(environment).getDb().isAutoddl();
        E4jRpcConfig config = new E4jRpcConfigSpring(rpc, autoDdlDisabled, context,
                () -> Easy4j.getDataSourceUrlFromEnv(environment),
                () -> NacosPropetiesParse.forRegistryFromEnv(environment, rpc.getRegistryNacos()));
        config.setObserver(context.getBeanProvider(RpcObserver.class).getIfUnique(() -> RpcObserver.NONE));
        return config;
    }

    @Override
    public String defaultGet(String key) {
        String property1 = context.getEnvironment().getProperty(key);
        if(StrUtil.isBlank(property1)){
            property1 =  DefaultRpcConfig.fileProperties.getProperty(key);
        }
        return property1;
    }
}
