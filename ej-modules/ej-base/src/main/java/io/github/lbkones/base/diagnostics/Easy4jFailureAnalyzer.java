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
package io.github.lbkones.base.diagnostics;

import io.github.lbkones.pure.system.SysConstant;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.source.ConfigurationPropertyName;
import org.springframework.boot.diagnostics.FailureAnalysis;
import org.springframework.boot.diagnostics.FailureAnalyzer;
import org.springframework.boot.origin.Origin;
import org.springframework.boot.origin.PropertySourceOrigin;
import org.springframework.boot.origin.TextResourceOrigin;
import org.springframework.core.annotation.Order;
import org.springframework.core.convert.ConversionFailedException;

import java.time.Duration;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.stream.Collectors;

/**
 * 为 Easy4j 的启动校验和配置转换失败提供 Spring Boot 诊断。
 * 引导阶段可能尚未创建容器，分析器只读取本次异常链，不依赖 Bean 或全局环境。
 * 实例无可变状态，可在不同应用的启动线程中复用。
 */
@Order(0)
public final class Easy4jFailureAnalyzer implements FailureAnalyzer {

    /**
     * 穿透 Spring 的启动和 Bean 创建包装，保留实际命中的异常作为调试原因。
     *
     * @param failure Spring Boot 捕获的启动异常
     * @return 首条匹配的诊断，其他异常返回 null 交给后续分析器
     */
    @Override
    public FailureAnalysis analyze(Throwable failure) {
        /*
         * 清理资源时附加的异常并非启动失败原因，只遍历 cause，按对象身份防止循环引用。
         */
        var visited = Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>());
        for (Throwable cause = failure; cause != null && visited.add(cause); cause = cause.getCause()) {
            if (cause instanceof StartupFailure problem) {
                return new FailureAnalysis("Easy4j 启动失败，" + cause.getMessage(), problem.getAction(), cause);
            }
            if (cause instanceof BindException binding && binding.getCause() instanceof ConversionFailedException) {
                FailureAnalysis analysis = analyzeBinding(binding);
                if (analysis != null) {
                    return analysis;
                }
            }
        }
        return null;
    }

    /**
     * 在 Boot 的通用绑定诊断前处理 Easy4j 标量转换错误。只显示键、目标类型和可用的行号，
     * 不打印属性值、来源 URL、动态映射下标或转换器的原始错误消息。
     *
     * @param binding 已确认由类型转换引起的绑定异常
     * @return 对应属性的修复说明，非 Easy4j 或未识别的目标类型返回 null
     */
    private static FailureAnalysis analyzeBinding(BindException binding) {
        String name = binding.getName().toString();
        if (!name.startsWith(SysConstant.PARAM_PREFIX_DOT)) {
            return null;
        }
        Class<?> type = binding.getTarget().getType().resolve();
        String expected;
        if (type == boolean.class || type == Boolean.class) {
            expected = "true 或 false";
        } else if (type == int.class || type == Integer.class || type == long.class || type == Long.class) {
            expected = "整数";
        } else if (type == Duration.class) {
            expected = "带时间单位的时长，例如 30s";
        } else if (type != null && type.isEnum()) {
            expected = Arrays.stream(type.getEnumConstants()).map(value -> ((Enum<?>) value).name())
                    .collect(Collectors.joining("、"));
        } else {
            return null;
        }

        if (binding.getName().hasIndexedElement()) {
            name = indexedPropertyName(binding.getName());
        }
        String location = bindingLocation(binding);
        return new FailureAnalysis("Easy4j 无法转换配置项 " + name + location + "。",
                "请将 " + name + " 设置为 " + expected + "，并检查活动 Profile、环境变量和启动参数中的同名配置。",
                binding);
    }

    /**
     * 保留集合内部的字段名，以通配符代替方括号内的动态映射键。
     *
     * @param name 含下标的绑定属性名
     * @return 不含下标原文的配置路径
     */
    private static String indexedPropertyName(ConfigurationPropertyName name) {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < name.getNumberOfElements(); i++) {
            if (name.chop(i + 1).isLastElementIndexed()) {
                result.append("[*]");
            } else {
                if (i != 0) {
                    result.append('.');
                }
                result.append(name.getElement(i, ConfigurationPropertyName.Form.DASHED));
            }
        }
        return result.toString();
    }

    /**
     * 从实际绑定的属性提取文件位置，只展示常规配置文件名和从一开始的行号。
     *
     * @param binding 当前属性的转换失败
     * @return 带括号的位置说明，非文件来源或缺少位置时返回空串
     */
    private static String bindingLocation(BindException binding) {
        /*
         * Boot 4.2 的配置源会包装原始文件位置。直接输出来源字符串可能包含完整路径或带凭据的 URL。
         */
        Origin origin = Origin.from(binding.getProperty());
        if (origin instanceof PropertySourceOrigin source) {
            origin = source.getOrigin();
        }
        if (!(origin instanceof TextResourceOrigin text) || text.getLocation() == null) {
            return "";
        }
        String file = text.getResource().getFilename();
        if (file == null || !file.matches("[a-zA-Z0-9_.-]+\\.(properties|ya?ml)")) {
            file = "配置文件";
        }
        return "（" + file + " 第 " + (text.getLocation().getLine() + 1) + " 行）";
    }
}
