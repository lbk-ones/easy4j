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
package io.github.lbkones.pure.core;

import io.github.lbkones.pure.text.StrUtil;

import java.util.Objects;

/**
 * 用于通用参数及状态断言。业务错误码和业务异常由调用模块管理。
 */
public final class Assert {
    /**
     * 通过静态方法使用断言。
     */
    private Assert() {
    }

    /**
     * 要求调用条件成立。只有断言失败时才格式化错误信息。
     *
     * @param expression 待检查的布尔条件
     * @param message 错误模板，使用 {} 表示占位项
     * @param arguments 模板参数，可包含 null
     * @throws IllegalArgumentException 条件不成立时抛出
     */
    public static void isTrue(boolean expression, String message, Object... arguments) {
        if (!expression) {
            throw new IllegalArgumentException(format(message, arguments));
        }
    }

    /**
     * 要求条件为假。
     *
     * @param expression 待检查的条件
     * @param message 错误模板
     * @param arguments 模板参数
     */
    public static void isFalse(boolean expression, String message, Object... arguments) {
        isTrue(!expression, message, arguments);
    }

    /**
     * 要求指定引用非空。
     *
     * @param value 待检查的引用，可为空
     * @param <T> 引用类型
     * @return 非空原值
     */
    public static <T> T notNull(T value) {
        return notNull(value, "参数不能为空");
    }

    /**
     * 要求当前状态满足条件。
     *
     * @param expression 当前状态对应的条件
     * @param message 错误模板，使用 {} 表示占位项
     * @param arguments 模板参数，可包含 null
     * @throws IllegalStateException 状态不满足条件时抛出
     */
    public static void state(boolean expression, String message, Object... arguments) {
        if (!expression) {
            throw new IllegalStateException(format(message, arguments));
        }
    }

    /**
     * 要求参数指向对象。
     *
     * @param value 待检查的引用，可为空
     * @param message 错误模板
     * @param arguments 模板参数
     * @param <T> 参数类型
     * @return 非空原值
     * @throws IllegalArgumentException 参数为 null 时抛出
     */
    public static <T> T notNull(T value, String message, Object... arguments) {
        isTrue(value != null, message, arguments);
        return value;
    }

    /**
     * 要求对象包含内容，具体规则沿用 ObjectUtil。
     *
     * @param value 待检查的对象，可为空
     * @param message 错误模板
     * @param arguments 模板参数
     * @param <T> 参数类型
     * @return 有内容的原值
     * @throws IllegalArgumentException 对象没有内容时抛出
     */
    public static <T> T notEmpty(T value, String message, Object... arguments) {
        isTrue(ObjectUtil.isNotEmpty(value), message, arguments);
        return value;
    }

    /**
     * 要求文本至少包含一个非空白字符。
     *
     * @param value 待检查的文本，可为空
     * @param message 错误模板
     * @param arguments 模板参数
     * @param <T> 文本类型
     * @return 原文本
     * @throws IllegalArgumentException 文本为空或仅包含空白时抛出
     */
    public static <T extends CharSequence> T notBlank(T value, String message, Object... arguments) {
        isTrue(StrUtil.isNotBlank(value), message, arguments);
        return value;
    }

    /**
     * 要求对象属于指定类型。
     *
     * @param type 非空的目标类型
     * @param value 待检查的对象，可为空
     * @param message 错误模板
     * @param arguments 模板参数
     * @param <T> 目标类型
     * @return 转换为目标类型的原对象
     * @throws IllegalArgumentException 对象为空或类型不匹配时抛出
     */
    public static <T> T isInstanceOf(Class<T> type, Object value, String message, Object... arguments) {
        isTrue(Objects.requireNonNull(type, "目标类型").isInstance(value), message, arguments);
        return type.cast(value);
    }

    /**
     * 按参数顺序替换占位项，保留没有对应参数的模板内容。
     *
     * @param template 错误模板，可为空
     * @param arguments 占位项参数数组，可为空
     * @return 用 {} 占位格式化的消息
     */
    private static String format(String template, Object[] arguments) {
        if (template == null || arguments == null || arguments.length == 0) {
            return template;
        }
        int match = template.indexOf("{}");
        if (match < 0) {
            return template;
        }
        StringBuilder result = new StringBuilder(template.length());
        int start = 0;
        for (Object argument : arguments) {
            result.append(template, start, match).append(argument);
            start = match + 2;
            match = template.indexOf("{}", start);
            if (match < 0) {
                break;
            }
        }
        return result.append(template, start, template.length()).toString();
    }
}
