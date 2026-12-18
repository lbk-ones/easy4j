/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements. See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"), you may not use this file except in compliance with
 * the License. You may obtain a copy of the License at
 *
 *    http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.lbkones.registry;

import io.github.lbkones.pure.net.NetUtil;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;
import lombok.Getter;

import java.io.Serializable;
import java.net.URI;
import java.util.Locale;
import java.util.Objects;

/**
 * 表示注册路径中的主机和端口。解析时保留可选的传输协议，生成注册键和比较实例时只使用主机和端口。
 * 允许读取历史未加方括号的 IPv6 注册值，写入时统一补齐方括号。
 */
@Getter
public class RegistryAddress implements Serializable {

    /**
     * 传输协议与主机部分之间的分隔符。解析时按实际长度跳过，展示地址时复用相同格式。
     */
    private static final String SCHEME_SEPARATOR = SP.COLON + SP.SLASH + SP.SLASH;

    private String ip;
    private int port;
    private String protocol;

    /**
     * 供序列化框架和子类构造空地址，空地址不能发布为服务实例。
     */
    protected RegistryAddress() {
    }

    /**
     * 根据已分离的主机和端口创建地址，允许在绑定前临时使用零端口。
     *
     * @param ip 主机名、IPv4 或带可选方括号的 IPv6 地址，不能为空
     * @param port 监听端口，发布前应在 1 至 65535 之间
     * @throws NullPointerException 未提供主机地址
     */
    public RegistryAddress(String ip, int port) {
        this.ip = StrUtil.unWrap(Objects.requireNonNull(ip, "ip"), SP.LEFT_SQ_BRACKET, SP.RIGHT_SQ_BRACKET);
        this.port = port;
    }

    /**
     * 解析单个实例地址，拒绝包含凭据、路径、参数或无效端口的 URI。
     *
     * @param address 非空的主机与端口，可携带协议前缀
     * @throws IllegalArgumentException 地址格式无效
     */
    public RegistryAddress(String address) {
        int scheme = address.indexOf(SCHEME_SEPARATOR);
        String authority = scheme < 0 ? address : address.substring(scheme + SCHEME_SEPARATOR.length());
        /*
         * 旧注册记录使用最后一个冒号分隔端口。仅对无协议的历史地址补齐 IPv6 括号。
         */
        int colon = authority.lastIndexOf(SP.COLON);
        if (colon <= 0) {
            throw new IllegalArgumentException("无效的注册地址 " + address);
        }
        if (scheme < 0 && authority.indexOf(SP.COLON) < colon && !authority.startsWith(SP.LEFT_SQ_BRACKET)) {
            authority = SP.LEFT_SQ_BRACKET + authority.substring(0, colon)
                    + SP.RIGHT_SQ_BRACKET + authority.substring(colon);
        }
        /*
         * 未声明协议的历史地址只在 URI 解析期间补齐默认协议。注册节点必须已绑定实际端口，
         * 排除网络工具允许的系统自动分配端口零值。
         */
        String uriScheme = scheme < 0 ? SysConstant.RPC_PROTOCOL_EASY4J : address.substring(0, scheme);
        URI uri = URI.create(uriScheme + SCHEME_SEPARATOR + authority);
        int parsedPort = uri.getPort();
        if (uri.getHost() == null || parsedPort == 0 || !NetUtil.isValidPort(parsedPort) || uri.getUserInfo() != null
                || uri.getQuery() != null || uri.getFragment() != null || !uri.getPath().isEmpty()) {
            throw new IllegalArgumentException("无效的注册地址 " + address);
        }
        ip = StrUtil.unWrap(uri.getHost(), SP.LEFT_SQ_BRACKET, SP.RIGHT_SQ_BRACKET);
        port = parsedPort;
        protocol = scheme < 0 ? null : uri.getScheme().toLowerCase(Locale.ROOT);
    }

    /**
     * 输出可用作注册路径末段的标准地址。
     *
     * @return 不带协议的主机和端口
     */
    public String getAddress() {
        String host = ip != null && ip.contains(SP.COLON) ? SP.LEFT_SQ_BRACKET + ip + SP.RIGHT_SQ_BRACKET : ip;
        return host + SP.COLON + port;
    }

    /**
     * 按监听地址判断两个实例是否相同，忽略协议前缀。
     *
     * @param value 待比较的对象，可为空
     * @return 主机与端口均相同时为真
     */
    @Override
    public boolean equals(Object value) {
        if (this == value) {
            return true;
        }
        if (!(value instanceof RegistryAddress host)) {
            return false;
        }
        return port == host.port && Objects.equals(ip, host.ip);
    }

    /**
     * 按实例标识计算散列值，协议变化不改变同一监听地址的键。
     *
     * @return 主机与端口的组合散列值
     */
    @Override
    public int hashCode() {
        return Objects.hash(ip, port);
    }

    /**
     * 格式化供调用方展示和直连使用的地址。
     *
     * @return 解析时提供协议则包含协议前缀，否则只包含主机和端口
     */
    @Override
    public String toString() {
        return protocol == null ? getAddress() : protocol + SCHEME_SEPARATOR + getAddress();
    }
}
