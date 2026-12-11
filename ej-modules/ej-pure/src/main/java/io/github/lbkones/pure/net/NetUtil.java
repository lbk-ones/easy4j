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

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 提供本机地址枚举和 IPv4 地址运算。纯地址运算只处理输入文本，本机地址枚举读取操作系统网络接口。
 */
public final class NetUtil {

    /**
     * 通过静态方法使用网络工具。
     *
     */
    private NetUtil() {

    }

    /**
     * 枚举本机非环回接口的 IPv4 地址，按接口返回顺序去重。
     *
     * @return 可修改的 IPv4 地址集合
     */
    public static Set<String> localIpv4s() {
        Set<String> addresses = new LinkedHashSet<>();
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            if (interfaces != null) {
                for (NetworkInterface network : Collections.list(interfaces)) {
                    for (InetAddress address : Collections.list(network.getInetAddresses())) {
                        if (address instanceof Inet4Address && !address.isLoopbackAddress()) {
                            addresses.add(address.getHostAddress());
                        }
                    }
                }
            }
            return addresses;
        } catch (SocketException failure) {
            throw new IllegalStateException("无法枚举本机网络接口", failure);
        }
    }

    /**
     * 按 JDK 的本机主机名解析规则读取地址，解析失败时使用环回地址。
     *
     * @return 可用的本机地址
     */
    public static InetAddress getLocalhost() {
        try {
            return InetAddress.getLocalHost();
        } catch (UnknownHostException ignored) {
            return InetAddress.getLoopbackAddress();
        }
    }

    /**
     * 取得本机地址的数字文本表示。
     *
     * @return 本机地址文本
     */
    public static String getLocalhostStr() {
        return getLocalhost().getHostAddress();
    }

    /**
     * 检查端口是否落在可表示的 TCP 或 UDP 端口范围。
     *
     * @param port 待检查端口，零表示从系统分配
     * @return 在 0 至 65535 之间时返回 true
     */
    public static boolean isValidPort(int port) {
        return port >= 0 && port <= 65535;
    }

    /**
     * 校验四段十进制 IPv4 地址。
     *
     * @param address 待检查地址，可为空
     * @return 格式合法时返回 true
     */
    public static boolean isIpv4(String address) {
        return parseIpv4(address) >= 0;
    }

    /**
     * 将标准 IPv4 文本转换为无符号 32 位地址值。
     *
     * @param address 非空点分十进制 IPv4 地址
     * @return 0 至 4294967295 的地址值
     * @throws IllegalArgumentException 格式无效时抛出
     */
    public static long ipv4ToLong(String address) {
        long value = parseIpv4(address);
        if (value < 0) {
            throw new IllegalArgumentException("无效 IPv4 地址 " + address);
        }
        return value;
    }

    /**
     * 将无符号 32 位值转换为点分十进制文本。
     *
     * @param address 0 至 4294967295 的地址值
     * @return IPv4 地址文本
     * @throws IllegalArgumentException 地址值超出 32 位范围时抛出
     */
    public static String longToIpv4(long address) {
        if (address < 0 || address > 0xffff_ffffL) {
            throw new IllegalArgumentException("地址超出 IPv4 范围 " + address);
        }
        return (address >>> 24) + "." + ((address >>> 16) & 255) + "." + ((address >>> 8) & 255)
                + "." + (address & 255);
    }

    /**
     * 判断 IPv4 地址是否位于指定的 CIDR 网段。
     *
     * @param address 非空 IPv4 地址
     * @param cidr 非空网段，前缀长度为 0 至 32
     * @return 属于网段时返回 true
     */
    public static boolean isInRange(String address, String cidr) {
        int separator = cidr.indexOf('/');
        if (separator <= 0) {
            throw new IllegalArgumentException("无效 IPv4 网段 " + cidr);
        }
        int prefix = Integer.parseInt(cidr, separator + 1, cidr.length(), 10);
        if (prefix < 0 || prefix > 32) {
            throw new IllegalArgumentException("IPv4 网段前缀超出范围 " + prefix);
        }
        long value = ipv4ToLong(address);
        long network = ipv4ToLong(cidr.substring(0, separator));
        return (value >>> (32 - prefix)) == (network >>> (32 - prefix));
    }

    /**
     * 单次扫描四段地址，校验段位数和取值范围，避免拆分字符串。
     *
     * @param address 地址文本，可为空
     * @return 地址值，格式无效时返回 -1
     */
    private static long parseIpv4(String address) {
        if (address == null || address.length() < 7 || address.length() > 15) {
            return -1;
        }
        long result = 0;
        int parts = 0;
        int digits = 0;
        int part = 0;
        for (int index = 0; index < address.length(); index++) {
            char value = address.charAt(index);
            if (value == '.') {
                if (digits == 0 || ++parts >= 4) {
                    return -1;
                }
                result = (result << 8) | part;
                digits = 0;
                part = 0;
            } else {
                int digit = value - '0';
                part = part * 10 + digit;
                if (digit < 0 || digit > 9 || ++digits > 3 || part > 255) {
                    return -1;
                }
            }
        }
        return parts == 3 && digits > 0 ? (result << 8) | part : -1;
    }

}
