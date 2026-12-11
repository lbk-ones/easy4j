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

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * 为日志和诊断生成异常原因链和完整堆栈文本。
 */
public final class ExceptionUtil {
    /**
     * 通过静态方法读取异常信息。
     */
    private ExceptionUtil() {
    }

    /**
     * 按从外至内顺序收集异常类型和消息，遇到重复对象结束。
     *
     * @param throwable 异常，可为空
     * @return 由换行分隔的异常描述
     */
    public static String exceptionChainToString(Throwable throwable) {
        StringBuilder result = new StringBuilder();
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable cause = throwable; cause != null && seen.add(cause); cause = cause.getCause()) {
            if (!result.isEmpty()) {
                result.append(System.lineSeparator());
            }
            result.append(cause);
        }
        return result.toString();
    }

    /**
     * 输出完整堆栈、原因链和被抑制的异常。输出失败时返回可取得的诊断信息。
     *
     * @param throwable 待输出的异常，可为空
     * @return 堆栈文本，异常为空且无可用信息时返回空串
     */
    public static String getStackTraceInfo(Throwable throwable) {
        if (throwable == null) {
            return "";
        }
        StringWriter buffer = new StringWriter();
        try (PrintWriter writer = new PrintWriter(buffer)) {
            throwable.printStackTrace(writer);
        } catch (Throwable failure) {
            if (StrUtil.isNotEmpty(failure.getMessage())) {
                return failure.getMessage();
            }
        }
        return buffer.toString();
    }
}
