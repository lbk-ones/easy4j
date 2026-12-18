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
package io.github.lbkones.scpurenacos;

import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.text.StrUtil;
import lombok.Data;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.properties.bind.BindResult;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.Environment;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 标准nacos配置中心参数解析
 */
@Data
public class NacosStandProperties {
    private static String prefix;
    private static String suffix;
    private boolean configEnabled;
    private String applicationName;
    private String nacosConfigFileExtension;
    public String nacosConfigUsername;
    public String nacosConfigNamespace;
    public String nacosConfigGroup;
    public String nacosConfigPassword;
    public String nacosConfigServerAddr;
    public boolean cloudRefreshEnabled;
    private List<DataId> dataIds;


    @Data
    public static class DataId {
        private String dataId;
        private String group;
        private Map<String, String> queryMap = new HashMap<>();
    }

    public static String blankToDefault(String text, String dtxt) {
        if (StrUtil.isNotBlank(text)) {
            return text;
        } else {
            return dtxt;
        }
    }

    private static Map<String, String> getQueryMap(String url) {
        int i = url.indexOf("?");
        Map<String, String> map = new HashMap<>();
        if (Math.max(0, url.length() - 1) < i + 1 || i < 0) {
            return map;
        }
        String s1 = StrUtil.subSuf(url, i + 1);
        List<String> split1 = StrUtil.splitFields(s1, "&");
        for (String string : split1) {
            List<String> split2 = StrUtil.splitFields(string, "=");
            String key = get(split2, 0);
            String value = get(split2, 1);
            map.putIfAbsent(key, value);
        }
        return map;
    }

    /**
     * 读取独立 Nacos 模块的原生配置和 Easy4j 地址简写，配置中心连接优先于通用连接。
     * 上下文刷新时主类可能为空，此时直接使用环境中的配置。
     *
     * @param environment 当前应用环境
     * @param application 本次启动或刷新使用的应用
     * @return 配置中心参数，主类未启用该模块时返回 null
     */
    public static NacosStandProperties parse(Environment environment, SpringApplication application) {
        Class<?> mainApplicationClass = application.getMainApplicationClass();
        if (mainApplicationClass != null) {
            boolean annotationPresent = mainApplicationClass.isAnnotationPresent(EnableNacosConfigCenter.class);
            if (!annotationPresent) return null;
            EnableNacosConfigCenter annotation = mainApplicationClass.getAnnotation(EnableNacosConfigCenter.class);
            prefix = environment.resolvePlaceholders(annotation.dataIdPrefix());
            suffix = environment.resolvePlaceholders(annotation.dataIdSuffix());
        }


        String applicationName = environment.getProperty(NacosConfigConstants.SPRING_APPLICATION_NAME);
        String addr = environment.getProperty(NacosConfigConstants.NACOS_SERVER_ADDR);
        String userName = environment.getProperty(NacosConfigConstants.NACOS_USERNAME);
        String nacosPassword = environment.getProperty(NacosConfigConstants.NACOS_PASSWORD);
        String configFileExtension = environment.getProperty(NacosConfigConstants.NACOS_CONFIG_FILE_EXTENSION);
        String configNamespace = environment.getProperty(NacosConfigConstants.NACOS_CONFIG_NAMESPACE);
        String nacosConfigUsername = environment.getProperty(NacosConfigConstants.NACOS_CONFIG_USERNAME);
        String nacosConfigPassword = environment.getProperty(NacosConfigConstants.NACOS_CONFIG_PASSWORD);
        String nacosConfigGroup = environment.getProperty(NacosConfigConstants.NACOS_CONFIG_GROUP);
        boolean cloudRefreshEnabled = environment.getProperty(NacosConfigConstants.CLOUD_REFRESHED, Boolean.class, true);
        boolean configEnabled = environment.getProperty(NacosConfigConstants.NACOS_CONFIG_ENABLED, Boolean.class, true);
        nacosConfigGroup = blankToDefault(nacosConfigGroup, "DEFAULT_GROUP");
        String springConfigImport = environment.getProperty(NacosConfigConstants.SPRING_CONFIG_IMPORT);
        /*
         * 独立适配器不依赖 SCA 的地址转换器。保留原生专用地址优先级，
         * 缺省时使用 Easy4j 专用地址，凭据仍由下方连接串解析器拆分。
         */
        String nacosConfigServerAddr = environment.getProperty(NacosConfigConstants.NACOS_CONFIG_SERVER_ADDR);
        if (StrUtil.isBlank(nacosConfigServerAddr)) {
            nacosConfigServerAddr = environment.getProperty(SysConstant.EASY4J_SCA_NACOS_CONFIG_URL);
        }
        List<DataId> dataIds_ = new ArrayList<>();
        if (StrUtil.isNotBlank(springConfigImport)) {
            String[] split = springConfigImport.split(NacosConfigConstants.COMMA);
            ArrayList<String> list = ListTs.mutableListOf(split);
            for (String s : list) {
                if (!StrUtil.contains(s, "nacos:")) {
                    continue;
                }
                if (StrUtil.startWith(s, "optional:")) {
                    s = s.replaceFirst("optional:", "");
                }
                if (StrUtil.startWith(s, "nacos:")) {
                    s = s.replaceFirst("nacos:", "");
                }
                Map<String, String> queryMap = getQueryMap(s);
                List<String> split1 = StrUtil.splitFields(s, "?");
                String dataId = get(split1, 0);
                String group = queryMap.get(NacosConfigConstants.GROUP);
                List<String> split2 = StrUtil.splitFields(dataId, NacosConfigConstants.DOT);
                String s1 = get(split2, 0);
                String s2 = get(split2, 1);
                List<String> objects = new ArrayList<>();
                objects.add(prefix);
                objects.add(s1);
                objects.add(suffix);
                if (s2 != null) {
                    objects.add(".");
                    objects.add(s2);
                }
                String dataIdRes = objects.stream()
                        .filter(StrUtil::isNotBlank)
                        .collect(Collectors.joining());
                DataId dataId1 = new DataId();
                dataId1.setGroup(StrUtil.blankToDefault(group, nacosConfigGroup));
                dataId1.setDataId(dataIdRes);
                dataId1.setQueryMap(queryMap);
                dataIds_.add(dataId1);
            }
            if (dataIds_.isEmpty()) {
                defaultDataId(prefix + applicationName + suffix, configFileExtension, nacosConfigGroup, dataIds_);
            }
        } else {
            defaultDataId(prefix + applicationName + suffix, configFileExtension, nacosConfigGroup, dataIds_);
        }
        // shared-configs
        configToDataId("spring.cloud.nacos.config.shared-configs", environment, dataIds_, nacosConfigGroup);
        // ext-config
        configToDataId("spring.cloud.nacos.config.ext-config", environment, dataIds_, nacosConfigGroup);
        // extension-configs
        configToDataId("spring.cloud.nacos.config.extension-configs", environment, dataIds_, nacosConfigGroup);
        // shared-dataids
        String sharedDataIds = environment.getProperty("spring.cloud.nacos.config.shared-dataids", String.class);
        if (StrUtil.isNotBlank(sharedDataIds)) {
            List<String> split = StrUtil.splitFields(sharedDataIds, NacosConfigConstants.COMMA);
            for (String s : split) {
                if (StrUtil.isBlank(s)) continue;
                DataId dataId1 = new DataId();
                dataId1.setDataId(s);
                dataIds_.add(dataId1);
            }
        }
        // refreshable-dataids
        String refreshableDataIds = environment.getProperty("spring.cloud.nacos.config.refreshable-dataids", String.class);
        Set<String> refreshableDataIdSet = new HashSet<>();
        if (StrUtil.isNotBlank(refreshableDataIds)) {
            List<String> split = StrUtil.splitFields(refreshableDataIds, NacosConfigConstants.COMMA);
            for (String s : split) {
                if (StrUtil.isBlank(s)) continue;
                refreshableDataIdSet.add(s);
            }
        }
        for (DataId dataId : dataIds_) {
            if (refreshableDataIdSet.contains(dataId.getDataId())) {
                Map<String, String> queryMap = dataId.getQueryMap();
                if (queryMap == null) {
                    Map<String, String> var1 = new HashMap<>();
                    var1.put(NacosConfigConstants.REFRESH_ENABLED, "true");
                    dataId.setQueryMap(var1);
                } else {
                    queryMap.put(NacosConfigConstants.REFRESH_ENABLED, "true");
                }
            }
        }
        NacosStandProperties nacosStandProperties = new NacosStandProperties();
        nacosStandProperties.setCloudRefreshEnabled(cloudRefreshEnabled);
        nacosStandProperties.setConfigEnabled(configEnabled);
        nacosStandProperties.setNacosConfigFileExtension(configFileExtension);
        nacosStandProperties.setApplicationName(applicationName);
        nacosStandProperties.setDataIds(dataIds_);
        ConnectionString common = ConnectionString.parse(addr).withDefaults(userName, nacosPassword);
        ConnectionString config = ConnectionString.parse(nacosConfigServerAddr)
                .withDefaults(
                        StrUtil.blankToDefault(nacosConfigUsername, common.username()),
                        StrUtil.blankToDefault(nacosConfigPassword, common.password()));
        nacosStandProperties.setNacosConfigServerAddr(StrUtil.blankToDefault(config.url(), common.url()));
        nacosStandProperties.setNacosConfigNamespace(StrUtil.blankToDefault(configNamespace, "public"));
        nacosStandProperties.setNacosConfigGroup(nacosConfigGroup);
        nacosStandProperties.setNacosConfigUsername(config.username());
        nacosStandProperties.setNacosConfigPassword(config.password());
        return nacosStandProperties;
    }

    private static void configToDataId(String prefix, Environment environment, List<DataId> dataIds_, String finalNacosConfigGroup) {
        BindResult<List<DataIdConfig>> bind = Binder.get(environment).bind(prefix, Bindable.listOf(DataIdConfig.class));
        bind.ifBound(e -> {
            for (DataIdConfig config : e) {
                if (config == null) continue;
                String dataId = config.getDataId();
                if (StrUtil.isBlank(dataId)) continue;
                DataId dataId1 = new DataId();
                dataId1.setGroup(StrUtil.blankToDefault(config.getGroup(), finalNacosConfigGroup));
                dataId1.setDataId(dataId);
                Map<String, String> map = new HashMap<>();
                map.put(NacosConfigConstants.REFRESH_ENABLED, String.valueOf(config.isRefresh()));
                dataId1.setQueryMap(map);
                dataIds_.add(dataId1);
            }
        });
    }

    private static void defaultDataId(String applicationName, String configFileExtension, String nacosConfigGroup, List<DataId> dataIds_) {
        String s = applicationName;
        if (StrUtil.isNotBlank(configFileExtension)) {
            s += "." + configFileExtension;
        }
        DataId dataId = new DataId();
        dataId.setGroup(nacosConfigGroup);
        dataId.setDataId(s);
        dataIds_.add(dataId);
    }

    public static <T> T get(Iterable<T> collection, int index) {

        if (ListTs.isNotEmpty(collection)) {
            Iterator<T> iterator = collection.iterator();
            int i = 0;
            if (collection instanceof Collection) {
                Collection<T> col = ((Collection<T>) collection);
                int size = col.size();
                if (size == 0 || size - 1 < index) {
                    return null;
                }
            }
            while (iterator.hasNext()) {
                T next = iterator.next();
                if (i == index) {
                    return next;
                }
                i++;
            }
        }
        return null;
    }
}
