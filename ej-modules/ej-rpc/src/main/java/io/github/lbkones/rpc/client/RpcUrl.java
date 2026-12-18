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
package io.github.lbkones.rpc.client;

import io.github.lbkones.rpc.domain.RpcCallMetadata;
import io.github.lbkones.rpc.enums.SerializableType;
import io.github.lbkones.rpc.protocol.HttpRpcProtocol;
import io.github.lbkones.rpc.protocol.RpcProtocols;
import io.github.lbkones.rpc.utils.Host;
import io.github.lbkones.pure.text.SP;

import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;

/**
 * 标准 RPC URL 的不可变调用描述。主机为空时按服务名发现或在当前进程调用。
 *
 * @param protocol 传输协议
 * @param host 直连地址
 * @param service 目标服务名
 * @param version 目标服务版本
 * @param serialization 显式选择的序列化方式
 * @param timeoutMillis 调用总预算，零表示沿用全局配置
 * @param retryMaxCount 额外重试次数，空值表示沿用全局配置
 * @param broadcast 是否调用全部匹配节点
 * @param broadcastAsync 是否异步广播
 */
public record RpcUrl(String protocol, Host host, String service, String version, SerializableType serialization,
                     long timeoutMillis, Integer retryMaxCount, boolean broadcast, boolean broadcastAsync) {
    /**
     * 发现服务或直接调用时的服务名。
     */
    private static final String SERVICE = "service";
    /**
     * 精确匹配的服务版本。
     */
    private static final String VERSION = "version";
    /**
     * 调用的序列化方式。
     */
    private static final String SERIALIZATION = "serialization";
    /**
     * 单次调用的超时时间，单位为毫秒。
     */
    private static final String TIMEOUT_MILLIS = "timeoutMillis";
    /**
     * 发送失败时的重试次数上限。
     */
    private static final String RETRY_MAX_COUNT = "retryMaxCount";
    /**
     * 请求是否发送至所有可用实例。
     */
    private static final String BROADCAST = "broadcast";
    /**
     * 广播是否采用异步提交方式。
     */
    private static final String BROADCAST_ASYNC = "broadcastAsync";
    /**
     * URI 中对空格的百分号编码。
     */
    private static final String ENCODED_SPACE = "%20";

    /**
     * 本地进程的调用协议。
     */
    public static final String INJVM = "injvm";

    /**
     * 支持的查询参数白名单。
     */
    private static final Set<String> PARAMETERS = Set.of(
            SERVICE, VERSION, SERIALIZATION, TIMEOUT_MILLIS, RETRY_MAX_COUNT, BROADCAST, BROADCAST_ASYNC);

    /**
     * 解析工具入口使用的 URL。
     */
    public static RpcUrl parse(String url, String defaultProtocol) {
        if (url == null || url.isBlank()) {
            throw new IllegalArgumentException("RPC URL is empty");
        }
        return resolve(url, "", defaultProtocol, null, null, null, 0, null, false, false);
    }

    /**
     * 校验协议冲突，将注解默认值和 URL 查询参数合并为完整描述。
     */
    public static RpcUrl resolve(String url, String explicitProtocol, String defaultProtocol, String service,
                                 String version, String serialization, long timeout, Integer retries,
                                 boolean broadcast, boolean async) {
        String raw = url == null ? "" : url.trim();
        int scheme = raw.indexOf(RpcProtocols.SCHEME_SEPARATOR);
        int query = raw.indexOf('?');
        boolean hasScheme = scheme >= 0 && (query < 0 || scheme < query);
        if (hasScheme && explicitProtocol != null && !explicitProtocol.isBlank()) {
            throw new IllegalArgumentException("RPC protocol and URL scheme cannot both be specified");
        }
        String protocol = RpcProtocols.normalize(nonBlank(explicitProtocol, defaultProtocol));
        Host host = null;
        Map<String, String> parameters = Map.of();
        if (!raw.isEmpty()) {
            if (!hasScheme && !raw.contains(SP.QUESTION_MARK) && !raw.contains(SP.SLASH)) {
                /*
                 * 保留旧版裸地址，包括旧注册数据采用的未加方括号 IPv6。
                 */
                host = new Host(raw);
            } else {
                URI uri = URI.create(hasScheme ? raw : protocol + RpcProtocols.SCHEME_SEPARATOR + raw);
                protocol = RpcProtocols.normalize(uri.getScheme());
                if (uri.getRawUserInfo() != null || uri.getRawFragment() != null) {
                    throw new IllegalArgumentException("RPC URL cannot contain user info or a fragment");
                }
                parameters = parseParameters(uri.getRawQuery());
                String path = uri.getPath();
                if (uri.getRawAuthority() != null) {
                    if (!path.isEmpty() && !(RpcProtocols.HTTP.equals(protocol) && HttpRpcProtocol.PATH.equals(path))) {
                        throw new IllegalArgumentException("Invalid direct RPC URL path: " + path);
                    }
                    host = new Host(uri.getRawAuthority());
                } else {
                    if (path == null || path.length() <= SP.SLASH.length() || parameters.containsKey(SERVICE)) {
                        throw new IllegalArgumentException("RPC discovery URL requires a service path");
                    }
                    service = path.substring(SP.SLASH.length());
                }
            }
        }
        if (!INJVM.equals(protocol)) {
            RpcProtocols.get(protocol);
        }
        service = parameters.getOrDefault(SERVICE, service);
        if (((service == null || service.isBlank()) && host == null)
                || (service != null && service.contains(SP.SLASH))) {
            throw new IllegalArgumentException("RPC URL requires a valid service name");
        }
        version = RpcCallMetadata.normalizeVersion(parameters.getOrDefault(VERSION, version));
        serialization = parameters.getOrDefault(SERIALIZATION, serialization);
        SerializableType type = serialization == null || serialization.isBlank()
                ? null : RpcCallMetadata.parseSerialization(serialization);
        if (RpcProtocols.HTTP.equals(protocol) && type != null && type != SerializableType.JACKSON) {
            throw new IllegalArgumentException("HTTP RPC requires jackson serialization");
        }
        if (INJVM.equals(protocol) && (host != null || type != null)) {
            throw new IllegalArgumentException("injvm requires a local service and does not use serialization");
        }
        timeout = parameters.containsKey(TIMEOUT_MILLIS) ? Long.parseLong(parameters.get(TIMEOUT_MILLIS)) : timeout;
        if (timeout < 0 || (timeout == 0 && parameters.containsKey(TIMEOUT_MILLIS))) {
            throw new IllegalArgumentException("RPC timeoutMillis must be positive");
        }
        if (parameters.containsKey(RETRY_MAX_COUNT)) {
            retries = Integer.valueOf(parameters.get(RETRY_MAX_COUNT));
        }
        if (retries != null && retries < 0) {
            throw new IllegalArgumentException("RPC retryMaxCount must be nonnegative");
        }
        broadcast = flag(parameters, BROADCAST, broadcast);
        async = flag(parameters, BROADCAST_ASYNC, async);
        if ((async && !broadcast) || (broadcast && (host != null || INJVM.equals(protocol)))) {
            throw new IllegalArgumentException("RPC broadcast requires service discovery");
        }
        if (host != null) {
            host = new Host(protocol + RpcProtocols.SCHEME_SEPARATOR + host.getAddress());
        }
        return new RpcUrl(protocol, host, service, version, type, timeout, retries, broadcast, async);
    }

    /**
     * 读取 URL 查询字符串，拒绝未知、空值和重复参数。
     */
    private static Map<String, String> parseParameters(String query) {
        Map<String, String> result = new LinkedHashMap<>();
        if (query == null) {
            return result;
        }
        for (String pair : query.split(SP.AMPERSAND, -1)) {
            int separator = pair.indexOf('=');
            if (separator <= 0) {
                throw new IllegalArgumentException("Invalid RPC URL query parameter");
            }
            String key = URLDecoder.decode(pair.substring(0, separator), StandardCharsets.UTF_8);
            String value = URLDecoder.decode(pair.substring(separator + 1), StandardCharsets.UTF_8);
            if (!PARAMETERS.contains(key) || value.isBlank() || result.putIfAbsent(key, value) != null) {
                throw new IllegalArgumentException("Invalid or duplicate RPC URL parameter: " + key);
            }
        }
        return result;
    }

    /**
     * 解析布尔参数，拒绝拼写错误导致的隐式降级。
     */
    private static boolean flag(Map<String, String> parameters, String key, boolean fallback) {
        return switch (parameters.getOrDefault(key, Boolean.toString(fallback))) {
            case SP.TRUE -> true;
            case SP.FALSE -> false;
            default -> throw new IllegalArgumentException("Invalid RPC boolean parameter: " + key);
        };
    }

    /**
     * 补全 Spring 根据本地导出推断的服务名。
     */
    public RpcUrl withService(String service) {
        return new RpcUrl(protocol, host, service, version, serialization, timeoutMillis, retryMaxCount,
                broadcast, broadcastAsync);
    }

    /**
     * 表示调用目标变为当前进程中的同版本导出。
     */
    public RpcUrl local() {
        if (serialization != null || broadcast) {
            throw new IllegalArgumentException("Local RPC does not use serialization or broadcast");
        }
        return new RpcUrl(INJVM, null, service, version, null, timeoutMillis, retryMaxCount, false, false);
    }

    /**
     * 生成规范 URL，可交给同一个解析器再次读取。
     */
    @Override
    public String toString() {
        StringJoiner query = new StringJoiner(SP.AMPERSAND);
        if (host != null && service != null && !service.isBlank()) {
            query.add(SERVICE + SP.EQUALS + encode(service));
        }
        query.add(VERSION + SP.EQUALS + encode(version));
        if (serialization != null) {
            query.add(SERIALIZATION + SP.EQUALS + (serialization == SerializableType.HESSION
                    ? RpcCallMetadata.HESSIAN_NAME : serialization.name().toLowerCase(Locale.ROOT)));
        }
        if (timeoutMillis > 0) {
            query.add(TIMEOUT_MILLIS + SP.EQUALS + timeoutMillis);
        }
        if (retryMaxCount != null) {
            query.add(RETRY_MAX_COUNT + SP.EQUALS + retryMaxCount);
        }
        if (broadcast) {
            query.add(BROADCAST + SP.EQUALS + SP.TRUE)
                    .add(BROADCAST_ASYNC + SP.EQUALS + broadcastAsync);
        }
        return protocol + RpcProtocols.SCHEME_SEPARATOR + (host == null ? SP.SLASH + encode(service) : host.getAddress()) + SP.QUESTION_MARK + query;
    }

    /**
     * 统一编码路径段及查询值，使用百分号表示空格。
     */
    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace(SP.PLUS, ENCODED_SPACE);
    }

    /**
     * 取非空配置值。
     */
    private static String nonBlank(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}
