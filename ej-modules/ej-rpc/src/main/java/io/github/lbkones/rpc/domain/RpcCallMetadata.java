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
package io.github.lbkones.rpc.domain;

import io.github.lbkones.rpc.enums.SerializableType;
import io.github.lbkones.rpc.protocol.RpcProtocols;
import io.github.lbkones.pure.text.SP;

import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.Properties;
import java.util.regex.Pattern;

/**
 * 单次调用的服务版本、框架包版本和序列化配置。
 */
public final class RpcCallMetadata {
    /**
     * 服务版本号允许的最大字符数。
     */
    private static final int MAX_VERSION_LENGTH = 64;
    /**
     * URL 对外输出的 Hessian 规范名称。
     */
    public static final String HESSIAN_NAME = "hessian";
    /**
     * 旧配置沿用枚举原有拼写，解析时需兼容。
     */
    private static final String LEGACY_HESSION_NAME = "hession";
    /**
     * 配置和 URL 中使用的 Kryo 名称。
     */
    private static final String KRYO_NAME = "kryo";
    /**
     * 配置和 URL 中使用的 Jackson 名称。
     */
    private static final String JACKSON_NAME = "jackson";
    /**
     * 构建阶段生成的 RPC 包版本文件路径。
     */
    private static final String PACKAGE_RESOURCE = "/META-INF/easy4j-rpc.properties";
    /**
     * 构建资源中的版本属性名。
     */
    private static final String VERSION_PROPERTY = "version";
    /**
     * 未打包或缺少版本资源时用于观测的占位值。
     */
    private static final String UNKNOWN_VERSION = "unknown";

    /**
     * 未显式指定服务版本时的匹配值。
     */
    public static final String DEFAULT_VERSION = "1.0.0";

    /**
     * 框架保留的服务探测名称。
     */
    public static final String ECHO = "easy4j.echo";

    /**
     * 目标服务版本的附件键。
     */
    private static final String VERSION = "$e4j.serviceVersion";

    /**
     * 客户端包版本的附件键。
     */
    private static final String CLIENT_VERSION = "$e4j.clientVersion";

    /**
     * 序列化方式的附件键。
     */
    private static final String SERIALIZATION = "$e4j.serialization";

    /**
     * 支持三段式版本及可选的预发行、构建标识。
     */
    private static final Pattern VERSION_FORMAT = Pattern.compile(
            "[0-9]+[.][0-9]+[.][0-9]+(?:-[0-9A-Za-z.-]+)?(?:[+][0-9A-Za-z.-]+)?");

    /**
     * 当前包版本，在类加载时读取一次。
     */
    private static final String PACKAGE_VERSION = loadPackageVersion();

    private RpcCallMetadata() {
    }

    /**
     * 校验版本文本并补全默认值。
     */
    public static String normalizeVersion(String version) {
        if (version == null || version.isBlank()) {
            return DEFAULT_VERSION;
        }
        if (version.length() > MAX_VERSION_LENGTH || !VERSION_FORMAT.matcher(version).matches()) {
            throw new IllegalArgumentException("Invalid RPC service version: " + version);
        }
        return version;
    }

    /**
     * 解析序列化名称，仅接受模块实际实现的类型。
     */
    public static SerializableType parseSerialization(String value) {
        return switch (value.toLowerCase(Locale.ROOT)) {
            case KRYO_NAME -> SerializableType.KRYO;
            case HESSIAN_NAME, LEGACY_HESSION_NAME -> SerializableType.HESSION;
            case JACKSON_NAME -> SerializableType.JACKSON;
            default -> throw new IllegalArgumentException("Unsupported RPC serialization: " + value);
        };
    }

    /**
     * 计算内置协议实际使用的序列化方式，供发现阶段匹配节点。
     */
    public static SerializableType effectiveSerialization(String protocol, SerializableType requested, SerializableType configured) {
        if (requested != null) {
            return requested;
        }
        if (RpcProtocols.EASY4J.equals(protocol)) {
            return configured;
        }
        return RpcProtocols.HTTP.equals(protocol) ? SerializableType.JACKSON : null;
    }

    /**
     * 为请求填充调用版本和可选的序列化覆盖值。
     */
    public static void apply(RpcRequest request, String version, SerializableType serialization) {
        request.patchAttachmentValue(VERSION, normalizeVersion(version));
        request.patchAttachmentValue(CLIENT_VERSION, PACKAGE_VERSION);
        if (serialization != null) {
            request.patchAttachmentValue(SERIALIZATION, serialization.name());
        } else {
            request.getAttachment().remove(SERIALIZATION);
        }
    }

    /**
     * 为直接使用传输 API 的调用补齐元数据，保留调用者已指定的选项。
     */
    public static void ensure(RpcRequest request) {
        apply(request, version(request), serialization(request));
    }

    /**
     * 在服务端使用帧中校验过的元数据覆盖负载附件。
     */
    public static void fromWire(RpcRequest request, String version, String clientVersion, SerializableType serialization) {
        request.patchAttachmentValue(VERSION, normalizeVersion(version));
        request.patchAttachmentValue(CLIENT_VERSION, clientVersion);
        request.patchAttachmentValue(SERIALIZATION, serialization.name());
    }

    /**
     * 取得服务端需要精确匹配的版本。
     */
    public static String version(RpcRequest request) {
        return normalizeVersion(request.takeAttachmentValue(VERSION));
    }

    /**
     * 取得客户端包版本。
     */
    public static String clientVersion(RpcRequest request) {
        return request.takeAttachmentValue(CLIENT_VERSION);
    }

    /**
     * 取得本次调用显式选择的序列化方式。
     */
    public static SerializableType serialization(RpcRequest request) {
        String value = request.takeAttachmentValue(SERIALIZATION);
        return value == null ? null : parseSerialization(value);
    }

    /**
     * 返回本模块所属的 Maven 包版本。
     */
    public static String packageVersion() {
        return PACKAGE_VERSION;
    }

    /**
     * 读取专用构建资源，支持 IDE 直接运行时的清晰回退。
     */
    private static String loadPackageVersion() {
        try (InputStream input = RpcCallMetadata.class.getResourceAsStream(PACKAGE_RESOURCE)) {
            if (input != null) {
                Properties properties = new Properties();
                properties.load(input);
                String version = properties.getProperty(VERSION_PROPERTY);
                if (version != null && !version.isBlank() && !version.startsWith(SP.DOLLAR_LEFT_BRACE)) {
                    return version;
                }
            }
        } catch (IOException ignored) {
            /*
             * 包版本只用于观测，资源读取错误不阻断 RPC 调用。
             */
        }
        return UNKNOWN_VERSION;
    }
}
