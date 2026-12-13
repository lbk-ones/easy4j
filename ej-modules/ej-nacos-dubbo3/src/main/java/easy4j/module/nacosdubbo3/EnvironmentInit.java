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
package easy4j.module.nacosdubbo3;

import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.pure.text.StrUtil;
import com.alibaba.nacos.api.PropertyKeyConst;
import com.alibaba.nacos.api.config.listener.Listener;
import com.alibaba.nacos.client.config.NacosConfigService;
import easy4j.infra.base.starter.env.AbstractEasy4jEnvironment;
import easy4j.infra.common.utils.DefLog;
import org.springframework.boot.SpringApplication;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertiesPropertySource;

import java.io.IOException;
import java.io.StringReader;
import java.util.Properties;
import java.util.concurrent.Executor;

/**
 * config.app-config-file 当前应用的配置名称、
 * config.config-file 通用配置
 * config.group 组
 * config.namespace 命名空间
 * config.url nacos配置地址
 */
@Order(value = 12)
public class EnvironmentInit extends AbstractEasy4jEnvironment {


    private NacosConfigService nacosConfigService;

    public static final String APP_CONFIG_FILE_NAME = "easy4j-module-nacos-dubbo3";
    public static final String CONFIG_NAME = "nacos-config-file";
    public static final String NACOS_HOST = "nacos-properties";

    @Override
    public String getName() {
        return APP_CONFIG_FILE_NAME;
    }

    /**
     * 加载 Dubbo 启动所需的 Nacos 配置并注册更新监听。
     *
     * @return 供当前环境使用的 Dubbo 启动属性
     */
    @Override
    public Properties getProperties() {
        DefLog logger = getLogger();
        try {
            String appConfigFile = getProperty("config.app-config-file");
            Properties propertiesFromEnv = getPropertiesFromEnv(appConfigFile);
            this.nacosConfigService = new NacosConfigService(propertiesFromEnv);
            String group = propertiesFromEnv.getProperty("group");
            String serverStatus = this.nacosConfigService.getServerStatus();
            String appConfigInfo = nacosConfigService.getConfigAndSignListener(appConfigFile, group, 5000L, new Listener() {
                @Override
                public Executor getExecutor() {
                    return null;
                }

                /**
                 * 在 Dubbo 自定义配置发生变化时更新处理器所属环境。
                 *
                 * @param configInfo Nacos 返回的配置文本，空内容表示数据项无有效配置
                 */
                @Override
                public void receiveConfigInfo(String configInfo) {

                    MutablePropertySources propertySources = getConfigEnvironment().getPropertySources();

                    if (StrUtil.isBlank(configInfo)) {
                        propertySources.remove(APP_CONFIG_FILE_NAME);
                        return;
                    }

                    Properties properties1 = new Properties();
                    StringReader stringReader = new StringReader(configInfo);
                    try {
                        properties1.load(stringReader);
                    } catch (IOException e) {
                        throw new RuntimeException(e);
                    }
                    if (propertySources.contains(APP_CONFIG_FILE_NAME)) {
                        PropertiesPropertySource propertiesPropertySource = new PropertiesPropertySource(APP_CONFIG_FILE_NAME, properties1);
                        propertySources.replace(APP_CONFIG_FILE_NAME, propertiesPropertySource);
                    }
                }
            });

            Properties res = new Properties();
            if (StrUtil.isNotBlank(appConfigInfo)) {

                StringReader stringReader = new StringReader(appConfigInfo);
                try {
                    res.load(stringReader);
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
            } else {
                return null;
            }


            return res;
        } catch (Exception e) {
            //e.printStackTrace();
            logger.info("nacos参数覆盖出现异常" + e.getMessage());
            return null;
        }
    }

    /**
     * 为 Dubbo 的 Nacos 配置客户端组装属性，避免将认证信息混入节点地址。
     *
     * @param configFile 待读取的数据标识
     * @return SDK 所需的地址、认证和超时参数
     */
    public Properties getPropertiesFromEnv(String configFile) {

        String group = getProperty("config.group");
        String nameSpace = getProperty("config.namespace");
        ConnectionString connection = ConnectionString.parse(getProperty("config.url"));
        Properties properties = new Properties();
        properties.put(PropertyKeyConst.SERVER_ADDR, connection.url());
        setProperties(properties, PropertyKeyConst.USERNAME, connection.username());
        setProperties(properties, PropertyKeyConst.PASSWORD, connection.password());
        properties.put(PropertyKeyConst.NAMESPACE, nameSpace);
        properties.put("dataId", configFile);
        properties.put("group", group);
        properties.setProperty("connectTimeout", "10000"); // 连接超时时间
        properties.setProperty("retryTimes", "3"); // 设置重试次数
        properties.setProperty("retryInterval", "1000"); // 设置重试间隔时间，单位：毫秒
        return properties;
    }

    /**
     * 根据所属环境完成 Nacos 与 Dubbo 的额外配置，并监听后续的远端变更。
     *
     * @param environment 本次操作所属的 Spring 环境
     * @param application 本轮启动的 Spring 应用实例
     */
    @Override
    public void handlerEnvironMent(ConfigurableEnvironment environment, SpringApplication application) {
        try {
            DefLog logger = getLogger();
            String configFile = getProperty("config.config-file");
            Properties propertiesFromEnv = getPropertiesFromEnv(configFile);
            String group = propertiesFromEnv.getProperty("group");
            logger.info("开始获取内容----->" + configFile);
            String configInfo = this.nacosConfigService.getConfigAndSignListener(configFile, group, 5000L, new Listener() {
                @Override
                public Executor getExecutor() {
                    return null;
                }

                /**
                 * 接收远端配置更新并将变更应用到该处理器所属的环境。
                 *
                 * @param configInfo Nacos 返回的配置文本，空内容表示数据项无有效配置
                 */
                @Override
                public void receiveConfigInfo(String configInfo) {
                    MutablePropertySources propertySources = getConfigEnvironment().getPropertySources();

                    if (StrUtil.isBlank(configInfo)) {
                        propertySources.remove(CONFIG_NAME);
                        return;
                    }

                    Properties properties1 = new Properties();
                    StringReader stringReader = new StringReader(configInfo);
                    try {
                        properties1.load(stringReader);
                    } catch (IOException e) {
                        throw new RuntimeException(e);
                    }
                    propertySources.replace(CONFIG_NAME, new PropertiesPropertySource(CONFIG_NAME, properties1));
                }
            });
            logger.info(":获取内容成功----->" + configInfo);
            Properties resConfig = new Properties();

            StringReader stringReader = new StringReader(configInfo);
            try {
                resConfig.load(stringReader);
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
            MutablePropertySources propertySources = environment.getPropertySources();
            if (propertySources.contains(APP_CONFIG_FILE_NAME)) {
                propertySources.addAfter(APP_CONFIG_FILE_NAME, new PropertiesPropertySource(CONFIG_NAME, resConfig));
            } else {
                propertySources.addLast(new PropertiesPropertySource(CONFIG_NAME, resConfig));
            }
        } catch (Exception e) {

        }

    }


}
