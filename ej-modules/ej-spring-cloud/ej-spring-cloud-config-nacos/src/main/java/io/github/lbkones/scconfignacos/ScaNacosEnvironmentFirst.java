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

import io.github.lbkones.pure.core.LogUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.base.properties.EjSysProperties;
import io.github.lbkones.base.properties.NacosPropetiesParse;
import io.github.lbkones.base.starter.env.AbstractEasy4jEnvironment;
import io.github.lbkones.base.starter.env.Easy4jEnvironmentFirst;
import io.github.lbkones.base.starter.env.EnvironmentRefreshPolicy;
import io.github.lbkones.pure.system.SysConstant;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Properties;

/**
 * 在本地引导配置加载后生成 SCA 导入项，启动时输出客户端版本。
 *
 * @see Easy4jEnvironmentFirst
 */
@Slf4j
@Order(value = ConfigDataEnvironmentPostProcessor.ORDER - 2)
public class ScaNacosEnvironmentFirst extends AbstractEasy4jEnvironment {

    public static final String SCA_ENV = "easy4j-module-nacos-config-import";

    @Override
    public String getName() {
        return SCA_ENV;
    }

    /**
     * 根据所属环境生成 Nacos 导入项和连接参数。启动时保持可选导入，刷新时传播加载错误。
     *
     * @return 供 Spring 消费的导入和连接属性；禁用或未启用 SCA 时返回 {@code null}
     */
    @Override
    public Properties getProperties() {
        if (!isSca()) return null;
        if (!getEnvProperty("spring.cloud.nacos.config.enabled", Boolean.class, true)) {
            return null;
        }
        boolean startup = !EnvironmentRefreshPolicy.isRefresh(configEnvironment);
        if (startup) {
            /*
             * 版本文件只用于启动诊断，不让缺少版本信息影响配置加载。
             */
            ClassPathResource resource = new ClassPathResource("nacos-version.txt");
            try (InputStream input = resource.getInputStream()) {
                String version = new String(input.readAllBytes(), StandardCharsets.UTF_8);
                System.out.println(LogUtil.compact("current nacos client " + version));
            } catch (IOException failure) {
                log.debug("无法读取 Nacos 客户端版本", failure);
            }
        }
        Properties properties = new Properties();
        EjSysProperties ejSys = getEnvEjSysProperties();
        NacosPropetiesParse build = NacosPropetiesParse.build(this.getConfigEnvironment(), true);
        List<NacosPropetiesParse.NacosDataId> dataIds = build.getDataIds();
        /*
         * 可选导入会把读取和解析异常降级为缺失文档，导致错误地移除旧值。
         * 刷新时要求加载过程成功，正常删除仍由 Nacos 返回空内容。
         */
        String prefix = startup ? "optional:nacos:" : "nacos:";
        int i = 0;
        for (NacosPropetiesParse.NacosDataId dataId : dataIds) {
            String dataId_ = dataId.getDataId();
            String group = dataId.getGroup();
            if (StrUtil.isNotBlank(group)) {
                dataId_ = dataId_ + "?group=" + group;
            }
            properties.setProperty(SysConstant.SPRING_CONFIG_IMPORT + "[" + i + "]", prefix + dataId_);
            i++;
        }
        setProperties(properties, SysConstant.EASY4J_NACOS_GROUP, build.getNacosGroup());
        setProperties(properties, SysConstant.EASY4J_NACOS_NAMESPACE, build.getNacosNamespace());
        setPropertiesArr(properties, ejSys.getVs(SysConstant.EASY4J_SCA_NACOS_CONFIG_URL), build.getNacosConfigUrl());
        setPropertiesArr(properties, ejSys.getVs(SysConstant.EASY4J_SCA_NACOS_CONFIG_USERNAME), build.getNacosConfigUsername());
        setPropertiesArr(properties, ejSys.getVs(SysConstant.EASY4J_SCA_NACOS_CONFIG_PASSWORD), build.getNacosConfigPassword());
        setPropertiesArr(properties, ejSys.getVs(SysConstant.EASY4J_SCA_NACOS_CONFIG_GOURP), build.getNacosConfigGroup());
        setPropertiesArr(properties, ejSys.getVs(SysConstant.EASY4J_SCA_NACOS_CONFIG_NAMESPACE), build.getNacosConfigNameSpace());
        setPropertiesArr(properties, ejSys.getVs(SysConstant.EASY4J_SCA_FILE_EXTENSION), build.getNacosConfigFileExtension());
        setPropertiesArr(properties, ejSys.getVs(SysConstant.EASY4J_SCA_ENABLE), "true");
        setPropertiesArr(properties, new String[]{"spring.nacos.config.enabled"}, "true");
        return properties;
    }

    /**
     * 仅为首次启动记录导入参数准备结果，热刷新由 SCA 记录配置变更。
     *
     * @param environment 当前启动环境或刷新副本
     * @param application 当前 Spring 应用
     */
    @Override
    public void handlerEnvironMent(ConfigurableEnvironment environment, SpringApplication application) {
        if (!EnvironmentRefreshPolicy.isRefresh(environment)) {
            log.info(LogUtil.compact(SCA_ENV + "已初始化"));
        }
    }
}
