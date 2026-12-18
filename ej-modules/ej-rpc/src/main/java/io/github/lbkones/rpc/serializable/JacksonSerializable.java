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
package io.github.lbkones.rpc.serializable;

import io.github.lbkones.common.utils.json.JacksonFormats;
import io.github.lbkones.rpc.exception.RpcException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.lang.reflect.Type;

/**
 * 编解码 RPC 的 Jackson 3 帧。映射器由序列化器持有，初始化后可在网络线程间共享。
 * 无类型小数保留 BigDecimal 精度，二进制字段由 Jackson 按 Base64 双向处理。
 */
public class JacksonSerializable implements ISerializable {

    private final JsonMapper mapper = JacksonFormats.jsonBuilder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .build();

    /**
     * 直接写出 UTF-8 帧，保留请求与响应中的空属性。
     *
     * @param object 待发送的报文，可为空
     * @return 报文字节，空引用表示无报文
     * @throws RpcException JSON 编码失败，保留原始异常
     */
    @Override
    public byte[] serializable(Object object) {
        if (object == null) {
            return null;
        }
        try {
            return mapper.writeValueAsBytes(object);
        } catch (JacksonException e) {
            throw new RpcException("RPC JSON 编码失败", e);
        }
    }

    /**
     * 从字节帧直接绑定目标类型，拒绝不完整或含多个根值的报文。
     *
     * @param object 待解析的报文字节
     * @param tClass 请求或响应类型
     * @param <T> 目标类型
     * @return 解码结果，JSON null 可返回空引用
     * @throws RpcException JSON 格式错误或无法绑定到目标类型
     */
    @Override
    public <T> T deserializable(byte[] object, Class<T> tClass) {
        try {
            return mapper.readValue(object, tClass);
        } catch (JacksonException e) {
            throw new RpcException("RPC JSON 解码失败", e);
        }
    }

    /**
     * 按服务方法声明的泛型将反序列化后的参数或结果转换为业务值。
     *
     * @param value 待转换的数据，可为空
     * @param type 方法声明的目标类型
     * @return 目标对象，空值、void 或 Object 声明原样返回
     * @throws IllegalArgumentException 目标类型无法接收当前值
     */
    public Object convert(Object value, Type type) {
        if (value == null || type == void.class || type == Object.class) {
            return value;
        }
        return mapper.convertValue(value, mapper.constructType(type));
    }
}
