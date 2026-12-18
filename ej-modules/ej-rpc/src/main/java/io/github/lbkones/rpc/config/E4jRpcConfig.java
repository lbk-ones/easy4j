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
package io.github.lbkones.rpc.config;

import io.github.lbkones.registry.RegistryConfig;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.base.properties.RpcProperties;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.rpc.enums.LbType;
import io.github.lbkones.registry.RegisterType;
import io.github.lbkones.registry.RetryType;
import io.github.lbkones.rpc.enums.SerializableType;
import io.github.lbkones.rpc.integrated.IntegratedFactory;
import io.github.lbkones.rpc.monitor.RpcObserver;
import io.github.lbkones.rpc.utils.Host;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;
import org.springframework.boot.context.properties.NestedConfigurationProperty;

import java.io.Serializable;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * RPC 运行参数。在共享注册配置上增加协议、客户端、服务端及监控设置。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class E4jRpcConfig extends RegistryConfig {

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
        super(properties);
        serializableType = enumValue(SerializableType.class, properties.getSerializableType());
        if (autoDdlDisabled && getRegisterType() == RegisterType.JDBC) {
            setRegisterType(RegisterType.NONE);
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
        kryoPoolMaxNum = properties.getKryoPoolMaxNum();
        invokeRetryMaxCount = properties.getInvokeRetryMaxCount();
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
        String token = value.replaceAll(SysConstant.CONFIG_ENUM_SEPARATOR_REGEX, SP.EMPTY).toUpperCase(Locale.ROOT);
        for (T constant : type.getEnumConstants()) {
            if (constant.name().replace(SP.UNDERSCORE, SP.EMPTY).equalsIgnoreCase(token)) {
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
    @EqualsAndHashCode.Exclude
    @ToString.Exclude
    private RpcObserver observer = RpcObserver.NONE;


    private Map<String, ReferenceUrl> reference = new HashMap<>();

    /**
     * 为字段代理、上下文代理及程序化调用选择同一套直连地址。调用方已指定 URL 时无需调用。
     * 单个服务的引用优先于统一主机，广播和显式本地调用不使用统一主机。
     *
     * @param service 逻辑服务名
     * @param allowDirect 是否允许未单独配置引用的请求走统一主机
     * @return 引用地址或不带协议的主机和端口，返回 null 表示继续本地匹配或服务发现
     */
    public String referenceUrl(String service, boolean allowDirect) {
        ReferenceUrl configured = reference.get(service);
        if (configured != null && StrUtil.isNotBlank(configured.getUrl())) {
            return configured.getUrl();
        }
        if (allowDirect && StrUtil.isNotBlank(client.getHost())) {
            return new Host(client.getHost(), client.getPort()).getAddress();
        }
        return null;
    }

    /**
     * 未设置独立注册库时保留宿主的主库回退规则，按需从当前集成读取。
     *
     * @param key 主库的配置键
     * @return 当前主库的配置值，未配置时为 null
     */
    @Override
    protected String dataSourceProperty(String key) {
        return IntegratedFactory.getRpcConfig().get(key);
    }

    @Data
    public static class ReferenceUrl implements Serializable {
        String url;
    }


}
