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
package io.github.lbkones.webmvc;

import io.github.lbkones.pure.system.ServiceLoaderUtil;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.context.Easy4jContext;
import io.github.lbkones.context.Easy4jContextFactory;
import io.github.lbkones.context.THConstant;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.AsyncHandlerInterceptor;
import org.springframework.web.servlet.ModelAndView;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 按请求初始化身份及链路上下文，分发 MVC 扩展回调。同步转发沿用外层上下文，
 * 异步请求换线程时重新绑定链路。请求结束或前置校验中断时释放当前线程的数据。
 *
 * @author bokun.li
 */
@Slf4j
//@Component
public class PerRequestInterceptor implements AsyncHandlerInterceptor {
    public static final String PRE_HANDLER = "preHandle";
    public static final String POST_HANDLE = "postHandle";

    public static final String AFTER_COMPLETION = "afterCompletion";
    public static final String INTERCEPTOR_MARK = SysConstant.PARAM_PREFIX.toLowerCase() + "_request_lifecycle_intercepted";
    private static final String OWNER_DISPATCH = PerRequestInterceptor.class.getName() + ".ownerDispatch";
    public static final String START_TIME_KEY = SysConstant.PARAM_PREFIX.toLowerCase() + "_request_start_time";
    public static final String REQUEST_ID_KEY = SysConstant.PARAM_PREFIX.toLowerCase() + "_request_id";
    public static final String REQUEST_PRINT_LOG = SysConstant.PARAM_PREFIX.toLowerCase() + "_is_print_log";
    public static final String REQUEST_IP_ADDR = SysConstant.PARAM_PREFIX.toLowerCase() + "_ip_addr";
    private final List<Easy4JWebMvcHandler> easy4JWebMvcHandlers = ServiceLoaderUtil.loadList(Easy4JWebMvcHandler.class).stream().sorted(Comparator.comparing(Easy4JWebMvcHandler::getOrder)).collect(Collectors.toList());

    /**
     * 异步处理接管请求时先通知扩展，再释放即将归还容器的线程。
     *
     * @param request 已进入异步处理的请求
     * @param response 当前响应
     * @param handler 处理器，仅控制器方法参与扩展回调
     */
    @Override
    public void afterConcurrentHandlingStarted(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (request.getAttribute(OWNER_DISPATCH) != request.getDispatcherType()) return;
        request.removeAttribute(OWNER_DISPATCH);
        try {
            if (handler instanceof HandlerMethod handlerMethod) {
                for (Easy4JWebMvcHandler mvcHandler : easy4JWebMvcHandlers) {
                    mvcHandler.afterConcurrentHandlingStarted(request, response, handlerMethod);
                }
            }
        } finally {
            clearRequestContext();
        }
    }


    /**
     * 首次分发建立请求上下文，异步重派时恢复链路，嵌套转发不重复执行扩展。
     *
     * @param request 当前分发的请求
     * @param response 当前响应
     * @param handler 处理器，仅控制器方法参与扩展回调
     * @return 允许继续执行时为真，前置扩展主动中止时为假
     * @throws EasyException 认证、权限或业务校验失败时原样传播
     */
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        boolean repeated = request.getAttribute(INTERCEPTOR_MARK) != null;
        if (repeated && request.getDispatcherType() != DispatcherType.ASYNC) {
            return true;
        }
        request.setAttribute(OWNER_DISPATCH, request.getDispatcherType());
        boolean accepted = false;
        int completed = repeated ? easy4JWebMvcHandlers.size() : 0;
        RuntimeException failure = null;
        try {
            if (repeated) {
                if (handler instanceof HandlerMethod handlerMethod) {
                    String requestId = response.getHeader(SysConstant.TRACE_ID_NAME);
                    if (requestId != null) {
                        MDC.put(SysConstant.TRACE_ID_NAME, "[" + requestId + "]");
                        Easy4jContextFactory.getContext().registerThreadHash(
                                SysConstant.TRACE_ID_NAME, SysConstant.TRACE_ID_NAME, requestId);
                    }
                    for (Easy4JWebMvcHandler mvcHandler : easy4JWebMvcHandlers) {
                        mvcHandler.afterAsyncDispatch(request, response, handlerMethod);
                    }
                }
            } else {
                setAttribute(request, response);
                String ipAddr = IpUtils.getIpAddr(request);
                request.setAttribute(REQUEST_IP_ADDR, ipAddr);
                if (Boolean.TRUE.equals(request.getAttribute(REQUEST_PRINT_LOG))) {
                    log.info("[请求开始] ip: {}, 路径: {}, 方法:{}", ipAddr, request.getRequestURI(), request.getMethod());
                }
                if (handler instanceof HandlerMethod handlerMethod) {
                    for (Easy4JWebMvcHandler mvcHandler : easy4JWebMvcHandlers) {
                        if (!mvcHandler.preHandle(request, response, handlerMethod)) return false;
                        completed++;
                    }
                }
            }
            accepted = true;
            return true;
        } catch (RuntimeException ex) {
            failure = ex;
            throw ex;
        } finally {
            /*
             * Spring MVC 仅对预处理已返回 true 的拦截器调用 afterCompletion。
             * 当前拦截器被中断时，按原顺序结束已成功的扩展，再释放令牌、身份和链路数据。
             */
            if (!accepted) {
                request.removeAttribute(OWNER_DISPATCH);
                try {
                    completeHandlers(request, response, handler, failure, completed);
                } finally {
                    clearRequestContext();
                }
            }
        }
    }

    /**
     * 在当前分发线程执行完全部回调后，清除请求级状态，避免容器复用线程时串用身份。
     */
    private static void clearRequestContext() {
        MDC.remove(SysConstant.TRACE_ID_NAME);
        Easy4jContextFactory.getContext().clearHash();
    }

    /**
     * 只结束已经通过前置检查的扩展，保留原有通知顺序。某个扩展清理失败时也继续释放其余资源。
     *
     * @param request 当前请求
     * @param response 当前响应
     * @param handler 控制器方法，非方法处理器不参与
     * @param cause 原请求异常，主动中止或正常结束时为空
     * @param completed 已通过前置检查的扩展数量
     * @throws RuntimeException 没有原始请求异常时，传播第一个清理异常并保留后续异常
     */
    private void completeHandlers(HttpServletRequest request, HttpServletResponse response, Object handler,
                                  Exception cause, int completed) {
        if (!(handler instanceof HandlerMethod method)) return;
        RuntimeException failure = null;
        for (int i = 0; i < completed; i++) {
            try {
                easy4JWebMvcHandlers.get(i).afterCompletion(request, response, cause, method);
            } catch (RuntimeException cleanup) {
                /*
                 * 认证失败等原始异常优先传播。附加清理异常时避免异常对象引用自身。
                 */
                Exception primary = cause != null ? cause : failure;
                if (primary == null) {
                    failure = cleanup;
                } else if (primary != cleanup) {
                    primary.addSuppressed(cleanup);
                }
            }
        }
        if (failure != null) throw failure;
    }

    /**
     * 初始化当前分发的请求标识、链路标识和日志上下文，完成时由拦截器统一清理。
     *
     * @param request 携带可选上游标识的请求
     * @param response 需要写入请求标识的响应
     */
    private static void setAttribute(HttpServletRequest request, HttpServletResponse response) {
        String requestId = request.getHeader(SysConstant.SERVER_TRACE_NAME);
        String easy4jTraceId = request.getHeader(THConstant.EASY4J_RPC_TRACE);

        request.setAttribute(INTERCEPTOR_MARK, true);
        /*
         * 继续使用随机 UUID 和原有的无短横线格式，按字面量删除分隔符。
         * 两个上游标识都缺省时共享本次生成的请求标识。
         */
        if (StrUtil.isBlank(requestId)) {
            requestId = UUID.randomUUID().toString().replace(SP.DASH, SP.EMPTY);
            request.setAttribute(REQUEST_ID_KEY, requestId);
            if (StrUtil.isBlank(easy4jTraceId)) {
                easy4jTraceId = requestId;
            }
        }

        long startTime = System.currentTimeMillis();
        request.setAttribute(START_TIME_KEY, startTime);
        boolean isPrintLog = Easy4j.getProperty(SysConstant.EASY4J_PRINT_REQUEST_LOG, boolean.class);
        request.setAttribute(REQUEST_PRINT_LOG, isPrintLog);
        /*
         * 仅外部请求标识存在时，单独生成供内部 RPC 传递的链路标识。
         */
        if (StrUtil.isBlank(easy4jTraceId)) {
            easy4jTraceId = UUID.randomUUID().toString().replace(SP.DASH, SP.EMPTY);
        }
        request.setAttribute(THConstant.EASY4J_RPC_TRACE, easy4jTraceId);

        response.setHeader(SysConstant.TRACE_ID_NAME, requestId);
        MDC.put(SysConstant.TRACE_ID_NAME, "[" + requestId + "]");
        Easy4jContext context = Easy4jContextFactory.getContext();
        context.registerThreadHash(SysConstant.TRACE_ID_NAME, SysConstant.TRACE_ID_NAME, requestId);
        context.registerThreadHash(THConstant.EASY4J_RPC_TRACE, THConstant.EASY4J_RPC_TRACE, easy4jTraceId);
    }

    /**
     * 仅由拥有上下文的分发在视图渲染之前触发扩展。
     *
     * @param request 当前请求
     * @param response 当前响应
     * @param handler MVC 处理器
     * @param modelAndView 待渲染的模型与视图，可为空
     */
    @Override
    public void postHandle(HttpServletRequest request, HttpServletResponse response, Object handler,
                           ModelAndView modelAndView) {
        if (request.getAttribute(OWNER_DISPATCH) != request.getDispatcherType()) return;
        Object attribute = request.getAttribute(REQUEST_PRINT_LOG);

        if (handler instanceof HandlerMethod method) {
            for (Easy4JWebMvcHandler mvcHandler : easy4JWebMvcHandlers) {
                mvcHandler.postHandle(request, response, modelAndView, method);
            }
        }

        if (null != attribute && (boolean) attribute) {
            // 打印控制器处理完成日志（视图未渲染）
            log.info("[控制器完成] 状态码: {}", response.getStatus());
        }


    }

    /**
     * 拥有上下文的分发结束时通知扩展、记录耗时并清理线程身份。
     *
     * @param request 当前请求
     * @param response 当前响应
     * @param handler MVC 处理器
     * @param ex 请求处理过程中未被解析的异常，正常完成时为空
     */
    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler,
                                Exception ex) {
        /*
         * 同一请求的转发或包含分发可能先于外层返回。它没有创建上下文，也不负责清理。
         */
        if (request.getAttribute(OWNER_DISPATCH) != request.getDispatcherType()) return;
        request.removeAttribute(OWNER_DISPATCH);
        boolean isPrintLog = Boolean.TRUE.equals(request.getAttribute(REQUEST_PRINT_LOG));
        try {
            long startTime = (long) request.getAttribute(START_TIME_KEY);
            long duration = System.currentTimeMillis() - startTime;

            completeHandlers(request, response, handler, ex, easy4JWebMvcHandlers.size());

            if (isPrintLog) {
                // 打印请求完成日志（含异常信息）
                if (ex == null || ex instanceof EasyException) {
                    log.info("[请求完成] 耗时: {}ms, 状态码: {}", duration, response.getStatus());
                } else {
                    log.error("[请求异常] 耗时: {}ms, 异常: {}", duration, ex.getMessage());
                }
            } else {
                if (ex != null && !(ex instanceof EasyException)) {
                    Object ipAddr = request.getAttribute(REQUEST_IP_ADDR);
                    log.error("[请求异常] 耗时:{}ms, ip: {}, 路径: {}, 方法:{}, 异常: {}", duration, ipAddr, request.getRequestURI(), request.getMethod(), ex.getMessage());
                }
            }

        } finally {
            clearRequestContext();
        }


    }
}
