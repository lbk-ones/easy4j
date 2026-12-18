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
package io.github.lbkones.rpc.protocol;

import io.github.lbkones.rpc.exception.RpcException;
import io.github.lbkones.pure.system.SysConstant;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.ServiceLoader;

/**
 * 协议实现目录。首次访问时加载内置实现和 SPI 实现，后续查找复用同一批实例。
 * 名称按小写规范化，重复名称会导致加载失败。
 */
public final class RpcProtocols {
    /**
     * RPC 地址中分隔协议名与地址的固定字符。
     */
    public static final String SCHEME_SEPARATOR = "://";

    /**
     * 协议名遵守 URI 的 scheme 语法，匹配前统一转为小写。
     */
    private static final String SCHEME_PATTERN = "[a-z][a-z0-9+.-]*";

    public static final String EASY4J = SysConstant.RPC_PROTOCOL_EASY4J;
    public static final String HTTP = "http";

    private RpcProtocols() {
    }

    private static class Holder {
        static final Map<String, RpcProtocol> PROTOCOLS = load();

        private static Map<String, RpcProtocol> load() {
            Map<String, RpcProtocol> protocols = new LinkedHashMap<>();
            add(protocols, new Easy4jProtocol());
            add(protocols, new HttpRpcProtocol());
            ServiceLoader.load(RpcProtocol.class).forEach(protocol -> add(protocols, protocol));
            return protocols;
        }

        private static void add(Map<String, RpcProtocol> protocols, RpcProtocol protocol) {
            String name = normalize(protocol.name());
            if (!name.matches(SCHEME_PATTERN)) {
                throw new RpcException("Invalid RPC protocol name: " + name);
            }
            if (protocols.putIfAbsent(name, protocol) != null) {
                throw new RpcException("Duplicate RPC protocol: " + name);
            }
        }
    }

    public static String normalize(String name) {
        return name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
    }

    public static RpcProtocol get(String name) {
        RpcProtocol protocol = Holder.PROTOCOLS.get(normalize(name));
        if (protocol == null) {
            throw new RpcException("Unsupported RPC protocol: " + name);
        }
        return protocol;
    }
}
