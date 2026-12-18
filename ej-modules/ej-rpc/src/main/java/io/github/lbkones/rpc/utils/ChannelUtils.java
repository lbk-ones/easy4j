/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *    http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package io.github.lbkones.rpc.utils;

import io.github.lbkones.rpc.domain.RpcRequest;
import io.github.lbkones.pure.text.SP;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.util.AttributeKey;
import lombok.extern.slf4j.Slf4j;


import java.net.InetAddress;
import java.net.InetSocketAddress;

/**
 * 为 RPC 通道解析地址和管理重连标识。
 */
@Slf4j
public class ChannelUtils {
    /**
     * 旧版 Kubernetes 主机名按六段解析，保留前两段作为访问地址。
     */
    private static final int SERVICE_HOST_PARTS = 6;
    /**
     * Kubernetes 服务域标识在主机名中的下标。
     */
    private static final int SERVICE_DOMAIN_INDEX = 3;
    /**
     * 只有服务域标识匹配时才缩短主机名。
     */
    private static final String SERVICE_DOMAIN = "svc";


    public static final AttributeKey<Boolean> IS_RECONNECT = AttributeKey.newInstance("easy4j.is.reconnect");


    private ChannelUtils() {
        throw new IllegalStateException(ChannelUtils.class.getName());
    }

    /**
     * get local address
     *
     * @param channel channel
     * @return local address
     */
    public static String getLocalAddress(Channel channel) {
        return getHost(((InetSocketAddress) channel.localAddress()).getAddress());
    }

    /**
     * 容器中尝试还原服务域名，其他环境直接使用 IP 地址。
     *
     * @param inetAddress 待解析的网络地址，可为空
     * @return 通道使用的主机名，地址为空则返回空值
     */
    public static String getHost(InetAddress inetAddress) {
        if (inetAddress != null) {
            if (KubernetesUtils.isKubernetesMode()) {
                String canonicalHost = inetAddress.getCanonicalHostName();
                String[] items = canonicalHost.split("\\.");
                if (items.length == SERVICE_HOST_PARTS && SERVICE_DOMAIN.equals(items[SERVICE_DOMAIN_INDEX])) {
                    return items[0] + SP.DOT + items[1];
                }
                return canonicalHost;
            }
            return inetAddress.getHostAddress();
        }
        return null;
    }

    /**
     * get remote address
     *
     * @param channel channel
     * @return remote address
     */
    public static String getRemoteAddress(Channel channel) {
        return toAddress(channel).getAddress();
    }

    /**
     * channel to address
     *
     * @param channel channel
     * @return address
     */
    public static Host toAddress(Channel channel) {
        InetSocketAddress socketAddress = ((InetSocketAddress) channel.remoteAddress());
        if (socketAddress == null) {
            return Host.EMPTY;
        }
        return new Host(getHost(socketAddress.getAddress()), socketAddress.getPort());
    }


    /**
     * 判断是否需要重连
     * @param ctx channel 上下文
     * @return Boolean
     */
    public static Boolean isNeedReconnect(ChannelHandlerContext ctx){
        Boolean isNeedConnect = true;
        if (ctx.channel().hasAttr(ChannelUtils.IS_RECONNECT)) {
            isNeedConnect = ctx.channel().attr(ChannelUtils.IS_RECONNECT).get();
        }
        return isNeedConnect;
    }
}
