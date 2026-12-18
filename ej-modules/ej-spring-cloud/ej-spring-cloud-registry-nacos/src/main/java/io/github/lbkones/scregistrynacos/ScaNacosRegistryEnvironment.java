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
package io.github.lbkones.scregistrynacos;

import io.github.lbkones.pure.core.LogUtil;
import io.github.lbkones.pure.system.SystemUtil;
import io.github.lbkones.base.properties.EjSysProperties;
import io.github.lbkones.base.properties.NacosPropetiesParse;
import io.github.lbkones.base.starter.env.AbstractEasy4jEnvironment;
import io.github.lbkones.base.starter.env.Easy4jEnvironmentFirst;
import io.github.lbkones.pure.system.SysConstant;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.ConfigurableEnvironment;

import java.util.Properties;

/**
 * 在当前应用的配置处理阶段解析注册中心参数，可与配置订阅独立使用。
 *
 * @see Easy4jEnvironmentFirst
 */
@Slf4j
@Order(value = ConfigDataEnvironmentPostProcessor.ORDER - 1)
public class ScaNacosRegistryEnvironment extends AbstractEasy4jEnvironment {

    public static final String SCA_ENV = "easy4j-module-nacos-registry";

    @Override
    public String getName() {
        return SCA_ENV;
    }

    /**
     * 将当前环境的服务发现配置转换为 Spring Cloud 属性，保留非 Linux 环境的注册开关。
     *
     * @return 注册中心参数，未启用服务发现时返回空值
     */
    @Override
    public Properties getProperties() {
        if (!isSca()) return null;
        if (!getEnvProperty(SysConstant.SPRING_REGISTER_AND_DISCOVERY_NACOS, Boolean.class, true)) {
            System.out.println(LogUtil.compact("skip load nacos discovery first step"));
            return null;
        }
        Properties properties = new Properties();
        EjSysProperties ejSys = getEnvEjSysProperties();

        boolean forceRegister = getEnvProperty(SysConstant.EASY4J_FORCE_REGISTER_TO_REGISTRY, boolean.class);
        if (!SystemUtil.getOsInfo().isLinux() && !forceRegister) {
            System.out.println(LogUtil.compact("It is detected that the current machine is running on the local machine, so it will not be registered to the registry. If registration is required, please change " + SysConstant.EASY4J_FORCE_REGISTER_TO_REGISTRY + " value to true"));
            setProperties(properties, SysConstant.SPRING_REGISTER_TO_NACOS, "false");
        }

        /*
         * 配置中心由独立的环境处理器检查。仅注册或发现服务的应用无需提供配置中心地址和 Data ID。
         */
        NacosPropetiesParse build = NacosPropetiesParse.build(getConfigEnvironment(), false);
        setProperties(properties, SysConstant.EASY4J_NACOS_GROUP, build.getNacosGroup());
        setProperties(properties, SysConstant.EASY4J_NACOS_NAMESPACE, build.getNacosNamespace());
        setPropertiesArr(properties, ejSys.getVs(SysConstant.EASY4J_SCA_NACOS_URL), build.getNacosUrl());
        setPropertiesArr(properties, ejSys.getVs(SysConstant.EASY4J_SCA_NACOS_USERNAME), build.getNacosUsername());
        setPropertiesArr(properties, ejSys.getVs(SysConstant.EASY4J_SCA_NACOS_PASSWORD), build.getNacosPassword());
        setPropertiesArr(properties, ejSys.getVs(SysConstant.EASY4J_SCA_NACOS_DISCOVERY_URL), build.getNacosDiscoveryUrl());
        setPropertiesArr(properties, ejSys.getVs(SysConstant.EASY4J_SCA_NACOS_DISCOVERY_USERNAME),  build.getNacosDiscoveryUsername());
        setPropertiesArr(properties, ejSys.getVs(SysConstant.EASY4J_SCA_NACOS_DISCOVERY_PASSWORD), build.getNacosDiscoveryPassword());
        setPropertiesArr(properties, ejSys.getVs(SysConstant.EASY4J_SCA_NACOS_DISCOVERY_GROUP), build.getNacosDiscoveryGroup());
        setPropertiesArr(properties, ejSys.getVs(SysConstant.EASY4J_SCA_NACOS_DISCOVERY_NAMESPACE), build.getNacosDiscoveryNameSpace());
        setPropertiesArr(properties, ejSys.getVs(SysConstant.EASY4J_SCA_ENABLE), "true");
        return properties;
    }

    @Override
    public void handlerEnvironMent(ConfigurableEnvironment environment, SpringApplication application) {
        log.info(LogUtil.compact(SCA_ENV + "已初始化。。"));

    }
}
