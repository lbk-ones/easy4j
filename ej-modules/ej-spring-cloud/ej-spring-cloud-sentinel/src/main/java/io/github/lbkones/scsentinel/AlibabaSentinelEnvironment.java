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
package io.github.lbkones.scsentinel;

import io.github.lbkones.base.properties.NacosPropetiesParse;
import io.github.lbkones.base.starter.env.AbstractEasy4jEnvironment;
import io.github.lbkones.pure.core.LogUtil;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.util.ClassUtils;

import java.util.Properties;

/**
 * 按当前应用的客户端和配置中心开关生成 Sentinel 默认配置。
 * 每轮环境初始化独立绑定，避免刷新时读取其他上下文的连接参数。
 */
public class AlibabaSentinelEnvironment extends AbstractEasy4jEnvironment {

    @Override
    public String getName() {
        return "easy4j-module-sentinel.properties";
    }

    /**
     * 初始化 Web 防护、Feign 降级和可选的规则订阅，关闭配置中心时保留本地规则能力。
     *
     * @return 本轮环境使用的模块属性，无需连接 Nacos 即可生成
     */
    @Override
    public Properties getProperties() {
        Properties properties = new Properties();
        ClassLoader classLoader = getClass().getClassLoader();
        if (ClassUtils.isPresent("io.github.lbkones.scopenfeign.OpenFeignEnvironment", classLoader)) {
            /*
             * 保留既有客户端降级与直连资源保护开关。业务降级仍由 FeignClient 的
             * fallback 或 fallbackFactory 提供。
             */
            properties.setProperty("spring.cloud.openfeign.circuitbreaker.enabled", "true");
            properties.setProperty("feign.sentinel.enabled", "true");
        }
        var settings = getEnvEjSysProperties();
        Boolean configEnabled = settings.getNacosConfigEnable();
        if (configEnabled == null) {
            configEnabled = getEnvProperty(SysConstant.SPRING_CLOUD_NACOS_CONFIG_ENABLED, Boolean.class, true);
        }
        /*
         * 沿用配置中心订阅清单的启用条件。仅注册服务的应用以及未带数据源扩展的应用
         * 不应自动建立额外的 Nacos 连接。
         */
        if (configEnabled && StrUtil.isNotBlank(settings.getDataIds())
                && ClassUtils.isPresent("com.alibaba.csp.sentinel.datasource.nacos.NacosDataSource", classLoader)) {
            var config = NacosPropetiesParse.build(getConfigEnvironment(), false);
            if (StrUtil.isNotBlank(config.getNacosConfigUrl())) {
                configureRuleSource(properties, config, "flow");
                configureRuleSource(properties, config, "degrade");
            }
        }

        properties.setProperty("spring.cloud.sentinel.log.dir", getLogPath() + SP.SLASH + "csp");
        properties.setProperty("spring.cloud.sentinel.http-method-specify", "true");
        if (settings.isSentinelDashboardEnable()) {
            properties.setProperty("spring.cloud.sentinel.transport.port", String.valueOf(settings.getSentinelRuntimePort()));
            setProperties(properties, "spring.cloud.sentinel.transport.dashboard", settings.getSentinelDashboardUrl());
        }
        return properties;
    }

    /**
     * 为流控或降级规则写入独立的数据源。未开启认证时跳过空字段，保证两组规则完整。
     *
     * @param properties 当前应用的模块属性
     * @param config 已解析公共连接与专用连接后的 Nacos 参数
     * @param type 规则类型，限于 flow 或 degrade
     */
    private void configureRuleSource(Properties properties, NacosPropetiesParse config, String type) {
        String prefix = "spring.cloud.sentinel.datasource." + type + "-rule.nacos.";
        properties.setProperty(prefix + "server-addr", config.getNacosConfigUrl());
        properties.setProperty(prefix + "dataId", "sentinel-" + type + "-rules");
        properties.setProperty(prefix + "rule-type", type);
        setProperties(properties, prefix + "groupId", config.getNacosConfigGroup());
        setProperties(properties, prefix + "namespace", config.getNacosConfigNameSpace());
        setProperties(properties, prefix + "username", config.getNacosConfigUsername());
        setProperties(properties, prefix + "password", config.getNacosConfigPassword());
    }

    @Override
    public void handlerEnvironMent(ConfigurableEnvironment environment, SpringApplication application) {
        System.out.println(LogUtil.compact("enable cloud sentinel module"));
    }
}
