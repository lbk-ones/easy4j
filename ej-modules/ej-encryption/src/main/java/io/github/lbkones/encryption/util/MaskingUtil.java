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
package io.github.lbkones.encryption.util;

import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.pure.bean.ReflectUtil;
import tools.jackson.databind.ObjectMapper;
import io.github.lbkones.encryption.annotation.MaskField;
import io.github.lbkones.pure.collection.SetUtil;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.*;

/**
 * 在响应对象上就地脱敏。每次调用独立记录已访问的对象，不缓存某个实例是否有值，
 * 避免同类型的后续响应漏掉空字段或嵌套对象中的敏感内容。
 */
public class MaskingUtil {

    private static final ObjectMapper objectMapper = JacksonUtil.getMapperWithNulls();

    /**
     * 原地处理本次响应，按引用去重以支持共享对象和自引用容器。
     *
     * @param object 响应对象，允许为空
     * @param <T> 响应类型
     * @return 传入的同一对象，空值原样返回
     */
    public static <T> T maskFields(T object) {
        doMask(object, SetUtil.newIdentityHashSet());
        return object;
    }

    /**
     * 递归遍历集合、映射值、数组和实例字段，静态字段及编译器生成的外部引用不属于响应。
     *
     * @param object 当前处理的对象，空值或简单类型直接跳过
     * @param visited 仅本次调用共享的身份集合
     */
    private static void doMask(Object object, Set<Object> visited) {
        if (object == null || isSkippableType(object.getClass()) || !visited.add(object)) {
            return;
        }
        if (object instanceof Iterable<?> items) {
            items.forEach(item -> doMask(item, visited));
            return;
        }
        if (object instanceof Map<?, ?> map) {
            map.values().forEach(item -> doMask(item, visited));
            return;
        }
        if (object instanceof Object[] array) {
            for (Object item : array) {
                doMask(item, visited);
            }
            return;
        }
        if (object.getClass().isArray()) {
            return;
        }

        /*
         * ReflectUtil 已按类型缓存字段。注解是否生效取决于当前实例的值，
         * 不能以首次调用时 null 或外层未标注字段为由跳过后续实例。
         */
        for (Field field : ReflectUtil.getFields(object.getClass())) {
            if (field.isSynthetic() || Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            Object value = ReflectUtil.getFieldValue(object, field);
            MaskField annotation = field.getAnnotation(MaskField.class);
            if (annotation != null && value instanceof String text) {
                String masked = maskString(text, annotation.prefixLength(),
                        annotation.suffixLength(), annotation.padding());
                ReflectUtil.setFieldValue(object, field, masked);
            } else {
                doMask(value, visited);
            }
        }
    }

    /**
     * 识别不应继续反射遍历的标量类型。
     *
     * @param clazz 实际对象类型，不能为空
     * @return 简单值和常用时间类型返回 true
     */
    private static boolean isSkippableType(Class<?> clazz) {
        return clazz.isPrimitive()
                || clazz.isEnum()
                || clazz == String.class
                || clazz == Class.class
                || Number.class.isAssignableFrom(clazz)
                || Boolean.class == clazz
                || Character.class == clazz
                || Date.class.isAssignableFrom(clazz)
                || clazz.getName().startsWith("java.time.")
                || clazz.getName().startsWith("java.lang.")
                || clazz.getName().startsWith("java.math.");
    }

    /**
     * 对字符串进行脱敏
     *
     * @param value        原始值
     * @param prefixLength 保留前多少位
     * @param suffixLength 保留后多少位
     * @param padding 填充符号
     * @return 脱敏后的值
     */
    public static String maskString(String value, int prefixLength, int suffixLength, String padding) {
        if (value == null || value.isEmpty()) {
            return value;
        }

        int length = value.length();

        // 位数不够，直接返回原值
        if (prefixLength + suffixLength >= length) {
            return value;
        }

        prefixLength = Math.max(0, prefixLength);
        suffixLength = Math.max(0, suffixLength);

        int maskLength = length - prefixLength - suffixLength;

        return value.substring(0, prefixLength)
                + padding.repeat(maskLength)
                + (suffixLength > 0 ? value.substring(length - suffixLength) : "");
    }

    /**
     * 对对象进行脱敏处理，返回脱敏后的 JSON 字符串
     */
    public static String maskToJson(Object object) {
        try {
            Object masked = maskFields(object);
            return objectMapper.writeValueAsString(masked);
        } catch (Exception e) {
            throw new RuntimeException("Failed to mask to JSON", e);
        }
    }
}
