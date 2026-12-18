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
package io.github.lbkones.jaeger.spring.logback;

import ch.qos.logback.classic.pattern.ClassicConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;
import io.jaegertracing.internal.JaegerSpan;
import io.jaegertracing.internal.propagation.TextMapCodec;
import io.opentracing.util.GlobalTracer;

/**
 * 为 Logback 输出当前 Jaeger 调用链。Dubbo 启动早期可能使用空追踪器，
 * 此时保留原日志格式并省略链路内容，不持有或结束业务跨度。
 */
public class JaegerTraceIdConvert extends ClassicConverter {
    /**
     * 仅格式化当前线程实际激活的 Jaeger 跨度，兼容未初始化和其他追踪实现。
     *
     * @param iLoggingEvent Logback 当前事件，链路标识从追踪上下文读取
     * @return 包含链路信息的文本，缺少 Jaeger 跨度时返回 trace[]
     */
    @Override
    public String convert(ILoggingEvent iLoggingEvent) {
        String traceId = GlobalTracer.get().activeSpan() instanceof JaegerSpan span
                ? TextMapCodec.contextAsString(span.context()) : "";
        return "trace[" + traceId + "]";
    }
}
