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
package io.github.lbkones.dubbo3;

import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.pure.spring.SpringUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.opentracing.Scope;
import io.opentracing.Span;
import io.opentracing.SpanContext;
import io.opentracing.Tracer;
import io.opentracing.propagation.Format;
import io.opentracing.propagation.TextMapAdapter;
import io.opentracing.tag.Tags;
import lombok.extern.slf4j.Slf4j;
import org.apache.dubbo.common.constants.CommonConstants;
import org.apache.dubbo.common.extension.Activate;
import org.apache.dubbo.rpc.AsyncRpcResult;
import org.apache.dubbo.rpc.Filter;
import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.Result;
import org.apache.dubbo.rpc.RpcContext;

import java.util.Map;

/**
 * 在有 Jaeger 上游链路时跨 Dubbo 传递追踪信息。每次调用只拥有自己的子跨度，
 * 不关闭调用方的跨度或容器管理的追踪器。缺少追踪组件时直接放行。
 */
@Slf4j
@Activate(group = {CommonConstants.CONSUMER, CommonConstants.PROVIDER}, order = -2)
public class DubboTraceFilter implements Filter {

    public static final String DUBBO_TRACE_ID = "uber-trace-id";

    /**
     * 由 Dubbo 当前调用侧选择注入或提取链路信息。
     *
     * @param invoker 后续调用链
     * @param invocation 当前请求
     * @return 未改写的业务响应
     */
    @Override
    public Result invoke(Invoker<?> invoker, Invocation invocation) {
        return invokeDubboTrace(RpcContext.getServiceContext().isConsumerSide(), invoker, invocation);
    }

    /**
     * 仅在调用线程激活子跨度，异步返回时将结束动作推迟到响应完成。
     *
     * @param isConsumer 消费端为 true，提供端为 false
     * @param invoker 后续调用链，只执行一次
     * @param invocation 本次调用的请求附件与方法
     * @return 原始调用结果
     * @throws RuntimeException 业务链同步抛出的异常原样传递
     */
    public Result invokeDubboTrace(boolean isConsumer, Invoker<?> invoker, Invocation invocation) {
        var context = SpringUtil.getApplicationContext();
        Tracer tracer = context == null ? null : context.getBeanProvider(Tracer.class).getIfUnique();
        if (tracer == null) {
            return invoker.invoke(invocation);
        }
        SpanContext parent;
        if (isConsumer) {
            Span active = tracer.activeSpan();
            parent = active == null ? null : active.context();
        } else {
            String trace = invocation.getAttachment(DUBBO_TRACE_ID);
            if (StrUtil.isBlank(trace)) {
                return invoker.invoke(invocation);
            }
            try {
                parent = tracer.extract(Format.Builtin.TEXT_MAP, new TextMapAdapter(Map.of(DUBBO_TRACE_ID, trace)));
            } catch (RuntimeException malformed) {
                /*
                 * 无效的远端追踪头不应阻断业务，也不记录附件原文。
                 */
                log.debug("忽略无法解析的 Dubbo 追踪头");
                parent = null;
            }
        }
        if (parent == null) {
            return invoker.invoke(invocation);
        }

        String operation = (isConsumer ? "consumer_" : "provider_")
                + invoker.getInterface().getName() + "_" + invocation.getMethodName();
        Span span = tracer.buildSpan(operation)
                .asChildOf(parent)
                .withTag(Tags.SPAN_KIND, isConsumer ? Tags.SPAN_KIND_CLIENT : Tags.SPAN_KIND_SERVER)
                .start();
        Result result;
        try (Scope ignored = tracer.activateSpan(span)) {
            if (isConsumer) {
                Map<String, String> carrier = MapUtil.newHashMap();
                tracer.inject(span.context(), Format.Builtin.TEXT_MAP, new TextMapAdapter(carrier));
                String trace = carrier.get(DUBBO_TRACE_ID);
                if (StrUtil.isNotBlank(trace)) {
                    invocation.setAttachment(DUBBO_TRACE_ID, trace);
                }
            }
            result = invoker.invoke(invocation);
        } catch (RuntimeException | Error failure) {
            finish(span, failure);
            throw failure;
        }
        if (result instanceof AsyncRpcResult) {
            result.whenCompleteWithContext((response, failure) ->
                    finish(span, failure == null ? response.getException() : failure));
        } else {
            finish(span, result.getException());
        }
        return result;
    }

    /**
     * 标记失败并结束当前跨度，成功时不生成错误日志。
     *
     * @param span 过滤器创建的子跨度
     * @param failure 原始异常，成功时为 null
     */
    private static void finish(Span span, Throwable failure) {
        try {
            if (failure != null) {
                span.setTag(Tags.ERROR, true);
                span.log(TraceUtils.logsForException(failure));
            }
        } finally {
            span.finish();
        }
    }
}
