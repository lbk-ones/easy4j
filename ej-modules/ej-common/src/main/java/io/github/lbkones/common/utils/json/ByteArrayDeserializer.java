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
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

import java.nio.charset.StandardCharsets;

/**
 * 将公共 JSON 的字符串字段还原为 UTF-8 文本字节。无状态，可在多个请求间共享。
 */
final class ByteArrayDeserializer extends ValueDeserializer<byte[]> {

    /**
     * 读取当前标量，解析器的生命周期由映射器管理。
     *
     * @param parser 已定位到目标值的解析器
     * @param context 当前反序列化上下文
     * @return UTF-8 文本字节，无法表示为文本时返回 null
     * @throws JacksonException 字段读取失败
     */
    @Override
    public byte[] deserialize(JsonParser parser, DeserializationContext context) {
        String value = parser.getValueAsString();
        return value == null ? null : value.getBytes(StandardCharsets.UTF_8);
    }
}
