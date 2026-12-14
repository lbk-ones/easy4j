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
package easy4j.infra.rpc.config;

import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.pure.text.StrUtil;
import easy4j.infra.base.properties.RpcProperties;
import easy4j.infra.base.starter.env.Easy4j;
import easy4j.infra.rpc.enums.LbType;
import easy4j.infra.rpc.enums.RegisterType;
import easy4j.infra.rpc.enums.RetryType;
import easy4j.infra.rpc.enums.SerializableType;
import easy4j.infra.rpc.integrated.IntegratedFactory;
import easy4j.infra.rpc.monitor.RpcObserver;
import lombok.Data;
import org.springframework.boot.context.properties.NestedConfigurationProperty;

import java.io.Serializable;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

@Data
public class E4jRpcConfig {

    /**
     * 创建独立启动所用的默认 RPC 配置。
     */
    public E4jRpcConfig() {
        this(new RpcProperties());
    }

    /**
     * 将统一配置转换为 RPC 的运行时模型，保留程序化调用使用的强类型接口。
     *
     * @param properties 已从应用环境绑定的统一 RPC 配置
     * @throws IllegalArgumentException 选择了 RPC 不支持的枚举值
     */
    public E4jRpcConfig(RpcProperties properties) {
        this(properties, Easy4j.isDbAutoDdlDisabled(null));
    }

    /**
     * 按所属应用的启动配置选择注册中心，禁止自动建表时不建立 JDBC 订阅和心跳。
     *
     * @param properties 统一 RPC 配置
     * @param autoDdlDisabled 是否禁止框架建表及关联的数据库轮询
     * @throws IllegalArgumentException 选择了 RPC 不支持的枚举值
     */
    protected E4jRpcConfig(RpcProperties properties, boolean autoDdlDisabled) {
        serializableType = enumValue(SerializableType.class, properties.getSerializableType());
        registerType = enumValue(RegisterType.class, properties.getRegisterType());
        if (autoDdlDisabled && registerType == RegisterType.JDBC) {
            registerType = RegisterType.NONE;
        }
        lbType = enumValue(LbType.class, properties.getLbType());
        retryType = enumValue(RetryType.class, properties.getRetryType());
        tcpNodeDelay = properties.isTcpNodeDelay();
        soKeepLive = properties.isSoKeepLive();
        soTimeOut = properties.getSoTimeOut();
        soSndBuf = properties.getSoSndBuf();
        soRcvBuf = properties.getSoRcvBuf();
        writeBufferHighWaterMark = properties.getWriteBufferHighWaterMark();
        writeBufferLowWaterMark = properties.getWriteBufferLowWaterMark();
        setRegistryJdbcUrl(properties.getRegistryJdbcUrl());
        registryJdbcUsername = properties.getRegistryJdbcUsername();
        registryJdbcPassword = properties.getRegistryJdbcPassword();
        registryJdbcCheckPeriod = properties.getRegistryJdbcCheckPeriod();
        kryoPoolMaxNum = properties.getKryoPoolMaxNum();
        invokeRetryMaxCount = properties.getInvokeRetryMaxCount();
        registryNacos = new NacosRegistryConfig(properties.getRegistryNacos());
        server = new E4jServerConfig(properties.getServer());
        client = new E4jClientConfig(properties.getClient());
        properties.getReference().forEach((service, ref) -> {
            ReferenceUrl referenceUrl = new ReferenceUrl();
            referenceUrl.setUrl(ref.getUrl());
            reference.put(service, referenceUrl);
        });
    }

    /**
     * 兼容配置绑定对大小写和分隔符的宽松匹配，保持运行时接口使用原有枚举类型。
     *
     * @param type RPC 枚举类型
     * @param value 配置中的名称，可为空
     * @param <T> 具体的 RPC 枚举类型
     * @return 匹配的枚举值，空配置返回 null
     * @throws IllegalArgumentException 未知的枚举配置
     */
    static <T extends Enum<T>> T enumValue(Class<T> type, String value) {
        if (StrUtil.isBlank(value)) {
            return null;
        }
        String token = value.replaceAll("[^a-zA-Z0-9]", "").toUpperCase(Locale.ROOT);
        for (T constant : type.getEnumConstants()) {
            if (constant.name().replace("_", "").equalsIgnoreCase(token)) {
                return constant;
            }
        }
        throw new IllegalArgumentException("Unsupported RPC configuration " + type.getSimpleName() + ": " + value);
    }

    /**
     * 序列化方式 默认kryo
     *
     */
    private SerializableType serializableType;

    /**
     * 注册中心类型 默认为jdbc
     */
    private RegisterType registerType;

    /**
     * 负载均衡的方式
     */
    private LbType lbType;

    /**
     * 禁用Nagle算法，确保小数据包即使发送，降低延迟
     */
    private boolean tcpNodeDelay = false;

    /**
     * 启用tcp心跳保活
     */
    private boolean soKeepLive;

    /**
     * Socket 读操作超时,已连接后的数据读写操作
     * 控制阻塞 I/O 模式下，Socket 读操作的最大等待时间（避免读操作无限期阻塞）
     * NIO下无效(默认配置它不生效)
     */
    @Deprecated
    private Integer soTimeOut;


    /**
     * 设置 Socket 发送缓冲区大小（底层操作系统缓冲区）
     * 默认系统自动优化
     */
    private Integer soSndBuf = null;

    /**
     * 设置 Socket 接收缓冲区大小（底层操作系统缓冲区）
     * 默认系统自动优化
     */
    private Integer soRcvBuf = null;

    /**
     * 写缓冲区高水位线（超过则触发 ChannelWritabilityChanged 事件）
     * 控制写操作背压，默认值约 64KB，需配合 isWritable() 判断避免内存溢出
     */
    private Integer writeBufferHighWaterMark;

    /**
     * 恢复 “可写” 状态的阈值：缓冲区字节数 < 该值时，通道恢复可写
     */
    private Integer writeBufferLowWaterMark;


    /**
     * 设置地址时一次性解析简写。单独保留旧版分项，切换地址时不会沿用前一条简写的凭据。
     */
    @lombok.Getter(lombok.AccessLevel.NONE)
    @lombok.Setter(lombok.AccessLevel.NONE)
    private ConnectionString registryJdbcConnection;

    /**
     * 注册中心jdbc 用户名
     */
    private String registryJdbcUsername;

    /**
     * 注册中心jdbc 密码
     */
    private String registryJdbcPassword;

    /**
     * 注册中心jdbc 扫描间隔时间 单位 milliseconds 默认10秒
     */
    private long registryJdbcCheckPeriod;

    /**
     * 选择 Nacos 注册中心时使用的连接和轮询配置。
     */
    @NestedConfigurationProperty
    private NacosRegistryConfig registryNacos;

    /**
     * kryo池最大数量
     */
    private Integer kryoPoolMaxNum;

    /**
     * 最大重试 默认三次
     */
    private Integer invokeRetryMaxCount;

    /**
     * 只有 BLOCK 会重试明确未发送的请求。ASYNC 保留用于读取旧配置。
     */
    private RetryType retryType;

    /**
     * 服务端配置
     */
    @NestedConfigurationProperty
    private E4jServerConfig server;

    /**
     * 客户端配置
     */
    @NestedConfigurationProperty
    private E4jClientConfig client;

    /**
     * 当前应用的观测器，独立运行时可显式设置，默认不启用采集。
     */
    @lombok.EqualsAndHashCode.Exclude
    @lombok.ToString.Exclude
    private RpcObserver observer = RpcObserver.NONE;


    private Map<String,ReferenceUrl> reference = new HashMap<>();


    /**
     * 更新独立注册库连接，空白地址恢复为沿用应用数据源。
     *
     * @param registryJdbcUrl JDBC 地址或带凭据的简写，可为空
     * @throws IllegalArgumentException 简写只有凭据而没有地址
     */
    public void setRegistryJdbcUrl(String registryJdbcUrl) {
        this.registryJdbcConnection = ConnectionString.parse(registryJdbcUrl);
    }

    /**
     * 判断是否单独指定了注册库，供注册中心选择连接管理器。
     *
     * @return 已配置独立地址时为 true
     */
    public boolean hasExplicitRegistryJdbcUrl() {
        return registryJdbcConnection.url() != null;
    }

    /**
     * 读取注册库地址，未配置独立注册库时沿用应用数据源。
     *
     * @return 不包含简写凭据的 JDBC 地址
     */
    public String getRegistryJdbcUrl() {
        if (!hasExplicitRegistryJdbcUrl()) {
            return IntegratedFactory.getRpcConfig().get("spring.datasource.url");
        }
        return registryJdbcConnection.url();
    }

    /**
     * 根据当前配置读取用户名，兼容绑定后通过 setter 修改独立注册库的用法。
     *
     * @return 注册库用户名，独立地址缺少凭据时不会借用主库账号
     */
    public String getRegistryJdbcUsername() {
        if (hasExplicitRegistryJdbcUrl()) {
            return registryJdbcConnection.username() == null
                    ? registryJdbcUsername : registryJdbcConnection.username();
        }
        return registryJdbcUsername == null
                ? IntegratedFactory.getRpcConfig().get("spring.datasource.username") : registryJdbcUsername;
    }

    /**
     * 读取简写中的注册库密码，显式空密码优先于分项和主库配置。
     *
     * @return 注册库密码，独立注册库未配置密码时返回 null
     */
    public String getRegistryJdbcPassword() {
        if (hasExplicitRegistryJdbcUrl()) {
            return registryJdbcConnection.password() == null
                    ? registryJdbcPassword : registryJdbcConnection.password();
        }
        return registryJdbcPassword == null
                ? IntegratedFactory.getRpcConfig().get("spring.datasource.password") : registryJdbcPassword;
    }

    @Data
    public static class ReferenceUrl implements Serializable {
        String url;
    }


}
