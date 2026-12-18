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
package io.github.lbkones.nacosclient2x;

import io.github.lbkones.pure.core.LogUtil;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.concurrent.NamedThreadFactory;
import io.github.lbkones.pure.text.StrUtil;
import com.alibaba.nacos.api.NacosFactory;
import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.config.listener.Listener;
import com.alibaba.nacos.api.exception.NacosException;
import io.github.lbkones.base.properties.EjSysProperties;
import io.github.lbkones.base.properties.NacosPropetiesParse;
import io.github.lbkones.base.starter.env.PropertySourceConverter;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.configapi.AbstractCcSpi;
import io.github.lbkones.configapi.ConfigChange;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ByteArrayResource;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import org.springframework.core.env.Environment;

/**
 * Nacos 2.x 客户端配置中心实现
 * <br/>
 * 使用原生Nacos 2.x客户端SDK，支持完整的配置管理和监听功能
 * <br/>
 * 只能通过 Easy4j.getProperties("xxx") 或者 SpringUtil.getProperty("xxx")
 * <br/>
 *
 * @author libokun
 */
@Slf4j
public class CcNacosClientV2xSpi extends AbstractCcSpi {

    private ConfigService configService;
    private final Map<String, Properties> configCache = new ConcurrentHashMap<>();
    private final ExecutorService listenerExecutor = Easy4jThreads.newSingleThreadExecutor(
            "nacos-config-listener-", new NamedThreadFactory("nacos-config-listener", true));
    NacosPropetiesParse nacosPropetiesParse;
    /**
     * 返回已经解析的 Data ID 及分组顺序。
     *
     * @return 按声明顺序排列的数据标识
     */
    @Override
    public List<String> getConfigOrder() {
        return nacosPropetiesParse == null ? List.of() : nacosPropetiesParse.getDataIds().stream()
                .map(entry -> entry.getDataId() + SP.AT + entry.getGroup())
                .toList();
    }

    /**
     * 按 Data ID 配置顺序读取客户端的非空快照。
     *
     * @return 以数据标识为键的配置快照
     */
    @Override
    public Map<String, Properties> getConfig() {
        Map<String, Properties> result = new LinkedHashMap<>();
        if (nacosPropetiesParse != null) {
            for (NacosPropetiesParse.NacosDataId entry : nacosPropetiesParse.getDataIds()) {
                String key = entry.getDataId() + SP.AT + entry.getGroup();
                Properties properties = configCache.get(key);
                if (properties != null && !properties.isEmpty()) {
                    result.put(key, properties);
                }
            }
        }
        return result;
    }

    /**
     * 使用当前 Easy4j 环境启动 Nacos 2.x 客户端。
     */
    @Override
    public void start() {
        start(null);
    }

    /**
     * 在指定环境中创建 Nacos 2.x 客户端，并为各 Data ID 一次性读取配置和注册监听。
     *
     * @param environment 本次操作所属的 Spring 环境
     */
    @Override
    public void start(Environment environment) {
        try {
            nacosPropetiesParse = NacosPropetiesParse.forConfigClient(environment);
            String nacosConfigUrl = nacosPropetiesParse.getNacosConfigUrl();
            String nameSpace = nacosPropetiesParse.getNacosConfigNameSpace();
            Properties properties = buildNacosProperties(nacosConfigUrl, nameSpace);
            configService = NacosFactory.createConfigService(properties);
            List<NacosPropetiesParse.NacosDataId> dataIds = nacosPropetiesParse.getDataIds();
            for (NacosPropetiesParse.NacosDataId dataId_ : dataIds) {
                final String dataId = dataId_.getDataId();
                final String group = dataId_.getGroup();
                final String dg = dataId + SP.AT + group;
                // 使用同一个客户端请求获取初始内容并注册监听，避免分两步时遗漏中间更新。
                String content = configService.getConfigAndSignListener(dataId, group, 5000, new Listener() {
                    /**
                     * 更新对应 Data ID 的缓存并通知上游处理配置变化。
                     *
                     * @param configInfo Nacos 返回的配置文本，空内容表示数据项无有效配置
                     */
                    @Override
                    public void receiveConfigInfo(String configInfo) {
                        // 空内容按整份 Data ID 删除处理，上游据此撤回该属性源的键值。
                        Properties props = StrUtil.isBlank(configInfo)
                                ? new Properties() : parseConfig(dataId, configInfo);
                        configCache.put(dg, props);

                        Map<String, Object> res = new HashMap<>();
                        for (Object key : props.keySet()) {
                            Object value = props.get(key);
                            if (value != null) {
                                res.put(String.valueOf(key), String.valueOf(value));
                            }
                        }
                        ConfigChange change = CcNacosClientV2xSpi.this.configChange;
                        if (change != null) {
                            change.change(dg, res);
                        }
                    }

                    /**
                     * 返回该客户端复用的配置回调执行器。
                     *
                     * @return 客户端的单线程监听执行器
                     */
                    @Override
                    public Executor getExecutor() {
                        return listenerExecutor;
                    }

                });
                // 监听较早收到的快照优先保留，避免初次读取较晚返回时覆盖更新。
                configCache.putIfAbsent(dg, StrUtil.isBlank(content)
                        ? new Properties() : parseConfig(dataId, content));
            }
        } catch (NacosException e) {
            log.error("Failed to initialize Nacos 2.x ConfigService", e);
            throw new RuntimeException("Nacos 2.x ConfigService initialization failed", e);
        }
    }

    /**
     * 停止监听执行器，清空缓存并关闭 Nacos 2.x 配置服务。
     */
    @Override
    public void destroy() {
        listenerExecutor.shutdownNow();
        configCache.clear();
        if (configService != null) {
            try {
                configService.shutDown();
            } catch (NacosException ignored) {
            }
            log.info(LogUtil.compact("Nacos 2.x ConfigService shutdown requested"));
        }
    }

    @Override
    public String getName() {
        return "nacos-client-v2x";
    }

    private Properties buildNacosProperties(String serverAddr, String namespace) {
        Properties properties = new Properties();
        properties.put("serverAddr", serverAddr);

        if (StrUtil.isNotBlank(namespace)) {
            properties.put("namespace", namespace);
        }

        String username =nacosPropetiesParse.getNacosConfigUsername();
        String password = nacosPropetiesParse.getNacosConfigPassword();

        if (StrUtil.isNotBlank(username)) {
            properties.put("username", username);
        }
        if (StrUtil.isNotBlank(password)) {
            properties.put("password", password);
        }

        properties.put("connectTimeout", 3000);
        properties.put("readTimeout", 5000);

        return properties;
    }

    private String getServerAddr(EjSysProperties ejSysProperties) {
        String nacosConfigUrl = ejSysProperties.getNacosConfigUrl();
        String nacosUrl = ejSysProperties.getNacosUrl();

        if (StrUtil.isNotBlank(nacosConfigUrl)) {
            return nacosConfigUrl;
        }

        if (StrUtil.isNotBlank(nacosUrl)) {
            return nacosUrl;
        }

        throw new IllegalArgumentException("Nacos server address not configured");
    }

    private Properties parseConfig(String dataId, String content) {
        Properties properties = new Properties();
        String trim = StrUtil.trim(content);

        if (StrUtil.endWith(dataId, SP.PROPERTIES_SUFFIX)) {
            try {
                properties.load(new StringReader(trim));
            } catch (IOException e) {
                log.warn("Failed to parse properties config: {}", dataId, e);
            }
        } else if (StrUtil.endWith(dataId, SP.YAML_SUFFIX) || StrUtil.endWith(dataId, SP.YML_SUFFIX)) {
            YamlPropertySourceLoader yamlPropertySourceLoader = new YamlPropertySourceLoader();
            ByteArrayResource byteArrayResource = new ByteArrayResource(trim.getBytes(StandardCharsets.UTF_8), dataId);
            try {
                List<PropertySource<?>> load = yamlPropertySourceLoader.load(dataId, byteArrayResource);
                PropertySource<?> propertySource = ListTs.get(load, 0);
                properties = PropertySourceConverter.toProperties(propertySource);
            } catch (IOException e) {
                log.warn("Failed to parse yaml config: {}", dataId, e);
            }
        } else {
            properties.put("content", trim);
        }

        return properties;
    }


}
