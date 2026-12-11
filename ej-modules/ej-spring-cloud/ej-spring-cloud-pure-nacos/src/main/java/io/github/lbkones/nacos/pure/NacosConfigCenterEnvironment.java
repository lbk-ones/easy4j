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
package io.github.lbkones.nacos.pure;

import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.concurrent.NamedThreadFactory;
import io.github.lbkones.pure.text.StrUtil;
import com.alibaba.nacos.api.NacosFactory;
import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.config.listener.Listener;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;
import io.github.lbkones.pure.collection.ListTs;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;

/**
 * 不兼容easy4j体系，只兼容标准参数
 */
@Order(value = ConfigDataEnvironmentPostProcessor.ORDER + 2)
public class NacosConfigCenterEnvironment implements EnvironmentPostProcessor {

    private static ConfigService configService;
    private static final Map<String, Boolean> listenMap = new ConcurrentHashMap<>();
    private static boolean hasStarted = false;

    private Properties buildNacosProperties(NacosStandProperties parse) {
        Properties properties = new Properties();
        properties.put("serverAddr", parse.getNacosConfigServerAddr());
        if (StrUtil.isNotBlank(parse.getNacosConfigNamespace())) {
            properties.put("namespace", parse.getNacosConfigNamespace());
        }
        if (StrUtil.isNotBlank(parse.getNacosConfigUsername())) {
            properties.put("username", parse.getNacosConfigUsername());
        }
        if (StrUtil.isNotBlank(parse.getNacosConfigPassword())) {
            properties.put("password", parse.getNacosConfigPassword());
        }
        properties.put("connectTimeout", 3000);
        properties.put("readTimeout", 5000);
        return properties;
    }

    public boolean hasBlankStr(String... text) {
        for (String s : text) {
            if (!StrUtil.isNotBlank(s)) {
                return true;
            }
        }
        return false;
    }


    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        NacosStandProperties parse = NacosStandProperties.parse(environment, application);
        if (parse == null || !parse.isConfigEnabled()) return;
        log(false, "begin load keys form nacos config center!");

        String addr = parse.getNacosConfigServerAddr();
        String userName = parse.getNacosConfigUsername();
        String nacosPassword = parse.getNacosConfigPassword();
        String configNamespace = parse.getNacosConfigNamespace();
        String nacosConfigGroup = parse.getNacosConfigGroup();
        List<NacosStandProperties.DataId> dataIds = parse.getDataIds();
        if (ListTs.isEmpty(dataIds)) {
            log(true, "because dataids is empty so skip config parse!!!");
            return;
        }
        if (hasBlankStr(addr, userName, nacosPassword, configNamespace, nacosConfigGroup)) {
            log(true, "skip config parse!!!");
            return;
        }
        try {
            ClassPathResource resource = new ClassPathResource("nacos-version.txt");
            try (InputStream is = new BufferedInputStream(resource.getInputStream())) {
                ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                byte[] data = new byte[1024];
                int nRead;
                while ((nRead = is.read(data, 0, data.length)) != -1) {
                    buffer.write(data, 0, nRead);
                }
                byte[] bytes = buffer.toByteArray();
                log(false, "current nacos client " + new String(bytes, StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {
        }
        try {
            if (configService == null) {
                Properties properties = buildNacosProperties(parse);
                configService = NacosFactory.createConfigService(properties);
            }
            boolean exit = true;
            for (NacosStandProperties.DataId dataId : dataIds) {
                String dataId_ = dataId.getDataId();
                String group = dataId.getGroup();
                log(false, "fetch  【" + dataId_ + "】 group 【" + group + "】 properties");
                long l = System.currentTimeMillis();
                String config = configService.getConfig(dataId_, group, 5000);
                long l1 = System.currentTimeMillis();
                log(false, "fetch cost " + (l1 - l) + "ms");

                if (!StrUtil.isNotBlank(config)) {
                    log(true, "Please add the configuration 【" + dataId_ + "】 in the nacos configuration center，group is " + group);
                    continue;
                } else {
                    exit = false;
                }
                final String resourceName = group + "@" + dataId_;
                PropertySource<?> propertySource = SCPropertySourceUtils.autoParse(resourceName, config);
                MutablePropertySources propertySources = environment.getPropertySources();
                propertySources.addLast(propertySource);

                log(false, "begin listener " + resourceName);
                // 决定是否开启参数刷新
                String refreshEnabled = StrUtil.blankToDefault(dataId.getQueryMap().get(NacosConfigConstants.REFRESH_ENABLED), String.valueOf(parse.isCloudRefreshEnabled()));
                if (Objects.equals(refreshEnabled, "true")) {
                    if (listenMap.get(resourceName) == null) {
                        listenMap.put(resourceName,true);
                        configService.addListener(dataId_, group, new Listener() {

                            @Override
                            public Executor getExecutor() {
                                return Easy4jThreads.newSingleThreadExecutor("ncl-", new NamedThreadFactory("ncl-", true));
                            }

                            @Override
                            public void receiveConfigInfo(String configInfo) {
                                log(false, "nacos client receive config ===> " + configInfo);
                                Set<String> keys = updatePropertySource(environment, resourceName, configInfo);
                                CloudPropertiesRefresh cloudPropertiesRefresh = CloudPropertiesRefreshHolder.cloudPropertiesRefresh;
                                if (cloudPropertiesRefresh != null) {
                                    log(false, "begin notify spring cloud context ,the keys size is " + keys.size());
                                    long beginTime = System.currentTimeMillis();
                                    cloudPropertiesRefresh.sendRefreshEvent(keys);
                                    long endTime = System.currentTimeMillis();
                                    log(false, "notify cost " + (endTime - beginTime) + "ms");
                                }
                            }
                        });
                    }

                }
                hasStarted = true;
            }
            if (exit) {
                log(true, "Please add the configuration in the nacos configuration center，");
                System.exit(1);
            }
        } catch (Exception e) {
            // prevent infinite loops
            if (!hasStarted) {
                throw new RuntimeException(e);
            } else {
                log(true, "appear exception " + e.getMessage());
            }
        }


    }

    // Compare within this dataId, including removed keys, and preserve source priority.
    static Set<String> updatePropertySource(ConfigurableEnvironment environment, String resourceName, String content) {
        PropertySource<?> updated = SCPropertySourceUtils.autoParse(resourceName, content);
        if (updated == null) {
            throw new IllegalArgumentException("Cannot parse Nacos configuration: " + resourceName);
        }
        MutablePropertySources sources = environment.getPropertySources();
        synchronized (sources) {
            Map<String, Object> previous = SCPropertySourceUtils.toMap(sources.get(resourceName));
            Map<String, Object> current = SCPropertySourceUtils.toMap(updated);
            Set<String> keys = new HashSet<>(previous.keySet());
            keys.addAll(current.keySet());
            keys.removeIf(key -> Objects.equals(previous.get(key), current.get(key)));
            if (sources.contains(resourceName)) {
                sources.replace(resourceName, updated);
            } else {
                sources.addLast(updated);
            }
            return keys;
        }
    }

    public void log(boolean error, String msg) {
        if (error) {
            System.err.println(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")) + " [ERROR] " + msg);
        } else {
            System.out.println(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")) + " [INFO] " + msg);
        }
    }

}
