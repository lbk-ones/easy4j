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
package io.github.lbkones.registry;

import lombok.Data;

import java.io.Serializable;
import java.util.function.Function;

/**
 * 按服务名和实例地址保存的治理策略。只描述策略数据，由调用方解释超时、重试和负载均衡设置。
 * 缓存对外返回副本，调用方的变更仅在显式写入后对其他订阅者生效。
 */
@Data
public class ServiceManagement implements Serializable, Cloneable {
    /**
     * 沿用历史策略中未设置每秒请求限制的标记，保证新建策略和已有记录具有相同的默认行为。
     */
    private static final int UNLIMITED_QPS = -1;

    /**
     * 服务名称
     */
    private String serviceName;

    /**
     * 主机
     */
    private String host;

    /**
     * 端口
     */
    private Integer port;

    /**
     * 是否禁用这个服务，如果禁用那么就不会路由到这个服务来
     */
    private Boolean disabled = false;

    /**
     * 调用超时时间，单位毫秒
     */
    private Long invokeTimeOutMillis;

    /**
     * 负载均衡算法
     */
    private String lbType;

    /**
     * 每秒请求数限制，未指定时不限制。
     */
    private Integer qps = UNLIMITED_QPS;

    /**
     * 权重
     */
    private Integer weight;

    /**
     * 最大重试次数 默认三次
     */
    private Integer invokeRetryMaxCount;

    /**
     * 重试类型，未配置时由调用方提供默认值
     */
    private RetryType retryType;

    /**
     * 优先读取实例级的非空策略，缺失时才访问调用方提供的默认配置。
     *
     * @param function 当前策略的字段读取函数
     * @param config 调用方持有的默认配置
     * @param fallback 从默认配置读取相应字段的函数
     * @param <C> 调用方的配置类型
     * @param <T> 所读取的策略值类型
     * @return 实例配置值或默认值，两者均未配置时可能为空
     */
    public <C, T> T get(Function<ServiceManagement, T> function, C config, Function<C, T> fallback) {
        T value = function.apply(this);
        return value == null ? fallback.apply(config) : value;
    }

    /**
     * 复制只含不可变字段的策略，隔离缓存对象与业务方的可变副本。
     *
     * @return 字段值与当前策略相同的独立实例
     */
    @Override
    public ServiceManagement clone() {
        try {
            return (ServiceManagement) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new AssertionError(e);
        }
    }
}
