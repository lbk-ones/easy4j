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

import lombok.Data;
import lombok.ToString;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.Environment;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 解析独立 Nacos 客户端的连接参数和配置订阅项，不创建客户端或访问网络。
 * 每次解析返回新的可变对象。单应用刷新未提供主类时沿用启动时解析的前后缀。
 */
@Data
public class NacosStandProperties {
    static final Duration DEFAULT_STARTUP_RETRY_TIMEOUT = Duration.ofSeconds(15);

    private static String prefix = "";
    private static String suffix = "";
    private boolean configEnabled;
    private String applicationName;
    private String nacosConfigFileExtension;
    @ToString.Exclude
    public String nacosConfigUsername;
    public String nacosConfigNamespace;
    public String nacosConfigGroup;
    @ToString.Exclude
    public String nacosConfigPassword;
    @ToString.Exclude
    public String nacosConfigServerAddr;
    public boolean cloudRefreshEnabled;
    /**
     * 所有未命中配置共用的启动补读时长。默认 15 秒，设为零仅关闭补读，保留首次查询和监听。
     */
    private Duration startupRetryTimeout = DEFAULT_STARTUP_RETRY_TIMEOUT;
    private List<DataId> dataIds;

    /**
     * 保存单项配置的名称、分组和查询选项。每项独享可变的选项表，供解析阶段合并刷新开关。
     */
    @Data
    public static class DataId {
        private String dataId;
        private String group;
        private Map<String, String> queryMap = new HashMap<>();
    }

    /**
     * 仅在配置为空或全部为空白字符时使用默认值，保留非空文本的首尾字符。
     *
     * @param text 待检查配置，可为空
     * @param dtxt 默认值，可为空
     * @return 有内容时返回原文，否则返回默认值
     */
    public static String blankToDefault(String text, String dtxt) {
        return StringUtils.hasText(text) ? text : dtxt;
    }

    /**
     * 读取独立 Nacos 模块的原生配置和 Easy4j 地址简写，配置中心连接优先于通用连接。
     * 上下文刷新时主类可能为空，此时直接使用环境中的配置。补读时长只在首次启动时生效。
     *
     * @param environment 当前应用环境
     * @param application 本次启动或刷新使用的应用
     * @return 配置中心参数，主类未启用该模块时返回 null
     * @throws IllegalArgumentException 连接简写缺少地址或启动补读时长为负数
     */
    public static NacosStandProperties parse(Environment environment, SpringApplication application) {
        Class<?> mainApplicationClass = application.getMainApplicationClass();
        if (mainApplicationClass != null) {
            EnableNacosConfigCenter annotation = mainApplicationClass.getAnnotation(EnableNacosConfigCenter.class);
            if (annotation == null) {
                return null;
            }
            prefix = environment.resolvePlaceholders(annotation.dataIdPrefix());
            suffix = environment.resolvePlaceholders(annotation.dataIdSuffix());
        }

        NacosStandProperties properties = new NacosStandProperties();
        properties.applicationName = environment.getProperty(NacosConfigConstants.SPRING_APPLICATION_NAME);
        properties.nacosConfigFileExtension = environment.getProperty(NacosConfigConstants.NACOS_CONFIG_FILE_EXTENSION);
        properties.nacosConfigNamespace = blankToDefault(
                environment.getProperty(NacosConfigConstants.NACOS_CONFIG_NAMESPACE), NacosConfigConstants.DEFAULT_NAMESPACE);
        properties.nacosConfigGroup = blankToDefault(
                environment.getProperty(NacosConfigConstants.NACOS_CONFIG_GROUP), "DEFAULT_GROUP");
        properties.cloudRefreshEnabled = environment.getProperty(NacosConfigConstants.CLOUD_REFRESHED, Boolean.class, true);
        properties.configEnabled = environment.getProperty(NacosConfigConstants.NACOS_CONFIG_ENABLED, Boolean.class, true);
        /*
         * 在首次远程查询之前绑定本地时长。沿用 Spring Boot 的时长格式，无单位的数字按毫秒解析。
         * 关闭配置中心时忽略补读设置，避免未使用的配置影响启动。
         */
        Binder binder = Binder.get(environment);
        if (properties.configEnabled) {
            binder.bind(NacosConfigConstants.NACOS_CONFIG_STARTUP_RETRY_TIMEOUT, Duration.class)
                    .ifBound(properties::setStartupRetryTimeout);
            if (properties.startupRetryTimeout.isNegative()) {
                throw new IllegalArgumentException(NacosConfigConstants.NACOS_CONFIG_STARTUP_RETRY_TIMEOUT
                        + " 不能为负数");
            }
        }
        properties.dataIds = properties.parseDataIds(environment, binder);

        /*
         * 先应用通用分项凭据和通用连接串，再用配置中心的分项凭据及连接串逐项覆盖。
         * 原生专用地址存在时不读取简写配置，避免解析未使用的凭据占位符。
         */
        properties.nacosConfigUsername = environment.getProperty(NacosConfigConstants.NACOS_USERNAME);
        properties.nacosConfigPassword = environment.getProperty(NacosConfigConstants.NACOS_PASSWORD);
        properties.applyAddress(environment.getProperty(NacosConfigConstants.NACOS_SERVER_ADDR));
        properties.nacosConfigUsername = blankToDefault(
                environment.getProperty(NacosConfigConstants.NACOS_CONFIG_USERNAME), properties.nacosConfigUsername);
        properties.nacosConfigPassword = blankToDefault(
                environment.getProperty(NacosConfigConstants.NACOS_CONFIG_PASSWORD), properties.nacosConfigPassword);
        String address = environment.getProperty(NacosConfigConstants.NACOS_CONFIG_SERVER_ADDR);
        if (!StringUtils.hasText(address)) {
            address = environment.getProperty("easy4j.nacos-config-url");
        }
        properties.applyAddress(address);
        return properties;
    }

    /**
     * 解析 Nacos 的地址、地址@密码或地址@用户名:密码，未提供的部分沿用先前配置。
     * 地址可包含多个节点。凭据不做 URL 解码，也不写入异常消息。
     *
     * @param value 待应用的连接简写，空白时跳过
     * @throws IllegalArgumentException 仅提供凭据且缺少地址
     */
    private void applyAddress(String value) {
        if (!StringUtils.hasText(value)) {
            return;
        }
        int separator = value.indexOf('@');
        String address = StringUtils.trimWhitespace(separator < 0 ? value : value.substring(0, separator));
        if (address.isEmpty()) {
            throw new IllegalArgumentException("连接简写缺少地址");
        }
        nacosConfigServerAddr = address;
        if (separator < 0 || separator == value.length() - 1) {
            return;
        }
        /*
         * 只拆首个 @ 和凭据中的首个冒号。密码可含 @、冒号和空格，
         * 末尾的冒号表示显式空密码，不能回退到另一套凭据。
         */
        String credentials = value.substring(separator + 1);
        int colon = credentials.indexOf(':');
        if (colon >= 0) {
            nacosConfigUsername = blankToDefault(credentials.substring(0, colon), nacosConfigUsername);
        }
        nacosConfigPassword = credentials.substring(colon + 1);
    }

    /**
     * 依次读取导入项、共享项、扩展项和旧版共享列表，按声明顺序保留重复的名称。
     *
     * @param environment 当前启动或刷新所用环境
     * @param binder 同一环境的绑定器，用于解析共享配置和扩展配置列表
     * @return 本次解析独享的可变订阅列表
     */
    private List<DataId> parseDataIds(Environment environment, Binder binder) {
        List<DataId> subscriptions = new ArrayList<>();
        String imports = environment.getProperty(NacosConfigConstants.SPRING_CONFIG_IMPORT);
        for (String location : StringUtils.commaDelimitedListToStringArray(imports)) {
            if (!location.contains("nacos:")) {
                continue;
            }
            if (location.startsWith("optional:")) {
                location = location.substring("optional:".length());
            }
            if (location.startsWith("nacos:")) {
                location = location.substring("nacos:".length());
            }
            subscriptions.add(parseImport(location));
        }
        if (subscriptions.isEmpty()) {
            String name = prefix + applicationName + suffix;
            if (StringUtils.hasText(nacosConfigFileExtension)) {
                name += NacosConfigConstants.DOT + nacosConfigFileExtension;
            }
            DataId item = new DataId();
            item.setDataId(name);
            item.setGroup(nacosConfigGroup);
            subscriptions.add(item);
        }

        /*
         * 两种扩展配置键在旧应用中可以同时存在。旧版共享列表只有名称，
         * 不额外指定分组，保留由客户端选择默认分组的行为。
         */
        configToDataId("spring.cloud.nacos.config.shared-configs", binder, subscriptions);
        configToDataId("spring.cloud.nacos.config.ext-config", binder, subscriptions);
        configToDataId("spring.cloud.nacos.config.extension-configs", binder, subscriptions);
        String shared = environment.getProperty("spring.cloud.nacos.config.shared-dataids");
        for (String name : StringUtils.commaDelimitedListToStringArray(shared)) {
            if (StringUtils.hasText(name)) {
                DataId item = new DataId();
                item.setDataId(name);
                subscriptions.add(item);
            }
        }

        /*
         * 旧版刷新白名单在所有来源解析完成后生效，同名配置都开启刷新。
         */
        String refreshable = environment.getProperty("spring.cloud.nacos.config.refreshable-dataids");
        Set<String> refreshableNames = new HashSet<>();
        for (String name : StringUtils.commaDelimitedListToStringArray(refreshable)) {
            if (StringUtils.hasText(name)) {
                refreshableNames.add(name);
            }
        }
        for (DataId item : subscriptions) {
            if (refreshableNames.contains(item.getDataId())) {
                item.getQueryMap().put(NacosConfigConstants.REFRESH_ENABLED, "true");
            }
        }
        return subscriptions;
    }

    /**
     * 按导入项解析名称和查询选项，将注解后缀插入文件扩展名之前。
     *
     * @param location 已去掉导入协议的配置项
     * @return 具有独立分组和刷新选项的订阅项
     */
    private DataId parseImport(String location) {
        DataId item = new DataId();
        int question = location.indexOf('?');
        String name = question < 0 ? location : location.substring(0, question);
        if (question >= 0 && question + 1 < location.length()) {
            /*
             * 问号位置是查询串的起点，不能用作从末尾截取的长度。
             * 重复键保留首个非空引用的值，显式空串与未给出等号的选项分别保留。
             */
            for (String option : location.substring(question + 1).split("&", -1)) {
                int equals = option.indexOf('=');
                String key = equals < 0 ? option : option.substring(0, equals);
                String value = equals < 0 ? null : option.substring(equals + 1);
                item.getQueryMap().putIfAbsent(key, value);
            }
        }
        item.setGroup(blankToDefault(item.getQueryMap().get(NacosConfigConstants.GROUP), nacosConfigGroup));
        int dot = name.indexOf('.');
        String baseName = dot < 0 ? name : name.substring(0, dot);
        String extension = dot < 0 ? "" : name.substring(dot);
        item.setDataId(blankToDefault(prefix, "") + blankToDefault(baseName, "")
                + blankToDefault(suffix, "") + extension);
        return item;
    }

    /**
     * 使用宿主 Spring Boot 的绑定器追加一组结构化订阅项，跳过缺少名称的项。
     *
     * @param key 共享或扩展配置的属性前缀
     * @param binder 当前应用环境的绑定器
     * @param subscriptions 本次解析的可变订阅列表
     */
    private void configToDataId(String key, Binder binder, List<DataId> subscriptions) {
        binder.bind(key, Bindable.listOf(DataIdConfig.class)).ifBound(configs -> {
            for (DataIdConfig config : configs) {
                if (config == null || !StringUtils.hasText(config.getDataId())) {
                    continue;
                }
                DataId item = new DataId();
                item.setGroup(blankToDefault(config.getGroup(), nacosConfigGroup));
                item.setDataId(config.getDataId());
                item.getQueryMap().put(NacosConfigConstants.REFRESH_ENABLED, String.valueOf(config.isRefresh()));
                subscriptions.add(item);
            }
        });
    }

    /**
     * 按旧版公开接口读取从零开始的位置，允许一次性迭代来源和空元素。
     *
     * @param collection 可迭代来源，可为空
     * @param index 目标下标，负数视为越界
     * @param <T> 元素类型
     * @return 指定位置的元素，来源为空或越界时返回 null
     */
    public static <T> T get(Iterable<T> collection, int index) {
        if (collection == null || index < 0) {
            return null;
        }
        for (T element : collection) {
            if (index-- == 0) {
                return element;
            }
        }
        return null;
    }
}
