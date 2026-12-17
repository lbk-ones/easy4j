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
package io.github.lbkones.pure.net;

import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;

/**
 * 将中间件连接简写拆成客户端可直接使用的地址和凭据。
 * 地址可以是 JDBC URL、服务 URL 或逗号分隔的节点列表。协议和认证方式由调用方决定。
 * 实例不可变，可跨线程读取。解析不访问网络，也不读取 Spring 环境或缓存凭据。
 *
 * @param url 去掉凭据的原始地址，未配置时为 null
 * @param username 用户名、访问键或 Sentinel 主节点名，未提供时为 null
 * @param password 密码、密钥或令牌，null 表示未提供，空串表示显式空密码
 */
public record ConnectionString(String url, String username, String password) {

    /**
     * 解析地址、地址@密码或地址@用户名:密码。无用户名且密码包含冒号时使用地址@:密码。
     * 密码按原文保留，允许包含后续的 @、冒号及空格，不进行 URL 解码。
     *
     * @param value 可为空的连接简写，地址两端的空白会被忽略
     * @return 解析结果，空白输入返回三个字段均为 null 的实例
     * @throws IllegalArgumentException 只传入凭据且没有地址
     */
    public static ConnectionString parse(String value) {
        if (StrUtil.isBlank(value)) {
            return new ConnectionString(null, null, null);
        }
        String input = value.stripLeading();
        int separator = input.indexOf(SP.AT);
        /*
         * Oracle Thin 和 OCI、Gauss 的 zenith 协议在数据库定位符前自带 @。
         * zenith 只跳过紧随协议的 @，避免吞掉普通地址末尾的简写凭据。
         */
        if (separator >= 0 && (StrUtil.startWithIgnoreCase(input, "jdbc:oracle:")
                || StrUtil.startWithIgnoreCase(input, "jdbc:zenith:@"))) {
            separator = input.indexOf(SP.AT, separator + 1);
        }
        if (separator < 0) {
            return new ConnectionString(input.stripTrailing(), null, null);
        }
        if (separator == 0) {
            throw new IllegalArgumentException("连接简写缺少地址");
        }
        String address = input.substring(0, separator).stripTrailing();
        String credentials = input.substring(separator + 1);
        if (credentials.isEmpty()) {
            return new ConnectionString(address, null, null);
        }
        int colon = credentials.indexOf(SP.COLON);
        if (colon < 0) {
            return new ConnectionString(address, null, credentials);
        }
        String user = credentials.substring(0, colon);
        return new ConnectionString(address, StrUtil.blankToDefault(user, null), credentials.substring(colon + 1));
    }

    /**
     * 从旧版分项配置补齐简写中缺少的凭据。显式空密码不能被默认密码覆盖。
     *
     * @param defaultUsername 未提供用户名时使用的值，可为空
     * @param defaultPassword 未提供密码时使用的值，可为空
     * @return 合并后的连接信息，原实例保持不变
     */
    public ConnectionString withDefaults(String defaultUsername, String defaultPassword) {
        return new ConnectionString(url, username == null ? defaultUsername : username,
                password == null ? defaultPassword : password);
    }

    /**
     * 从服务地址中读取第一个节点，跳过协议、后续节点和路径参数。
     * 只处理主机和端口形式的地址，不解释数据库驱动特有的定位符。
     *
     * @return 首个节点的主机和端口部分，未配置地址时为 null
     */
    private String firstNode() {
        if (url == null) {
            return null;
        }
        int scheme = url.indexOf("://");
        int start = scheme < 0 ? 0 : scheme + 3;
        int end = start;
        while (end < url.length() && ",/?#;".indexOf(url.charAt(end)) < 0) {
            end++;
        }
        return url.substring(start, end).strip();
    }

    /**
     * 取首个节点的主机名或 IP，去掉 IPv6 的方括号。
     *
     * @return 主机名或 IP，未配置地址时为 null
     */
    public String host() {
        String node = firstNode();
        if (node == null) {
            return null;
        }
        int bracket = node.indexOf(']');
        if (node.startsWith("[") && bracket > 0) {
            return node.substring(1, bracket);
        }
        int colon = node.indexOf(SP.COLON);
        return colon < 0 || colon != node.lastIndexOf(SP.COLON) ? node : node.substring(0, colon);
    }

    /**
     * 取首个节点的端口。IPv6 带端口时必须使用方括号，避免把地址末段当成端口。
     *
     * @param defaultPort 协议约定的缺省端口，由调用方指定
     * @return 显式端口，地址未设置、未写端口或端口无效时返回缺省端口
     */
    public int port(int defaultPort) {
        String node = firstNode();
        if (node == null) {
            return defaultPort;
        }
        int colon = node.lastIndexOf(SP.COLON);
        if (colon < 0 || (colon != node.indexOf(SP.COLON) && node.indexOf(']') != colon - 1)) {
            return defaultPort;
        }
        try {
            int port = Integer.parseInt(node, colon + 1, node.length(), 10);
            return port > 0 && NetUtil.isValidPort(port) ? port : defaultPort;
        } catch (NumberFormatException ignored) {
            return defaultPort;
        }
    }

    /**
     * 避免记录类型的默认输出将凭据或 URL 查询参数写入日志。
     *
     * @return 不含连接信息的固定描述
     */
    @Override
    public String toString() {
        return "ConnectionString[***]";
    }
}
