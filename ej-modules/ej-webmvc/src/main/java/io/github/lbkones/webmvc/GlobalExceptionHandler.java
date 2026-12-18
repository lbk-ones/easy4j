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

import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.header.EasyResult;
import io.github.lbkones.common.i18n.I18nUtils;
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.context.Easy4jContext;
import io.github.lbkones.context.api.dblog.Easy4jDbLog;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestCookieException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.lang.reflect.InvocationTargetException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

/**
 * 将 Servlet MVC 分发到的业务异常、请求错误和未预期故障转换为统一响应。
 * 保留原有 HTTP 状态约定，业务码由 EasyResult 表达，堆栈仅用于服务端诊断。
 * 单例不保存请求状态，日志组件负责在请求完成后提交所登记的异常。
 *
 * @author bokun.li
 * @date 2023/11/23
 */
@RestControllerAdvice
@Slf4j
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class GlobalExceptionHandler {

    @Autowired(required = false)
    Easy4jContext easy4jContext;

    /**
     * 解析业务异常中的消息键和占位参数，兼容历史直接传入的提示文本。
     *
     * @param req 触发业务异常的请求
     * @param e 由业务层抛出的非空异常
     * @return 保留已注册业务码的本地化结果
     */
    @ExceptionHandler(EasyException.class)
    public EasyResult<Object> appErrorHandler(HttpServletRequest req, EasyException e) throws Exception {
        EasyResult<Object> result = EasyResult.toI18n(e);
        log.info("业务请求失败，路径={}，业务码={}", req.getRequestURI(), result.getCode());
        return recordFailure(e, result);
    }

    /**
     * 缺少必填请求参数时直接输出响应体，避免将 Map 类型的 EasyResult 当作视图模型。
     *
     * @param ex 包含对外参数名的绑定异常
     * @return 包含参数名的本地化失败结果
     */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public EasyResult<Object> handleMissingParamException(MissingServletRequestParameterException ex) {
        return requestFailure(ex, BusCode.A00004, ex.getParameterName());
    }

    /**
     * 缺少请求头时仅提示请求头名称。
     *
     * @param ex 必填请求头缺失异常
     * @return 当前语言的缺失请求头提示
     */
    @ExceptionHandler(MissingRequestHeaderException.class)
    public EasyResult<Object> handleMissingHeader(MissingRequestHeaderException ex) {
        return requestFailure(ex, BusCode.A00029, ex.getHeaderName());
    }

    /**
     * 缺少 Cookie 时沿用必填参数提示。
     *
     * @param ex 必填 Cookie 缺失异常
     * @return 包含 Cookie 名称的提示
     */
    @ExceptionHandler(MissingRequestCookieException.class)
    public EasyResult<Object> handleMissingCookie(MissingRequestCookieException ex) {
        return requestFailure(ex, BusCode.A00004, ex.getCookieName());
    }

    /**
     * 上传表单缺少必填分段时沿用必填参数提示。
     *
     * @param ex 缺少文件或表单分段的异常
     * @return 包含分段名称的提示
     */
    @ExceptionHandler(MissingServletRequestPartException.class)
    public EasyResult<Object> handleMissingPart(MissingServletRequestPartException ex) {
        return requestFailure(ex, BusCode.A00004, ex.getRequestPartName());
    }

    /**
     * 类型转换失败时只展示对外参数名，避免回显原始值与目标 Java 类型。
     *
     * @param ex 方法参数转换异常
     * @return 本地化的参数格式提示
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public EasyResult<Object> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        return requestFailure(ex, BusCode.A00068, ex.getName());
    }

    /**
     * 处理请求体或模型对象校验失败，保留字段路径和对象级校验提示。
     *
     * @param req 触发校验的当前请求
     * @param e 包含全部校验错误的方法参数异常
     * @return 按绑定结果顺序合并的提示
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public EasyResult<Object> methodArgumentNotValidExceptionHandler(
            HttpServletRequest req, MethodArgumentNotValidException e) throws Exception {
        return handleBindException(e);
    }

    /**
     * 统一处理表单绑定及对象校验错误，避免回显被拒绝的原始值。
     *
     * @param ex 包含字段及对象错误的绑定异常
     * @return 当前语言下的校验结果
     */
    @ExceptionHandler(BindException.class)
    public EasyResult<Object> handleBindException(BindException ex) {
        return recordFailure(ex, EasyResult.error(MvcValidationMessages.from(ex)));
    }

    /**
     * 处理 Spring MVC 方法参数和 Jakarta 约束校验。
     * 返回值违反约束属于服务端故障，隐藏校验细节。
     *
     * @param req 进入方法校验的请求
     * @param ex 方法或约束校验异常
     * @return 参数校验提示或通用系统错误
     */
    @ExceptionHandler({HandlerMethodValidationException.class, ConstraintViolationException.class})
    public EasyResult<Object> handleMethodValidation(HttpServletRequest req, Exception ex) throws Exception {
        String message = null;
        if (ex instanceof HandlerMethodValidationException method) {
            message = MvcValidationMessages.from(method);
        } else if (ex instanceof ConstraintViolationException constraint) {
            message = MvcValidationMessages.from(constraint);
        }
        return message == null ? defaultErrorHandler(req, ex) : recordFailure(ex, EasyResult.error(message));
    }

    /**
     * 处理空请求体、语法错误及反序列化失败，不向客户端传递解析器异常信息。
     *
     * @param req 无法读取正文的请求
     * @param e 消息转换器抛出的原始异常
     * @return 本地化的请求体错误提示
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public EasyResult<Object> httpErrorHandler(
            HttpServletRequest req, HttpMessageNotReadableException e) throws Exception {
        return requestFailure(e, BusCode.A00067);
    }

    /**
     * 处理接口不支持的请求媒体类型。
     *
     * @param req 请求媒体类型不受支持的请求
     * @param e MVC 匹配请求媒体类型时抛出的异常
     * @return 本地化的媒体类型提示
     */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public EasyResult<Object> httpMediaTypeNotSupportedExceptionHandler(
            HttpServletRequest req, HttpMediaTypeNotSupportedException e) throws Exception {
        return requestFailure(e, BusCode.A00006);
    }

    /**
     * 处理已匹配路径上不允许的 HTTP 方法。
     *
     * @param req 方法不被允许的请求
     * @param e 请求映射阶段的异常
     * @return 本地化的方法错误提示
     */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public EasyResult<Object> httpMethodErrorHandler(
            HttpServletRequest req, HttpRequestMethodNotSupportedException e) throws Exception {
        return requestFailure(e, BusCode.A00007);
    }

    /**
     * 处理请求上传数据超过容器限制的情况。
     *
     * @param ex 上传大小超限异常
     * @return 不包含容器实现细节的提示
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public EasyResult<Object> handleUploadLimit(MaxUploadSizeExceededException ex) {
        return requestFailure(ex, BusCode.A00071);
    }

    /**
     * 识别异步任务和反射调用直接包装的业务异常，其他故障只在服务端保留原始堆栈。
     *
     * @param req 异常发生时的请求，用于定位出错路径
     * @param e 未命中更具体处理器的异常
     * @return 业务失败、资源缺失或系统错误响应，保留浏览器开发工具探测的兼容行为
     */
    @ExceptionHandler(Exception.class)
    public EasyResult<Object> defaultErrorHandler(HttpServletRequest req, Exception e) throws Exception {
        if (e instanceof EasyException business) {
            return appErrorHandler(req, business);
        }
        if ((e instanceof CompletionException || e instanceof ExecutionException
                || e instanceof InvocationTargetException) && e.getCause() instanceof EasyException business) {
            return appErrorHandler(req, business);
        }
        if (e instanceof NoHandlerFoundException || e instanceof NoResourceFoundException) {
            if ("/.well-known/appspecific/com.chrome.devtools.json".equals(req.getRequestURI())) {
                return EasyResult.ok("ok");
            }
            return requestFailure(e, BusCode.A00070);
        }
        log.error("未预期的请求异常，路径={}", req.getRequestURI(), e);
        return recordFailure(e, EasyResult.error(I18nUtils.getSysErrorStr()));
    }

    /**
     * 使用系统消息键生成请求失败提示，沿用 EasyResult.error 的通用失败码。
     *
     * @param ex 需要登记到请求日志的原始异常
     * @param key 系统消息资源键，不改变对外业务码
     * @param args 可公开的消息参数，例如缺失的参数名
     * @return 当前请求语言对应的失败响应
     */
    private EasyResult<Object> requestFailure(Exception ex, String key, String... args) {
        return recordFailure(ex, EasyResult.error(I18nUtils.getMessage(key, args)));
    }

    /**
     * 为每个失败结果登记一次原始异常，未启用数据库日志或日志组件失败时继续返回原结果。
     *
     * @param ex 当前处理的异常，供服务端记录调用上下文
     * @param result 已完成消息解析的响应，成功码无需登记
     * @return 原响应对象，不追加内部错误信息
     */
    private EasyResult<Object> recordFailure(Exception ex, EasyResult<Object> result) {
        if (result.isSuccess() || easy4jContext == null) {
            return result;
        }
        try {
            Easy4jDbLog dbLog = easy4jContext.get(Easy4jDbLog.class);
            if (dbLog != null) {
                dbLog.setException(ex);
            }
        } catch (RuntimeException logFailure) {
            log.debug("无法登记请求异常，业务码={}", result.getCode(), logFailure);
        }
        return result;
    }
}

