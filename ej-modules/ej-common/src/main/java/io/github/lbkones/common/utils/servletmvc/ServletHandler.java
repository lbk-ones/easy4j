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
import io.github.lbkones.pure.io.MimeType;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.exc.InvalidDefinitionException;
import io.github.lbkones.common.utils.json.JacksonUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.AccessLevel;
import lombok.Data;
import lombok.Getter;
import lombok.Setter;
import org.springframework.util.StreamUtils;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Method;
import java.lang.reflect.Type;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * 保存一次 Servlet 路由分发的路径、表单和请求体。实例仅服务当前请求，按目标类型缓存绑定结果，
 * 请求流由 Servlet 容器管理，不在线程之间共享处理状态。
 */
@Data
public class ServletHandler {

    private Method method;
    private String url;
    private Map<String, String> formDataMap;
    @Setter(AccessLevel.NONE)
    private Map<String, String> pathVariables = Map.of();
    HttpServletRequest request;
    HttpServletResponse response;
    Object body;

    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private String bodyText;

    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private Type bodyType;

    public void setRequest(HttpServletRequest request) {
        if (this.request != request) {
            if (this.request != null) {
                formDataMap = null;
                pathVariables = Map.of();
                setBody(null);
            }
            bodyText = null;
            this.request = request;
        }
    }

    public Map<String, String> getFormDataMap() {
        if (formDataMap == null && request != null) {
            Map<String, String> values = new HashMap<>();
            try {
                Enumeration<String> names = request.getParameterNames();
                while (names.hasMoreElements()) {
                    String name = names.nextElement();
                    values.put(name, request.getParameter(name));
                }
            } catch (IllegalStateException | IllegalArgumentException e) {
                throw new BadRequestException("无法读取表单或查询参数", e);
            }
            formDataMap = values;
        }
        return formDataMap;
    }

    void setPathVariables(Map<String, String> pathVariables) {
        this.pathVariables = Map.copyOf(pathVariables);
    }

    public void setBody(Object body) {
        this.body = body;
        bodyType = null;
    }

    /**
     * 读取一次请求文本，用 Jackson 3 按声明类型绑定，拒绝同一请求内的多个根值。
     *
     * @param type 非空的请求体目标类型，支持泛型
     * @return 已绑定的请求对象，空白正文或 JSON null 返回 null
     * @throws BadRequestException 请求体无法读取或 JSON 格式不正确
     * @throws IllegalStateException 目标类型不能用于 JSON 反序列化
     * @throws NullPointerException 未提供目标类型
     */
    public Object getBody(Type type) {
        Objects.requireNonNull(type, "请求体类型不能为空");
        if (type.equals(bodyType) || (bodyType == null && body != null)) {
            return body;
        }
        try {
            if (bodyText == null) {
                String encoding = request.getCharacterEncoding();
                bodyText = StreamUtils.copyToString(request.getInputStream(),
                        encoding == null ? StandardCharsets.UTF_8 : Charset.forName(encoding));
            }
        } catch (IOException | IllegalArgumentException e) {
            throw new BadRequestException("无法读取请求体", e);
        }
        if (bodyText.trim().isEmpty()) {
            return null;
        }
        try {
            ObjectMapper mapper = JacksonUtil.getMapper();
            body = mapper.readerFor(mapper.constructType(type))
                    .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .readValue(bodyText);
            bodyType = type;
            return body;
        } catch (InvalidDefinitionException e) {
            throw new IllegalStateException("JSON 请求体绑定类型无效 " + type.getTypeName(), e);
        } catch (JacksonException e) {
            throw new BadRequestException("JSON 请求体格式不正确", e);
        }
    }

    public <T> Optional<T> getFormOrQuery(Class<T> type) {
        Map<String, String> values = getFormDataMap();
        if (values == null || values.isEmpty()) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(JacksonUtil.getMapper().convertValue(values, type));
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("表单或查询参数格式不正确", e);
        }
    }

    /**
     * 返回 JSON。字符序列可以传入已序列化的 JSON。
     */
    public void responseJson(Object object) {
        if (object != null) {
            String json = object instanceof CharSequence ? object.toString() : JacksonUtil.toJsonContainNull(object);
            writeText(response, MimeType.APPLICATION_JSON, json);
        }
    }

    static void writeText(HttpServletResponse response, MimeType mimeType, String content) {
        response.setContentType(mimeType.getFullMimeTypeWithUtf8());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        try {
            response.getWriter().write(content);
            response.flushBuffer();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static final class BadRequestException extends RuntimeException {
        BadRequestException(String message) {
            super(message);
        }

        BadRequestException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
