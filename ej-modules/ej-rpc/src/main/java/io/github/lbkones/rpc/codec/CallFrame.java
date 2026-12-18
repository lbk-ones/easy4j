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
package io.github.lbkones.rpc.codec;

import io.github.lbkones.rpc.domain.RpcCallMetadata;
import io.github.lbkones.rpc.domain.RpcRequest;
import io.github.lbkones.rpc.enums.SerializableType;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/**
 * V1 调用帧。请求体先写序列化 ID、服务版本和客户端包版本，再写业务负载。
 * 响应体只写序列化 ID 和负载，框架错误帧固定按 JSON 读取。
 */
public final class CallFrame {
    /**
     * 线上使用固定编号标识 Kryo，枚举声明顺序不影响协议。
     */
    private static final byte KRYO_ID = 1;
    /**
     * Hessian 使用历史协议中的 HESSION 编号。
     */
    private static final byte HESSION_ID = 2;
    /**
     * Jackson 对应的序列化编号。
     */
    private static final byte JACKSON_ID = 3;
    /**
     * 响应仅包含一个固定的序列化编号，紧跟业务负载。
     */
    private static final int RESPONSE_PREFIX_BYTES = Byte.BYTES;
    /**
     * 请求还要分别写入服务版本与客户端版本的单字节长度。
     */
    private static final int REQUEST_PREFIX_BYTES = Byte.BYTES + Byte.BYTES + Byte.BYTES;

    /**
     * 支持的元数据字段长度，单位为 UTF-8 字节。
     */
    private static final int MAX_TEXT_BYTES = 128;

    private CallFrame() {
    }

    /**
     * 写入一次请求的固定元数据和已序列化负载。
     */
    public static byte[] request(RpcRequest request, SerializableType type, byte[] payload) {
        byte[] version = text(RpcCallMetadata.version(request));
        byte[] clientVersion = text(RpcCallMetadata.packageVersion());
        return ByteBuffer.allocate(REQUEST_PREFIX_BYTES + version.length + clientVersion.length + payload.length)
                .put(id(type)).put((byte) version.length).put(version)
                .put((byte) clientVersion.length).put(clientVersion).put(payload).array();
    }

    /**
     * 先读取固定元数据，调用方可在反序列化业务负载前检查序列化能力。
     */
    public static Request readRequest(byte[] body) {
        ByteBuffer buffer = ByteBuffer.wrap(body);
        SerializableType type = type(buffer.get());
        return new Request(type, readText(buffer), readText(buffer), remaining(buffer));
    }

    /**
     * 将序列化 ID 放在响应体首字节，允许同一连接并发使用不同方式。
     */
    public static byte[] response(SerializableType type, byte[] payload) {
        return ByteBuffer.allocate(RESPONSE_PREFIX_BYTES + payload.length).put(id(type)).put(payload).array();
    }

    /**
     * 从响应前缀读取实际的序列化方式。
     */
    public static SerializableType responseType(byte[] frame) {
        return type(frame[0]);
    }

    /**
     * 取去除固定前缀后的响应负载。
     */
    public static byte[] responsePayload(byte[] frame) {
        return remaining(ByteBuffer.wrap(frame, RESPONSE_PREFIX_BYTES, frame.length - RESPONSE_PREFIX_BYTES));
    }

    /**
     * 按显式分配的 ID 编码，避免枚举顺序改变线上约定。
     */
    private static byte id(SerializableType type) {
        return switch (type) {
            case KRYO -> KRYO_ID;
            case HESSION -> HESSION_ID;
            case JACKSON -> JACKSON_ID;
            default -> throw new IllegalArgumentException("Unsupported RPC serialization: " + type);
        };
    }

    /**
     * 保留未知 ID 供服务端返回不支持的结构化错误。
     */
    private static SerializableType type(byte id) {
        return switch (id) {
            case KRYO_ID -> SerializableType.KRYO;
            case HESSION_ID -> SerializableType.HESSION;
            case JACKSON_ID -> SerializableType.JACKSON;
            default -> null;
        };
    }

    /**
     * 编码有长度上限的元数据字段。
     */
    private static byte[] text(String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_TEXT_BYTES) {
            throw new IllegalArgumentException("RPC metadata field exceeds " + MAX_TEXT_BYTES + " bytes");
        }
        return bytes;
    }

    /**
     * 校验长度前缀后读取 UTF-8 字段。
     */
    private static String readText(ByteBuffer input) {
        int length = Byte.toUnsignedInt(input.get());
        if (length > MAX_TEXT_BYTES || length > input.remaining()) {
            throw new IllegalArgumentException("Invalid RPC metadata length: " + length);
        }
        byte[] value = new byte[length];
        input.get(value);
        return new String(value, StandardCharsets.UTF_8);
    }

    /**
     * 复制剩余负载，避免元数据缓冲区影响解码。
     */
    private static byte[] remaining(ByteBuffer buffer) {
        byte[] payload = new byte[buffer.remaining()];
        buffer.get(payload);
        return payload;
    }

    /**
     * 已抽取固定前缀的请求帧。
     *
     * @param serialization 调用选定的序列化器，未知 ID 时为空
     * @param serviceVersion 请求的服务版本
     * @param clientVersion 消费者包版本
     * @param payload 未解码的业务负载
     */
    public record Request(SerializableType serialization, String serviceVersion, String clientVersion, byte[] payload) {
    }
}
