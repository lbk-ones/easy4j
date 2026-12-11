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

import java.util.IllegalFormatException;

/**
 * 格式化使用 Easy4j 统一前缀的日志消息。实际输出与级别控制由调用方的日志组件负责。
 */
public final class LogUtil {
    /**
     * 通过静态方法构造日志消息。
     */
    private LogUtil() {
    }

    /**
     * 给模板添加 Easy4j 日志前缀，并按照原有日志语义填充占位符。
     *
     * @param template 日志模板，可为空，支持 {} 和 String.format 的占位符
     * @param arguments 占位参数，按模板中的顺序提供
     * @return 带前缀的日志消息，模板为空白时返回空串，格式无效时保留原始模板
     */
    public static String compact(String template, String... arguments) {
        if (StrUtil.isBlank(template)) {
            return "";
        }
        String formatted;
        try {
            formatted = String.format(template.replace("{}", "%s"), (Object[]) arguments);
        } catch (IllegalFormatException invalidFormat) {
            formatted = template;
        }
        return prefix() + formatted;
    }

    /**
     * 前缀
     * @return 日志前缀
     */
    public static String prefix(){
        return "[[EASY4J]] -> ";
    }
}
