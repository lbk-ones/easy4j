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
package io.github.lbkones.common.utils.json;

import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;

import java.nio.charset.StandardCharsets;

/**
 * 将业务 JSON 中的文本字节写为 UTF-8 字符串。无状态，供公共映射器共享。
 * 任意二进制数据应使用 RPC 的 Base64 或原生字节流。
 */
final class ByteArraySerializer extends ValueSerializer<byte[]> {

    /**
     * 将非空文本写入当前字段。空值由映射器按属性策略处理。
     *
     * @param value UTF-8 编码的文本字节
     * @param generator 映射器持有的输出流生成器
     * @param context 当前序列化上下文
     * @throws JacksonException 字段写入失败
     */
    @Override
    public void serialize(byte[] value, JsonGenerator generator, SerializationContext context) {
        generator.writeString(new String(value, StandardCharsets.UTF_8));
    }
}
