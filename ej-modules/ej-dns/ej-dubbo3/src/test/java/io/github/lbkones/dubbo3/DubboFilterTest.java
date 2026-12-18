package io.github.lbkones.dubbo3;

import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.header.EasyResult;
import io.github.lbkones.pure.spring.SpringUtil;
import io.opentracing.Scope;
import io.opentracing.Span;
import io.opentracing.Tracer;
import org.apache.dubbo.common.URL;
import org.apache.dubbo.rpc.AppResponse;
import org.apache.dubbo.rpc.AsyncRpcResult;
import org.apache.dubbo.rpc.InvokeMode;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.RpcException;
import org.apache.dubbo.rpc.RpcInvocation;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import java.lang.reflect.Type;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 验证 Dubbo 完成回调、语言附件、普通返回值和追踪生命周期。
 * 每个使用容器的场景在结束时关闭测试容器。
 */
class DubboFilterTest {

    /**
     * 构造使用真实远程协议 URL 的后续调用链，避免误走本地调用分支。
     *
     * @return 供测试控制响应的调用链
     */
    private Invoker<?> remote() {
        Invoker<?> invoker = mock(Invoker.class);
        doReturn(Runnable.class).when(invoker).getInterface();
        when(invoker.getUrl()).thenReturn(URL.valueOf("dubbo://127.0.0.1:20880/java.lang.Runnable"));
        return invoker;
    }

    /**
     * 语言短码不能触发数组越界，普通字符串、已有异常和非 EasyResult 返回值原样保留。
     */
    @Test
    void preservesBusinessStringsAndTransportErrors() {
        var invoker = remote();
        var request = new RpcInvocation();
        request.setAttachment("i18n", "en");
        request.setInvoker(invoker);
        request.setMethodName("run");
        request.setReturnTypes(new Type[]{String.class});
        var response = new AppResponse("{\"code\":\"domain-code\"}");
        when(invoker.invoke(request)).thenReturn(response);
        var consumer = new ConsumerExceptionFilter();
        assertSame(response, consumer.invoke(invoker, request));
        consumer.onResponse(response, invoker, request);
        assertFalse(response.hasException());
        assertEquals("en", request.getAttachment("i18n"));
        var business = EasyException.wrap("domain-error");
        var other = new AppResponse(business);
        var provider = new ProviderExceptionFilter();
        provider.onResponse(other, invoker, request);
        assertSame(business, other.getException());
        var timeout = new RpcException(RpcException.TIMEOUT_EXCEPTION, "timeout");
        var transport = new AppResponse(timeout);
        provider.onResponse(transport, invoker, request);
        consumer.onResponse(transport, invoker, request);
        assertSame(timeout, transport.getException());
    }

    /**
     * 无 Servlet 环境也能处理异步业务异常，保留业务码且不传输内部堆栈。
     */
    @Test
    void translatesAsynchronousBusinessFailure() {
        try (var context = new AnnotationConfigApplicationContext(Config.class)) {
            var invoker = remote();
            var request = new RpcInvocation();
            request.setInvoker(invoker);
            request.setMethodName("run");
            request.setAttachment("i18n", "en-US");
            request.setReturnTypes(new Type[]{EasyResult.class});
            var response = new AppResponse(new CompletionException(EasyException.wrap("A00004", "order")));
            new ProviderExceptionFilter().onResponse(response, invoker, request);
            assertFalse(response.hasException());
            var error = assertInstanceOf(EasyResult.class, response.getValue());
            assertEquals("A00004", error.getCode());
            assertNull(error.getErrorInfo());
            new ConsumerExceptionFilter().onResponse(response, invoker, request);
            assertTrue(assertInstanceOf(RpcException.class, response.getException()).isBiz());
        }
    }

    /**
     * 追踪只结束本次创建的子跨度。异步响应完成前不能提前结束，
     * 同步抛错时调用方仍收到原始异常，后续调用链不重试。
     */
    @Test
    void tracingOwnsOnlyChildSpans() {
        var invoker = remote();
        var request = new RpcInvocation();
        request.setMethodName("run");
        request.setInvokeMode(InvokeMode.SYNC);
        Tracer tracer = mock(Tracer.class);
        Span parent = mock(Span.class);
        Span child = mock(Span.class);
        var builder = mock(Tracer.SpanBuilder.class, RETURNS_SELF);
        when(tracer.activeSpan()).thenReturn(parent);
        when(parent.context()).thenReturn(mock(io.opentracing.SpanContext.class));
        when(tracer.buildSpan(anyString())).thenReturn(builder);
        when(builder.start()).thenReturn(child);
        when(tracer.activateSpan(child)).thenReturn(mock(Scope.class));
        try (var context = new AnnotationConfigApplicationContext()) {
            context.register(SpringUtil.class);
            context.registerBean(Tracer.class, () -> tracer);
            context.refresh();
            var filter = new DubboTraceFilter();
            var future = new CompletableFuture<AppResponse>();
            var result = new AsyncRpcResult(future, request);
            var failure = new RpcException("expected");
            when(invoker.invoke(request)).thenReturn(result).thenThrow(failure);
            assertSame(result, filter.invokeDubboTrace(true, invoker, request));
            verify(child, never()).finish();
            future.complete(new AppResponse("ok"));
            verify(child).finish();
            assertSame(failure, assertThrows(RpcException.class,
                    () -> filter.invokeDubboTrace(true, invoker, request)));
            verify(child, times(2)).finish();
            verify(parent, never()).finish();
            verify(invoker, times(2)).invoke(request);
        }
    }
}
