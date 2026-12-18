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
package io.github.lbkones.base.properties;

import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.text.StrUtil;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.NestedConfigurationProperty;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 与 RPC 运行时无依赖的配置模型，集中声明 easy4j.rpc 的配置键和默认值。
 * 枚举名称由 RPC 适配层转换为运行时类型。
 */
@Getter
@Setter
public class RpcProperties {
    public static final String PREFIX = "easy4j.rpc";

    /**
     * 服务端监听和客户端按主机直连时共用的缺省端口。
     */
    public static final int DEFAULT_PORT = 9898;

    private String serializableType = "KRYO";
    private String registerType;
    private String lbType = "ROUND_ROBIN";
    private boolean tcpNodeDelay;
    private boolean soKeepLive = true;
    private Integer soTimeOut = 2048;
    private Integer soSndBuf;
    private Integer soRcvBuf;
    private Integer writeBufferHighWaterMark = 128 * 1024;
    private Integer writeBufferLowWaterMark = 64 * 1024;
    private String registryJdbcUrl;
    private String registryJdbcUsername;
    private String registryJdbcPassword;
    private long registryJdbcCheckPeriod = 10_000L;
    private Integer kryoPoolMaxNum = 100;
    private Integer invokeRetryMaxCount = SysConstant.RPC_DEFAULT_RETRY_COUNT;
    private String retryType;
    @NestedConfigurationProperty
    private Nacos registryNacos = new Nacos();
    @NestedConfigurationProperty
    private Server server = new Server();
    @NestedConfigurationProperty
    private Client client = new Client();
    @NestedConfigurationProperty
    private RpcCollectionProperties monitor = new RpcCollectionProperties();
    private Map<String, Reference> reference = new HashMap<>();

    /**
     * 默认使用应用数据源注册。保留未指定的原始状态，供无数据库的 Spring 应用决定能否使用直连。
     *
     * @return 用户明确选择的后端，缺省返回 JDBC
     */
    public String getRegisterType() {
        return registerType == null ? "JDBC" : registerType;
    }

    /**
     * 显式选择 JDBC 的调用方依赖发现能力，连接缺失时应保留启动错误。
     *
     * @return 是否显式指定了注册后端
     */
    public boolean hasExplicitRegisterType() {
        return registerType != null;
    }

    /**
     * RPC 服务端监听、心跳和协议配置。超时和心跳间隔使用毫秒。
     */
    @Getter
    @Setter
    public static class Server {
        private boolean disabled;
        private String serverName;
        /**
         * 指定 RPC 监听地址，留空延续默认监听行为。本机直连示例可限定回环地址。
         */
        private String bindAddress;
        /**
         * 服务端监听端口，零表示由操作系统动态分配。
         */
        private Integer port = DEFAULT_PORT;
        private List<String> protocols = List.of(SysConstant.RPC_PROTOCOL_EASY4J);
        private List<String> serializations = List.of("KRYO", "HESSION", "JACKSON");
        private boolean soReuseAddr = true;
        private Integer soBackLog = 2048;
        private Integer weight = 1;
        private Long heartInfoReportFixRateMilli = 5_000L;
        private Long heartDeathFixRateMilli;
    }

    /**
     * RPC 客户端的发现校验、连接和调用配置。超时使用毫秒。
     */
    @Getter
    @Setter
    public static class Client {
        private boolean check = true;
        /**
         * 统一直连主机。留空时按服务引用、本地导出或服务发现路由。
         */
        private String host;
        /**
         * 只在指定统一直连主机时生效，服务发现始终使用实际注册端口。
         */
        private Integer port = DEFAULT_PORT;
        private String protocol = SysConstant.RPC_PROTOCOL_EASY4J;
        private Long invokeTimeOutMillis = SysConstant.RPC_DEFAULT_TIMEOUT_MILLIS;
        private Long connectTimeOutMillis = 500L;
        private int reconnectMaxRetryCount = 5;
    }

    /**
     * Nacos Naming 注册中心连接与检查设置。检查间隔和等待超时使用毫秒。
     */
    @Getter
    @Setter
    public static class Nacos {
        @Getter(AccessLevel.NONE)
        private final String defaultGroup;
        private String serverAddr;
        private String namespace;
        private String group;
        private String username;
        private String password;
        private long checkPeriod = 5_000L;
        private long connectTimeout = 10_000L;

        /**
         * 绑定 RPC 配置时沿用历史分组。
         */
        public Nacos() {
            this("EASY4J_RPC");
        }

        /**
         * 允许其他业务模块指定独立的缺省组。显式设置的分组另行保存，避免阻断公共配置继承。
         *
         * @param defaultGroup 模块未指定业务组且启动配置也没有指定组时使用的非空组名
         */
        public Nacos(String defaultGroup) {
            this.defaultGroup = defaultGroup;
        }

        /**
         * 独立客户端没有应用环境时直接使用模块缺省分组。
         *
         * @return 配置分组或本模块的缺省组
         */
        public String getGroup() {
            return StrUtil.blankToDefault(group, defaultGroup);
        }

        /**
         * 先取模块显式组，再继承启动配置的组，最后使用模块缺省组。
         *
         * @param inheritedGroup 应用启动时配置的业务分组，允许为空
         * @return 本次注册使用的业务分组
         */
        String resolveGroup(String inheritedGroup) {
            return StrUtil.firstNonBlank(group, inheritedGroup, defaultGroup);
        }
    }

    /**
     * 在没有注解直连地址时，为指定服务提供默认 RPC URL。
     */
    @Getter
    @Setter
    public static class Reference {
        private String url;
    }
}
