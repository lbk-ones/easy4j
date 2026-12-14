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
package io.github.lbkones.config.httpnacos;

import io.github.lbkones.pure.core.LogUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.crypto.DigestUtil;
import io.github.lbkones.pure.collection.MapUtil;
import easy4j.infra.base.properties.NacosPropetiesParse;
import easy4j.infra.base.starter.env.PropertySourceConverter;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.config.api.AbstractCcSpi;
import io.github.lbkones.config.api.ConfigChange;
import lombok.extern.slf4j.Slf4j;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ByteArrayResource;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import org.springframework.core.env.Environment;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * Nacos HTTP配置中心SPI实现
 * <br/>
 * 通过HTTP接口访问Nacos配置中心，支持Nacos 2.x和3.x版本
 * <br/>
 * 支持认证方式：
 * 1. 用户名密码认证：通过login接口获取accessToken
 * 2. AccessKey/SecretKey签名认证
 * <br/>
 * 只能通过 Easy4j.getProperties("xxx") 或者 SpringUtil.getProperty("xxx")
 * <br/>
 */
@Slf4j
public class CcHttpNacosSpi extends AbstractCcSpi {

    CompatibleNacosHttpClient client;

    NacosPropetiesParse nacosPropetiesParse;


    /**
     * 根据已解析的 Nacos 配置返回 Data ID 的预期装载顺序。
     *
     * @return 按配置顺序排列的 Data ID 和分组标识
     */
    @Override
    public List<String> getConfigOrder() {
        return nacosPropetiesParse == null ? List.of() : nacosPropetiesParse.getDataIds().stream()
                .map(entry -> entry.getDataId() + SP.AT + entry.getGroup())
                .toList();
    }

    @Override
    public Map<String, Properties> getConfig() {
        try {
            Map<String, Properties> m = new HashMap<>();
            List<NacosPropetiesParse.NacosDataId> dataIds = nacosPropetiesParse.getDataIds();
            for (NacosPropetiesParse.NacosDataId dataId : dataIds) {
                String dataId1 = dataId.getDataId();
                String group1 = dataId.getGroup();
                String dg = dataId1 + SP.AT + group1;
                String config = client.getConfig(dataId1, group1);
                Properties properties1 = getProperties(dataId1, config);
                m.put(dg, properties1);
            }
            return m;
        } catch (Exception e) {
            log.error("get config error ->", e);
            return null;
        }
    }

    /**
     * 使用当前 Easy4j 环境启动 HTTP 配置中心客户端。
     */
    @Override
    public void start() {
        start(null);
    }

    /**
     * 从指定环境解析连接参数，创建 HTTP 客户端并注册配置监听。
     *
     * @param environment 本次操作所属的 Spring 环境
     */
    @Override
    public void start(Environment environment) {
        try {
            nacosPropetiesParse = NacosPropetiesParse.forConfigClient(environment);
            String username = nacosPropetiesParse.getNacosConfigUsername();
            String password = nacosPropetiesParse.getNacosConfigPassword();
            String nurl = nacosPropetiesParse.getNacosConfigUrl();
            String nameSpace = nacosPropetiesParse.getNacosConfigNameSpace();
            if (StrUtil.isNotBlank(username) && StrUtil.isNotBlank(password)) {
                System.out.println(LogUtil.compact("Initializing Nacos HTTP client with username/password authentication"));
                client = new CompatibleNacosHttpClient(nurl, nameSpace, username, password);
            } else {
                System.out.println(LogUtil.compact("Initializing Nacos HTTP client without authentication"));
                client = new CompatibleNacosHttpClient(nurl, nameSpace);
            }

            List<NacosPropetiesParse.NacosDataId> dataIds = nacosPropetiesParse.getDataIds();
            for (NacosPropetiesParse.NacosDataId dataId_ : dataIds) {
                String dataId1 = dataId_.getDataId();
                String group1 = dataId_.getGroup();
                client.addListener(dataId1, group1, new CompatibleNacosHttpClient.ConfigListener() {

                    private String lastMd5 = null;

                    @Override
                    public void onConfigChange(String dataId, String group, String configInfo) {
                        String md5 = DigestUtil.md5Hex(configInfo);
                        System.out.println(LogUtil.compact("The value in the configuration center has changed " + dataId + "@" + group) + " last md5 is " + lastMd5 + " current md5 is " + md5);
                        if (StrUtil.isNotBlank(configInfo)) {
                            if (StrUtil.equals(lastMd5, md5)) return;
                            ConfigChange change = CcHttpNacosSpi.this.configChange;
                            Map<@Nullable String, @Nullable Object> res = MapUtil.newHashMap();
                            Properties properties = getProperties(dataId, configInfo);
                            for (Object o : properties.keySet()) {
                                Object o1 = properties.get(o);
                                res.put(String.valueOf(o), String.valueOf(o1));
                            }
                            if (change != null) {
                                change.change(dataId + SP.AT + group, res);
                            }
                            lastMd5 = md5;
                        }

                    }
                });
            }

        } catch (Exception e) {
            log.error("Failed to initialize Nacos HTTP ConfigCenter", e);
            throw new RuntimeException(e);
        }
    }

    private static Properties getProperties(String dataId, String configInfo) {
        Properties properties = new Properties();
        String trim = StrUtil.trim(configInfo);

        if (StrUtil.endWith(dataId, SP.PROPERTIES_SUFFIX)) {
            StringReader stringReader = new StringReader(trim);
            try {
                properties.load(stringReader);

            } catch (IOException ignored) {

            }
        } else if (StrUtil.endWith(dataId, SP.YAML_SUFFIX) || StrUtil.endWith(dataId, SP.YML_SUFFIX)) {
            YamlPropertySourceLoader yamlPropertySourceLoader = new YamlPropertySourceLoader();
            ByteArrayResource byteArrayResource = new ByteArrayResource(trim.getBytes(StandardCharsets.UTF_8));
            try {
                List<PropertySource<?>> load = yamlPropertySourceLoader.load(SP.DOUBLE_DASH, byteArrayResource);
                PropertySource<?> propertySource = ListTs.get(load, 0);
                properties = PropertySourceConverter.toProperties(propertySource);
            } catch (IOException ignored) {
            }
        }
        return properties;
    }

    @Override
    public void destroy() {
        try {
            if (client != null) {
                client.shutdown();
                log.info("Nacos HTTP client shutdown successfully");
            }
        } catch (Exception ignored) {

        }
    }

    @Override
    public String getName() {
        return "nacos-http";
    }

}
