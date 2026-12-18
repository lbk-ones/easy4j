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

import io.github.lbkones.base.properties.RpcProperties;
import lombok.Data;

@Data
public class E4jClientConfig {
    /**
     * 使用统一默认值创建可独立使用的消费方配置。
     */
    public E4jClientConfig() {
        this(new RpcProperties.Client());
    }

    /**
     * 复制消费方设置，供 RPC 客户端使用。
     *
     * @param properties 统一绑定的消费方配置
     */
    E4jClientConfig(RpcProperties.Client properties) {
        check = properties.isCheck();
        host = properties.getHost();
        port = properties.getPort();
        protocol = properties.getProtocol();
        invokeTimeOutMillis = properties.getInvokeTimeOutMillis();
        connectTimeOutMillis = properties.getConnectTimeOutMillis();
        reconnectMaxRetryCount = properties.getReconnectMaxRetryCount();
    }

    /**
     * 检查服务提供者是否存在
     */
    private boolean check;

    /**
     * 要连接的主机
     */
    private String host;

    /**
     * 要连接的端口
     */
    private Integer port;

    /**
     * 服务发现和无协议前缀直连地址使用的协议。显式 URL scheme 优先。
     */
    private String protocol;

    /**
     * 调用超时时间
     * 调用开始 等待超过这个时间未返回那么就报错 默认30秒
     */
    private Long invokeTimeOutMillis;

    /**
     * 客户端TCP三次握手阶段连接超时，控制客户端与服务器简历连接的最大耗时，避免客户端无限期等待连接建立，默认500ms
     */
    private Long connectTimeOutMillis;


    /**
     * 最大重连次数
     */
    private int reconnectMaxRetryCount;

}
