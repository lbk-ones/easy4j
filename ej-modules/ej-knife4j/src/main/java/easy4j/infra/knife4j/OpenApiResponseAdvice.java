package easy4j.infra.knife4j;

import com.fasterxml.jackson.databind.util.RawValue;
import org.springdoc.webmvc.api.MultipleOpenApiWebMvcResource;
import org.springdoc.webmvc.api.OpenApiWebMvcResource;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

import java.nio.charset.StandardCharsets;

/**
 * 仅适配 Springdoc 默认文档和分组文档。Easy4j 优先使用 Jackson 2 处理 JSON，
 * 在这里防止已生成的 JSON 文档被二次编码。YAML 文档由原生字节流转换器输出，
 * 业务接口保留原有序列化方式。
 */
@ControllerAdvice(assignableTypes = {OpenApiWebMvcResource.class, MultipleOpenApiWebMvcResource.class})
class OpenApiResponseAdvice implements ResponseBodyAdvice<Object> {

    /**
     * 仅处理 Jackson 接管的字节数组，原生字节流转换器可直接输出文档。
     *
     * @param returnType Springdoc 端点声明的返回值
     * @param converterType 本次响应选中的消息转换器
     * @return 是否需要进一步核对文档格式
     */
    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return returnType.getParameterType() == byte[].class
                && MappingJackson2HttpMessageConverter.class.isAssignableFrom(converterType);
    }

    /**
     * 将 Springdoc 自行序列化的 JSON 交给 Jackson 原样写出，保留空响应及 YAML。
     *
     * @param body 当前文档的 UTF-8 字节，允许为空
     * @param returnType 文档端点的返回值声明
     * @param contentType 协商后的响应类型
     * @param converterType 负责写出响应的转换器类型
     * @param request 当前文档请求
     * @param response 当前文档响应
     * @return 原始 JSON 文档或无需适配的响应体
     */
    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType contentType,
                                  Class<? extends HttpMessageConverter<?>> converterType,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        if (body instanceof byte[] bytes && MediaType.APPLICATION_JSON.includes(contentType)) {
            return new RawValue(new String(bytes, StandardCharsets.UTF_8));
        }
        return body;
    }
}
