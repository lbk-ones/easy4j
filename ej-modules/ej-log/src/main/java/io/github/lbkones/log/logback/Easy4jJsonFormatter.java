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
package io.github.lbkones.log.logback;

import ch.qos.logback.classic.pattern.ThrowableProxyConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.ThrowableProxy;
import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.pure.collection.SetUtil;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.system.SystemUtil;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;
import org.springframework.boot.logging.StackTracePrinter;
import org.springframework.boot.logging.structured.ContextPairs;
import org.springframework.boot.logging.structured.JsonWriterStructuredLogFormatter;
import org.springframework.boot.logging.structured.StructuredLoggingJsonMembersCustomizer;
import org.springframework.core.env.Environment;

import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;

/**
 * 为按行采集的日志提供 Easy4j JSON 格式。每个结构化编码器在启动时创建一个实例，
 * 静态字段在初始化时确定，并发写入只读取当前事件，不持有业务线程或输出流。
 */
public final class Easy4jJsonFormatter extends JsonWriterStructuredLogFormatter<ILoggingEvent> {

    /**
     * 由 Spring Boot 的 Logback 编码器创建，复用 Boot 的 JSON 转义、行尾和字段定制规则。
     *
     * @param environment 本次启动的应用环境
     * @param contextPairs Boot 的上下文输出开关和字段前缀策略
     * @param customizer 应用配置的 JSON 字段增删和改名规则
     * @param printer 应用指定的异常打印策略，未指定时可为空
     * @param converter 编码器管理的 Logback 异常转换器
     */
    public Easy4jJsonFormatter(Environment environment, ContextPairs contextPairs,
                               StructuredLoggingJsonMembersCustomizer<?> customizer,
                               StackTracePrinter printer, ThrowableProxyConverter converter) {
        super(members -> {
            members.add("@timestamp", ILoggingEvent::getInstant);
            members.add("level", ILoggingEvent::getLevel);
            members.add("service", LogbackEnvironment.serviceName(environment));
            members.add("host", SystemUtil.getHostName());
            members.add("pid", SystemUtil.getCurrentPID());
            members.add("profiles", environment.getActiveProfiles()).whenNotEmpty();
            members.add("logger", ILoggingEvent::getLoggerName);
            members.add("thread", ILoggingEvent::getThreadName);
            members.add("message", ILoggingEvent::getFormattedMessage);

            /*
             * 只从事件快照取值。将业务字段收在 mdc 下，即使应用放入同名键也不能覆盖日志字段。
             * 上下文整体关闭时，Boot 不执行下面的提取器。
             */
            boolean seata = LogbackEnvironment.includeSeata(environment);
            Set<String> keys = SetUtil.difference(LogbackEnvironment.settings(environment).getMdcKeys(),
                    Set.of(SysConstant.TRACE_ID_NAME, "spanId", "trace_id", "span_id",
                            LogbackEnvironment.SEATA_XID, LogbackEnvironment.SEATA_BRANCH_ID));
            members.add().usingPairs(contextPairs.flat(SP.UNDERSCORE, pairs ->
                    pairs.add((event, output) -> writeContext(event.getMDCPropertyMap(), output, seata, keys))));

            /*
             * 原生异常可应用 Boot 的堆栈长度和根因顺序设置。只有异常代理时保留 Logback 的打印能力。
             */
            members.add("errorType", ILoggingEvent::getThrowableProxy).whenNotNull().as(IThrowableProxy::getClassName);
            members.add("stack_trace", event -> event).whenNotNull(ILoggingEvent::getThrowableProxy)
                    .as(event -> printer != null && event.getThrowableProxy() instanceof ThrowableProxy proxy
                            ? printer.printStackTraceToString(proxy.getThrowable()) : converter.convert(event));
        }, customizer);
    }

    /**
     * 从日志事件读取链路和事务标识，忽略缺失值及未显式允许的业务键，不修改原 MDC。
     *
     * @param mdc 事件的 MDC 快照，可为空
     * @param output 当前事件的 JSON 字段写入回调
     * @param seata 是否允许输出 Seata 标识
     * @param keys 已排除内置标识的业务键集合
     */
    private static void writeContext(Map<String, String> mdc, BiConsumer<String, Object> output,
                                     boolean seata, Set<String> keys) {
        if (mdc == null || mdc.isEmpty()) {
            return;
        }
        /*
         * Web MVC 为文本模板给 traceId 加一层方括号。采集时还原原值，并兼容下划线命名的链路键。
         */
        String traceId = StrUtil.unWrap(mdc.get(SysConstant.TRACE_ID_NAME), SP.LEFT_SQ_BRACKET, SP.RIGHT_SQ_BRACKET);
        traceId = StrUtil.firstNonBlank(traceId, mdc.get("trace_id"));
        if (traceId != null) {
            output.accept(SysConstant.TRACE_ID_NAME, traceId);
        }
        String spanId = StrUtil.firstNonBlank(mdc.get("spanId"), mdc.get("span_id"));
        if (spanId != null) {
            output.accept("spanId", spanId);
        }
        if (seata) {
            String xid = mdc.get(LogbackEnvironment.SEATA_XID);
            String branchId = mdc.get(LogbackEnvironment.SEATA_BRANCH_ID);
            if (StrUtil.isNotBlank(xid)) {
                output.accept("seataXid", xid);
            }
            if (StrUtil.isNotBlank(branchId)) {
                output.accept("seataBranchId", branchId);
            }
        }
        if (!keys.isEmpty()) {
            Map<String, String> selected = MapUtil.filter(mdc, entry -> keys.contains(entry.getKey())
                    && StrUtil.isNotBlank(entry.getValue()));
            if (!selected.isEmpty()) {
                output.accept("mdc", selected);
            }
        }
    }
}
