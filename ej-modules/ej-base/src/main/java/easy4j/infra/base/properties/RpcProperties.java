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
package easy4j.infra.base.properties;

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

    private String serializableType = "KRYO";
    private String registerType = "JDBC";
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
    private Integer invokeRetryMaxCount = 3;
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
        private Integer port;
        private List<String> protocols = List.of("easy4j");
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
        private String host;
        private Integer port;
        private String protocol = "easy4j";
        private Long invokeTimeOutMillis = 30_000L;
        private Long connectTimeOutMillis = 500L;
        private int reconnectMaxRetryCount = 5;
    }

    /**
     * Nacos Naming 注册中心连接与检查设置。检查间隔和等待超时使用毫秒。
     */
    @Getter
    @Setter
    public static class Nacos {
        private String serverAddr;
        private String namespace;
        private String group = "EASY4J_RPC";
        private String username;
        private String password;
        private long checkPeriod = 5_000L;
        private long connectTimeout = 10_000L;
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
