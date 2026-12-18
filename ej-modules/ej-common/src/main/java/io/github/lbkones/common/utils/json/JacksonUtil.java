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

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.lbkones.pure.text.StrUtil;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 使用 Jackson 3 读写 Easy4j JSON。公共工具忽略空属性，MVC 和加密报文保留空属性。
 * 映射器在类加载时构建，之后可由多线程共享。解析错误直接抛出 JacksonException。
 */
public final class JacksonUtil {

    /*
     * JSON 内的 byte[] 表示 UTF-8 文本。RPC 的任意二进制数据沿用 Jackson 的 Base64，
     * 因此文本编解码器只在此注册。两种空值策略共享其余配置，避免请求间互相修改。
     */
    private static final JsonMapper WITH_NULLS = JacksonFormats.jsonBuilder()
            .addModule(new SimpleModule("easy4j-text-bytes")
                    .addSerializer(byte[].class, new ByteArraySerializer())
                    .addDeserializer(byte[].class, new ByteArrayDeserializer()))
            .build();
    private static final JsonMapper MAPPER = WITH_NULLS.rebuild()
            .changeDefaultPropertyInclusion(inclusion -> inclusion
                    .withValueInclusion(JsonInclude.Include.NON_NULL)
                    .withContentInclusion(JsonInclude.Include.NON_NULL))
            .build();

    /**
     * 仅允许使用静态入口。
     */
    private JacksonUtil() {
    }

    /**
     * 获取忽略空属性的公共映射器。需要独立配置时调用 rebuild()。
     *
     * @return 线程安全的共享映射器
     */
    public static JsonMapper getMapper() {
        return MAPPER;
    }

    /**
     * 获取保留空属性的映射器，供 MVC、加密和固定结构的响应使用。
     *
     * @return 线程安全的共享映射器
     */
    public static JsonMapper getMapperWithNulls() {
        return WITH_NULLS;
    }

    /**
     * 序列化对象，省略值为空的属性和映射条目。
     *
     * @param obj 待写入对象，可为空
     * @return JSON 文本，空对象引用输出字面量 null
     * @throws JacksonException 对象无法序列化
     */
    public static String toJson(Object obj) {
        return MAPPER.writeValueAsString(obj);
    }

    /**
     * 按公共 JSON 规则直接写入字节，省去中间字符串。
     *
     * @param obj 待写入对象，可为空
     * @return UTF-8 编码的 JSON
     * @throws JacksonException 对象无法序列化
     */
    public static byte[] toBytes(Object obj) {
        return MAPPER.writeValueAsBytes(obj);
    }

    /**
     * 序列化对象，保留空属性和空映射值。
     *
     * @param obj 待写入对象，可为空
     * @return 包含空值的 JSON 文本
     * @throws JacksonException 对象无法序列化
     */
    public static String toJsonContainNull(Object obj) {
        return WITH_NULLS.writeValueAsString(obj);
    }

    /**
     * 将单个 JSON 值绑定到指定类型。
     *
     * @param json JSON 文本
     * @param clazz 目标类型
     * @param <T> 目标对象类型
     * @return 解析结果，JSON null 可返回空引用
     * @throws JacksonException JSON 无效或类型不匹配
     */
    public static <T> T toObject(String json, Class<T> clazz) {
        return MAPPER.readValue(json, clazz);
    }

    /**
     * 按 Jackson 3 的类型引用解析含嵌套泛型的报文。
     *
     * @param json JSON 文本
     * @param typeReference 保留类型参数的目标类型
     * @param <T> 目标对象类型
     * @return 解析结果，JSON null 可返回空引用
     * @throws JacksonException JSON 无效或类型不匹配
     */
    public static <T> T toObject(String json, TypeReference<T> typeReference) {
        return MAPPER.readValue(json, typeReference);
    }

    /**
     * 按原顺序解析数组并保留重复元素。
     *
     * @param json JSON 数组
     * @param elementClass 元素类型
     * @param <T> 元素类型
     * @return 列表，JSON null 返回空引用
     * @throws JacksonException JSON 无效或类型不匹配
     */
    public static <T> List<T> toList(String json, Class<T> elementClass) {
        return MAPPER.readValue(json, MAPPER.getTypeFactory().constructCollectionType(List.class, elementClass));
    }

    /**
     * 按集合相等性规则解析数组，去除重复元素。
     *
     * @param json JSON 数组
     * @param elementClass 元素类型
     * @param <T> 元素类型
     * @return 去重集合，JSON null 返回空引用
     * @throws JacksonException JSON 无效或类型不匹配
     */
    public static <T> Set<T> toSet(String json, Class<T> elementClass) {
        return MAPPER.readValue(json, MAPPER.getTypeFactory().constructCollectionType(Set.class, elementClass));
    }

    /**
     * 将 JSON 对象的属性名和值分别绑定到指定类型。
     *
     * @param json JSON 对象
     * @param keyClass 键类型
     * @param valueClass 值类型
     * @param <K> 键类型
     * @param <V> 值类型
     * @return 解析结果，JSON null 返回空引用
     * @throws JacksonException JSON 无效或类型不匹配
     */
    public static <K, V> Map<K, V> toMap(String json, Class<K> keyClass, Class<V> valueClass) {
        return MAPPER.readValue(json, MAPPER.getTypeFactory().constructMapType(Map.class, keyClass, valueClass));
    }

    /**
     * 按点分隔的属性名逐层读取对象，不解释数组下标。
     *
     * @param json JSON 文本
     * @param path 属性路径，如 user.name
     * @return 标量的文本或容器节点，路径缺失或值为空时返回 null
     * @throws JacksonException JSON 无效
     */
    public static Object getValue(String json, String path) {
        JsonNode node = MAPPER.readTree(json);
        for (String name : StrUtil.splitLiteral(path, ".")) {
            node = node.path(name);
            if (node.isMissingNode() || node.isNull()) {
                return null;
            }
        }
        return node.isValueNode() ? node.asString() : node;
    }

    /**
     * 通过 JSON 读写复制对象，仅复制可序列化的属性。
     *
     * @param source 原对象，可为空
     * @param clazz 目标类型
     * @param <T> 目标对象类型
     * @return 独立对象，输入为空时返回 null
     * @throws JacksonException 无法序列化或绑定目标类型
     */
    public static <T> T deepCopy(Object source, Class<T> clazz) {
        return source == null ? null : MAPPER.readValue(toBytes(source), clazz);
    }

    /**
     * 缩进单个 JSON 值，保留显式空属性。
     *
     * @param json JSON 文本
     * @return 便于阅读的文本
     * @throws JacksonException JSON 无效
     */
    public static String prettyPrint(String json) {
        return MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(MAPPER.readValue(json, JsonNode.class));
    }

    /**
     * 验证输入恰好包含一个完整的 JSON 值。
     *
     * @param json 待检查文本，可为空
     * @return 合法值包括字面量 null，空白、缺失或多段 JSON 返回 false
     */
    public static boolean isValidJson(String json) {
        if (StrUtil.isBlank(json)) {
            return false;
        }
        try {
            MAPPER.readerFor(JsonNode.class).with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readValue(json);
            return true;
        } catch (JacksonException e) {
            return false;
        }
    }

    /**
     * 按 Jackson 默认的无类型映射读取对象、数组或标量。
     *
     * @param json JSON 文本
     * @return 映射、列表、标量或 null
     * @throws JacksonException JSON 无效
     */
    public static Object readValue(String json) {
        return MAPPER.readValue(json, Object.class);
    }

    /**
     * 直接从字节数组绑定目标类型。
     *
     * @param data JSON 字节
     * @param tClass 目标类型
     * @param <T> 目标对象类型
     * @return 目标对象，JSON null 可返回空引用
     * @throws JacksonException JSON 无效或类型不匹配
     */
    public static <T> T readValue(byte[] data, Class<T> tClass) {
        return MAPPER.readValue(data, tClass);
    }

    /**
     * 去除 JSON 结构中的冗余空白，保留字符串内部空白及显式空属性。
     *
     * @param jsonString 原始文本，可为空
     * @return 紧凑文本，空白输入返回空串，无法解析时返回原文
     */
    public static String compress(String jsonString) {
        if (StrUtil.isBlank(jsonString)) {
            return "";
        }
        try {
            return MAPPER.writeValueAsString(MAPPER.readValue(jsonString, JsonNode.class));
        } catch (JacksonException e) {
            return jsonString;
        }
    }

    /**
     * 将对象文本绑定为可修改的树节点。
     *
     * @param text JSON 对象
     * @return 对象节点，JSON null 返回空引用
     * @throws JacksonException 文本无效或根节点类型不匹配
     */
    public static ObjectNode parseObject(String text) {
        return MAPPER.readValue(text, ObjectNode.class);
    }

    /**
     * 将数组文本绑定为可修改的树节点。
     *
     * @param text JSON 数组
     * @return 数组节点，JSON null 返回空引用
     * @throws JacksonException 文本无效或根节点类型不匹配
     */
    public static ArrayNode parseArray(String text) {
        return MAPPER.readValue(text, ArrayNode.class);
    }
}
