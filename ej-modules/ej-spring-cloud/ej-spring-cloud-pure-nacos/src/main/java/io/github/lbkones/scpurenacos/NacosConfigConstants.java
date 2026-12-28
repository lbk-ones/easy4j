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

/**
 * 集中维护独立 Nacos 配置客户端使用的属性名和默认命名空间名称。
 * 客户端协议中的命名空间 ID 由对应版本的 SDK 确定。
 */
public class NacosConfigConstants {

    /**
     * Spring 应用基础配置
     */
    public static final String SPRING_APPLICATION_NAME = "spring.application.name";

    /**
     * Nacos 服务器配置
     */
    public static final String NACOS_SERVER_ADDR = "spring.cloud.nacos.server-addr";
    public static final String NACOS_USERNAME = "spring.cloud.nacos.username";
    public static final String NACOS_PASSWORD = "spring.cloud.nacos.password";
    public static final String CLOUD_REFRESHED = "spring.cloud.refresh.enabled";

    /**
     * Nacos 配置管理配置
     */
    public static final String NACOS_CONFIG_ENABLED = "spring.cloud.nacos.config.enabled";
    static final String NACOS_CONFIG_STARTUP_RETRY_TIMEOUT = "spring.cloud.nacos.config.startup-retry-timeout";
    public static final String NACOS_CONFIG_FILE_EXTENSION = "spring.cloud.nacos.config.file-extension";
    public static final String NACOS_CONFIG_NAMESPACE = "spring.cloud.nacos.config.namespace";
    static final String DEFAULT_NAMESPACE = "public";
    public static final String NACOS_CONFIG_GROUP = "spring.cloud.nacos.config.group";
    public static final String NACOS_CONFIG_USERNAME = "spring.cloud.nacos.config.username";
    public static final String NACOS_CONFIG_PASSWORD = "spring.cloud.nacos.config.password";
    public static final String NACOS_CONFIG_SERVER_ADDR = "spring.cloud.nacos.config.server-addr";
    public static final String SPRING_CONFIG_IMPORT = "spring.config.import";

    public static final String COMMA = ",";

    public static final String REFRESH_ENABLED = "refreshEnabled";
    public static final String GROUP = "group";
    public static final String DOT = ".";

    private NacosConfigConstants() {
        // 防止实例化
    }
}
