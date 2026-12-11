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
package easy4j.infra.webmvc;

import io.github.lbkones.pure.bean.Convert;
import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.pure.text.StrUtil;
import easy4j.infra.common.annotations.Desc;
import easy4j.infra.common.exception.EasyException;
import easy4j.infra.common.exception.ExceptionList;
import easy4j.infra.common.header.EasyResult;
import easy4j.infra.common.i18n.I18nUtils;
import easy4j.infra.common.utils.BusCode;
import io.github.lbkones.pure.system.SysConstant;
import easy4j.infra.context.Easy4jContext;
import easy4j.infra.context.api.dblog.Easy4jDbLog;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.ObjectError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseBody;

import jakarta.servlet.http.HttpServletRequest;

import java.util.Objects;
import java.util.Optional;

/**
 * 捕捉到Exception、EasyException异常，会由此对象拦截处理
 *
 * @author bokun.li
 * @date 2023/11/23
 */
@ControllerAdvice
@Slf4j
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class GlobalExceptionHandler {

    @Autowired
    Easy4jContext easy4jContext;


    @ExceptionHandler(value = EasyException.class)
    @ResponseBody
    public EasyResult<Object> appErrorHandler(HttpServletRequest req, EasyException e) throws Exception {
        log.info("运行时自定义异常-------" + e.getMessage());
        return exceptionIs(e,EasyResult.toI18n(e));
    }

    private EasyResult<Object> exceptionIs(Exception e, EasyResult<Object> i18n) {
        // 非0的接口代表是异常接口
        if (!Objects.equals(i18n.getCode(), String.valueOf(SysConstant.SUCCESS_CODE))) {
            try {
                Easy4jDbLog easy4jDbLog = easy4jContext.get(Easy4jDbLog.class);
                easy4jDbLog.setException(e);
            } catch (Exception ignored) {
            }
        }
        return i18n;
    }

    /**
     * 专门处理 @RequestParam(required=true) 这种情况
     */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public EasyResult<Object> handleMissingParamException(MissingServletRequestParameterException ex) {
        // 只记录一条简洁的警告日志
        log.error("缺少请求参数: {}，{}", ex.getParameterName(),ex.getParameterType());
        return exceptionIs(ex,EasyResult.error(I18nUtils.getMessage(BusCode.A00004, ex.getParameterName())));
    }

    @ExceptionHandler(value = Exception.class)
    @ResponseBody
    // 算了还是不要响应500码
    // @ResponseStatus
    public EasyResult<Object> defaultErrorHandler(HttpServletRequest req, Exception e) throws Exception {
        String requestURI = req.getRequestURI();
        if ("/.well-known/appspecific/com.chrome.devtools.json".equals(requestURI)) {
            return EasyResult.ok("ok");
        }
        log.error("不可预期的异常：【{}】{}", requestURI, e.getMessage(), e);
        if (e instanceof EasyException) {
            return exceptionIs(e,EasyResult.toI18n(e));
        } else {
            // fix: unexpected exception cannot be recorded to db
            try {
                Easy4jDbLog easy4jDbLog = easy4jContext.get(Easy4jDbLog.class);
                easy4jDbLog.setException(e);
            } catch (Exception ignored) {
            }
            return EasyResult.error(e);
        }
    }


    @ExceptionHandler(value = MethodArgumentNotValidException.class)
    @ResponseBody
    public EasyResult<Object> methodArgumentNotValidExceptionHandler(HttpServletRequest req, MethodArgumentNotValidException e) throws Exception {
        log.error("接口传参验证失败-------{}", e.getMessage());
        ExceptionList<String> list = new ExceptionList<String>();
        for (ObjectError o : e.getBindingResult().getAllErrors()) {
            String fieldValue = Convert.toStr(ReflectUtil.getFieldValue(o, "field"), "");
            list.add((StrUtil.isNotBlank(fieldValue) ? "【" + fieldValue + extractSchemaMsg(fieldValue, o) + "】" : "") + o.getDefaultMessage());
        }
        try {
            Easy4jDbLog easy4jDbLog = easy4jContext.get(Easy4jDbLog.class);
            String message = e.getMessage();
            RuntimeException wrapException = new RuntimeException(message);
            easy4jDbLog.setException(wrapException);
        } catch (Exception ignored) {
        }
        return EasyResult.error(list.toString());
    }

    /**
     * 兼容读取schema的信息
     *
     * @author bokun.li
     * @date 2025/8/14
     */
    private String extractSchemaMsg(String fieldName, ObjectError o) {
        String defaultMessage = "";
        if (StrUtil.isBlank(fieldName)) {
            return defaultMessage;
        }
        try {
            Object source = ReflectUtil.getFieldValue(o, "source");
            defaultMessage = Optional.ofNullable(source)
                    .map(e -> {
                        if (!(e instanceof Throwable)) {
                            return e;
                        }
                        return null;
                    })
                    .map(e -> ReflectUtil.getFieldValue(e, "rootBeanClass"))
                    .map(e -> {
                        if (e instanceof Class<?>) {
                            return e;
                        }
                        return null;
                    })
                    .map(e -> {
                        Class<?> e1 = (Class<?>) e;
                        return ReflectUtil.getField(e1, fieldName);
                    })
                    .map(e -> {
                        if (e.isAnnotationPresent(Schema.class)) {
                            Schema annotation = e.getAnnotation(Schema.class);
                            return annotation.description();
                        } else if (e.isAnnotationPresent(Desc.class)) {
                            return e.getAnnotation(Desc.class).value();
                        }
                        return "";
                    })
                    .orElse("");
        } catch (Exception ignored) {
        }
        return StrUtil.isNotBlank(defaultMessage) ? "-" + defaultMessage : defaultMessage;
    }

    @ExceptionHandler(value = HttpMessageNotReadableException.class)
    @ResponseBody
    public EasyResult<Object> httpErrorHandler(HttpServletRequest req, HttpMessageNotReadableException e) throws Exception {
        log.error("HTTP请求参数异常-------{}",e.getMessage());
        return exceptionIs(e,EasyResult.error(I18nUtils.getMessage(BusCode.A00005, e.getMessage())));
    }

    @ExceptionHandler(value = HttpMediaTypeNotSupportedException.class)
    @ResponseBody
    public EasyResult<Object> httpMediaTypeNotSupportedExceptionHandler(HttpServletRequest req, HttpMediaTypeNotSupportedException e) throws Exception {
        log.error("HTTP请求ContentType异常-------{}",e.getMessage());
        return exceptionIs(e,EasyResult.error(I18nUtils.getMessage(BusCode.A00006)));
    }

    @ExceptionHandler(value = HttpRequestMethodNotSupportedException.class)
    @ResponseBody
    public EasyResult<Object> httpMethodErrorHandler(HttpServletRequest req, HttpRequestMethodNotSupportedException e) throws Exception {
        log.error("不允许使用此HTTP方法请求接口数据-------{}", e.getMessage());
        return exceptionIs(e,EasyResult.error(I18nUtils.getMessage(BusCode.A00007, e.getMessage())));
    }
}

