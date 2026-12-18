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
package io.github.lbkones.common.utils.servletmvc;

import io.github.lbkones.pure.bean.BeanUtil;
import io.github.lbkones.pure.bean.BeanUtil.CopyOptions;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.core.GenericTypeResolver;
import org.springframework.core.MethodParameter;
import org.springframework.core.convert.ConversionException;
import org.springframework.core.convert.TypeDescriptor;
import org.springframework.core.convert.support.DefaultConversionService;
import org.springframework.util.ClassUtils;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.lang.reflect.Type;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

final class HandlerArguments {

    private final Binding[] bindings;

    HandlerArguments(Method method, Method declaredMethod, Class<?> targetClass, Set<String> pathVariables) {
        Parameter[] parameters = method.getParameters();
        Parameter[] declared = declaredMethod.getParameters();
        bindings = new Binding[parameters.length];
        for (int i = 0; i < parameters.length; i++) {
            MethodParameter descriptor = new MethodParameter(method, i).withContainingClass(targetClass);
            bindings[i] = describe(descriptor, declared[i], targetClass, pathVariables);
        }
    }

    Object[] resolve(ServletHandler handler, Predicate<Class<?>> skipClass) {
        Object[] arguments = new Object[bindings.length];
        for (int i = 0; i < bindings.length; i++) {
            arguments[i] = bindings[i].resolve(handler, skipClass);
        }
        return arguments;
    }

    private static Binding describe(MethodParameter parameter, Parameter declared, Class<?> targetClass,
                                    Set<String> pathVariables) {
        Parameter implementation = parameter.getParameter();
        Input input = inputOf(implementation);
        Parameter annotated = implementation;
        if (input == null && !implementation.equals(declared)) {
            input = inputOf(declared);
            annotated = declared;
        }
        MethodParameter nested = parameter.nestedIfOptional();
        TypeDescriptor target = new TypeDescriptor(nested);
        boolean optional = parameter.getParameterType() == Optional.class;
        if (input == null) {
            Source source = implicitSource(target.getType());
            return new Binding(source, implementation.getName(), false, optional, target, null);
        }
        if (input.source() == Source.BODY) {
            Type bodyType = GenericTypeResolver.resolveType(nested.getNestedGenericParameterType(), targetClass);
            if (bodyType instanceof Class<?> bodyClass) {
                bodyType = ClassUtils.resolvePrimitiveIfNecessary(bodyClass);
            }
            return new Binding(Source.BODY, null, input.required(), optional, target, bodyType);
        }
        Parameter fallback = annotated == implementation ? declared : implementation;
        String name = parameterName(input.name(), annotated, fallback);
        if (input.source() == Source.PATH && !pathVariables.contains(name)) {
            throw new IllegalStateException("路由未声明路径变量 " + name + "，方法 " + parameter.getExecutable());
        }
        return new Binding(input.source(), name, input.required(), optional, target, null);
    }

    private static Source implicitSource(Class<?> type) {
        if (HttpServletRequest.class.isAssignableFrom(type)) {
            return Source.REQUEST;
        }
        if (HttpServletResponse.class.isAssignableFrom(type)) {
            return Source.RESPONSE;
        }
        if (ServletHandler.class.isAssignableFrom(type)) {
            return Source.HANDLER;
        }
        return Source.FORM_BEAN;
    }

    private static Input inputOf(Parameter parameter) {
        Input input = null;
        for (Annotation annotation : parameter.getAnnotations()) {
            Input candidate = inputOf(annotation);
            if (candidate != null) {
                if (input != null) {
                    throw new IllegalStateException("一个方法参数只能声明一种绑定来源，参数 " + parameter);
                }
                input = candidate;
            }
        }
        return input;
    }

    private static Input inputOf(Annotation annotation) {
        if (annotation instanceof UParam query) {
            return new Input(Source.QUERY, query.value(), query.required());
        }
        if (annotation instanceof UPath path) {
            return new Input(Source.PATH, path.value(), true);
        }
        if (annotation instanceof UCookie cookie) {
            return new Input(Source.COOKIE, cookie.value(), cookie.required());
        }
        if (annotation instanceof UBody body) {
            return new Input(Source.BODY, null, body.required());
        }
        if (annotation instanceof UAttr attribute) {
            return new Input(Source.ATTRIBUTE, attribute.value(), attribute.required());
        }
        if (annotation instanceof USession session) {
            return new Input(Source.SESSION, session.value(), session.required());
        }
        return null;
    }

    private static String parameterName(String name, Parameter annotated, Parameter fallback) {
        if (!name.isBlank()) {
            return name;
        }
        if (annotated.isNamePresent()) {
            return annotated.getName();
        }
        if (fallback.isNamePresent()) {
            return fallback.getName();
        }
        throw new IllegalStateException("请指定请求绑定名称或使用 -parameters 编译 " + annotated.getDeclaringExecutable());
    }

    private static Object formBean(ServletHandler handler, Class<?> type, Predicate<Class<?>> skipClass) {
        if (skipClass.test(type)) {
            return null;
        }
        try {
            return BeanUtil.toBean(handler.getFormDataMap(), type,
                    new CopyOptions(true, true, Set.of()));
        } catch (IllegalArgumentException e) {
            throw new ServletHandler.BadRequestException("表单或查询参数格式不正确", e);
        }
    }

    private static Object queryValue(HttpServletRequest request, String name, Class<?> type) {
        try {
            return type.isArray() || Collection.class.isAssignableFrom(type)
                    ? request.getParameterValues(name) : request.getParameter(name);
        } catch (IllegalStateException | IllegalArgumentException e) {
            throw new ServletHandler.BadRequestException("无法读取请求参数 " + name, e);
        }
    }

    private static Object cookieValue(HttpServletRequest request, String name, Class<?> type) {
        Cookie[] cookies = request.getCookies();
        if (cookies != null) {
            for (Cookie cookie : cookies) {
                if (name.equals(cookie.getName())) {
                    return type == Cookie.class ? cookie : cookie.getValue();
                }
            }
        }
        return null;
    }

    private static Object sessionValue(HttpServletRequest request, String name) {
        HttpSession session = request.getSession(false);
        return session == null ? null : session.getAttribute(name);
    }

    private enum Source {
        QUERY("请求参数"), PATH("路径参数"), COOKIE("Cookie"), BODY("JSON 请求体"),
        ATTRIBUTE("请求属性"), SESSION("会话属性"), REQUEST("Servlet 请求"),
        RESPONSE("Servlet 响应"), HANDLER("ServletHandler 参数"), FORM_BEAN("表单参数");

        private final String label;

        Source(String label) {
            this.label = label;
        }
    }

    private record Input(Source source, String name, boolean required) {
    }

    private record Binding(Source source, String name, boolean required, boolean optional,
                           TypeDescriptor target, Type bodyType) {

        Object resolve(ServletHandler handler, Predicate<Class<?>> skipClass) {
            HttpServletRequest request = handler.getRequest();
            Class<?> type = target.getType();
            Object value = switch (source) {
                case QUERY -> queryValue(request, name, type);
                case PATH -> handler.getPathVariables().get(name);
                case COOKIE -> cookieValue(request, name, type);
                case BODY -> handler.getBody(bodyType);
                case ATTRIBUTE -> request.getAttribute(name);
                case SESSION -> sessionValue(request, name);
                case REQUEST -> request;
                case RESPONSE -> handler.getResponse();
                case HANDLER -> handler;
                case FORM_BEAN -> formBean(handler, type, skipClass);
            };
            if (value != null && !ClassUtils.isAssignableValue(type, value)) {
                value = convert(value);
            }
            if (value == null && (required || type.isPrimitive())) {
                throw new ServletHandler.BadRequestException("缺少" + label());
            }
            return optional ? Optional.ofNullable(value) : value;
        }

        private Object convert(Object value) {
            try {
                return DefaultConversionService.getSharedInstance()
                        .convert(value, TypeDescriptor.forObject(value), target);
            } catch (ConversionException e) {
                throw new ServletHandler.BadRequestException(label() + "格式不正确", e);
            }
        }

        private String label() {
            return name == null ? source.label : source.label + " " + name;
        }
    }
}
