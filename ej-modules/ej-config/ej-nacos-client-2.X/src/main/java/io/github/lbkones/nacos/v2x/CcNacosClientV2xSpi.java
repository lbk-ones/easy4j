package io.github.lbkones.nacos.v2x;

import io.github.lbkones.pure.Easy4jThreads;
import cn.hutool.core.thread.NamedThreadFactory;
import cn.hutool.core.util.StrUtil;
import com.alibaba.nacos.api.NacosFactory;
import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.config.listener.Listener;
import com.alibaba.nacos.api.exception.NacosException;
import easy4j.infra.base.properties.EjSysProperties;
import easy4j.infra.base.properties.NacosPropetiesParse;
import easy4j.infra.base.starter.env.PropertySourceConverter;
import easy4j.infra.common.utils.ListTs;
import easy4j.infra.common.utils.SP;
import easy4j.infra.common.utils.SysLog;
import io.github.lbkones.config.api.AbstractCcSpi;
import io.github.lbkones.config.api.ConfigChange;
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
    @Override
    public List<String> getConfigOrder() {
        return nacosPropetiesParse == null ? List.of() : nacosPropetiesParse.getDataIds().stream()
                .map(entry -> entry.getDataId() + SP.AT + entry.getGroup())
                .toList();
    }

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

    @Override
    public void start() {
        start(null);
    }

    @Override
    public void start(Environment environment) {
        try {
            nacosPropetiesParse = NacosPropetiesParse.build(environment, true);
            String nacosConfigUrl = nacosPropetiesParse.getNacosConfigUrl();
            String nameSpace = nacosPropetiesParse.getNacosConfigNameSpace();
            Properties properties = buildNacosProperties(nacosConfigUrl, nameSpace);
            configService = NacosFactory.createConfigService(properties);
            List<NacosPropetiesParse.NacosDataId> dataIds = nacosPropetiesParse.getDataIds();
            for (NacosPropetiesParse.NacosDataId dataId_ : dataIds) {
                final String dataId = dataId_.getDataId();
                final String group = dataId_.getGroup();
                final String dg = dataId + SP.AT + group;
                String content = configService.getConfigAndSignListener(dataId, group, 5000, new Listener() {
                    @Override
                    public void receiveConfigInfo(String configInfo) {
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

                    @Override
                    public Executor getExecutor() {
                        return listenerExecutor;
                    }

                });
                configCache.putIfAbsent(dg, StrUtil.isBlank(content)
                        ? new Properties() : parseConfig(dataId, content));
            }
        } catch (NacosException e) {
            log.error("Failed to initialize Nacos 2.x ConfigService", e);
            throw new RuntimeException("Nacos 2.x ConfigService initialization failed", e);
        }
    }

    @Override
    public void destroy() {
        listenerExecutor.shutdownNow();
        configCache.clear();
        if (configService != null) {
            try {
                configService.shutDown();
            } catch (NacosException ignored) {
            }
            log.info(SysLog.compact("Nacos 2.x ConfigService shutdown requested"));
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
