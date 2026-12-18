package io.github.lbkones.scastarter.example.nacos5;

import io.github.lbkones.context.api.sca.NacosInvokeDto;
import io.github.lbkones.scregistrynacos.NamingServerInvoker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

/**
 * 从 Nacos 调用入口验证 RestClient 的请求编码、错误与二进制处理。
 * 每个用例独享内存传输层，直连模式不应启动命名客户端。
 */
class NamingServerInvokerTest {
    private static final String ORIGIN = "https://orders.example/";
    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final NamingServerInvoker invoker = new NamingServerInvoker("127.0.0.1:1", builder.build());

    /**
     * 关闭调用器并核对本次请求均到达预期地址。
     *
     * @throws Exception 意外创建的命名客户端关闭失败
     */
    @AfterEach
    void close() throws Exception {
        invoker.destroy();
        server.verify();
    }

    /**
     * 无令牌的直连 GET 要保留查询值，特殊字符只编码一次。
     * 原样返回响应，防止反序列化再写入导致数字精度或显式空字段丢失。
     */
    @Test
    void encodesQueryOnceAndReturnsOriginalJson() {
        String json = "{\"amount\":0.0001200,\"empty\":null}";
        server.expect(requestTo(ORIGIN + "search?q=%E4%B8%AD%20a%2Bb%26x%3D%25"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("X-Request", "lookup"))
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
        HttpHeaders original = new HttpHeaders();
        original.set("X-Request", "lookup");
        var request = NacosInvokeDto.builder().origin(ORIGIN).path("search").resetHeader(true)
                .httpHeaders(HttpHeaders.readOnlyHttpHeaders(original))
                .paramMap(Map.of("q", "中 a+b&x=%")).build();
        assertEquals(json, invoker.get(request));
        assertNull(original.getContentType());
    }

    /**
     * 表单参数只进入正文。PUT 使用 JSON，调用器不得修改调用方复用的请求头。
     */
    @Test
    void writesFormAndJsonWithoutChangingHeaders() {
        server.expect(requestTo(ORIGIN + "orders"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_FORM_URLENCODED))
                .andExpect(content().string("q=a%2Bb+c"))
                .andRespond(withSuccess("ok", MediaType.TEXT_PLAIN));
        server.expect(requestTo(ORIGIN + "orders"))
                .andExpect(method(HttpMethod.PUT))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().string("{\"count\":2}"))
                .andRespond(withNoContent());
        var headers = new HttpHeaders();
        var form = NacosInvokeDto.builder().origin(ORIGIN).path("/orders").resetHeader(true)
                .httpHeaders(headers).paramMap(Map.of("q", "a+b c")).build();
        assertEquals("ok", invoker.post(form));
        var update = NacosInvokeDto.builder().origin(ORIGIN).path("/orders").resetHeader(true)
                .httpHeaders(headers).isJson(true).body(Map.of("count", 2)).build();
        assertNull(invoker.put(update));
        assertNull(headers.getContentType());
    }

    /**
     * 显式指定的媒体类型优先于默认表单和 JSON 标记，单值对象保持原来的层次。
     */
    @Test
    void honorsExplicitMediaType() {
        server.expect(requestTo(ORIGIN + "items"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().string("{\"count\":2}"))
                .andRespond(withSuccess("ok", MediaType.TEXT_PLAIN));
        server.expect(requestTo(ORIGIN + "items"))
                .andExpect(content().string("count=2"))
                .andRespond(withNoContent());
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        var request = NacosInvokeDto.builder().origin(ORIGIN).path("items").resetHeader(true)
                .httpHeaders(headers).body(Map.of("count", 2)).build();
        assertEquals("ok", invoker.post(request));
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
        request.setJson(true);
        assertNull(invoker.post(request));
    }

    /**
     * 带参数的二进制类型也要保留原始字节，复用请求描述时清空上次结果。
     * 上游拒绝请求时保留状态异常，关闭调用器后不得发出新请求。
     *
     * @throws Exception 命名服务关闭失败
     */
    @Test
    void keepsBinaryAndHttpErrorSeparate() throws Exception {
        byte[] bytes = {0, (byte) 0xff, (byte) 0x80};
        server.expect(requestTo(ORIGIN + "report"))
                .andRespond(withSuccess(bytes, MediaType.parseMediaType("application/octet-stream;version=1")));
        server.expect(requestTo(ORIGIN + "report")).andExpect(method(HttpMethod.DELETE))
                .andRespond(withBadRequest().body("invalid"));
        var request = NacosInvokeDto.builder().origin(ORIGIN).path("report").resetHeader(true)
                .method(HttpMethod.GET).build();
        assertNull(invoker.exe(request));
        assertArrayEquals(bytes, request.getResData());
        var failure = assertThrows(HttpClientErrorException.BadRequest.class, () -> invoker.delete(request));
        assertEquals("invalid", failure.getResponseBodyAsString());
        assertNull(request.getResData());
        invoker.destroy();
        assertThrows(IllegalStateException.class, () -> invoker.get(request));
    }
}
