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
package io.github.lbkones.common.utils;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.net.HttpUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 使用回环地址的 JDK HTTP 服务验证请求创建、正文处理和文件操作。
 * 每个测试按需启动的服务与执行器均在测试结束后释放。
 */
class HttpUtilTest {

    private HttpServer server;
    private ExecutorService executor;
    private String baseUrl;

    /**
     * 在随机端口启动本地服务，注册用于断言的响应。
     *
     * @throws IOException 服务无法监听本地端口时抛出
     */
    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        executor = Easy4jThreads.newFixedThreadPool(2, "http-util-test-");
        server.setExecutor(executor);
        server.createContext("/echo", HttpUtilTest::echo);
        server.createContext("/redirect", exchange -> {
            try (exchange) {
                exchange.getResponseHeaders().set("Location", "/echo");
                exchange.sendResponseHeaders(302, -1);
            }
        });
        server.createContext("/latin", exchange -> send(exchange, 200, "text/plain; charset=\"ISO-8859-1\"",
                "café".getBytes(StandardCharsets.ISO_8859_1)));
        server.createContext("/error", exchange ->
                send(exchange, 503, "text/plain", "error".getBytes(StandardCharsets.UTF_8)));
        server.createContext("/partial", exchange -> {
            try (exchange) {
                exchange.getResponseHeaders().set("Connection", "close");
                exchange.sendResponseHeaders(200, 10);
                exchange.getResponseBody().write(new byte[]{1, 2, 3});
            }
        });
        server.createContext("/gzip", exchange -> {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            try (GZIPOutputStream gzip = new GZIPOutputStream(output)) {
                gzip.write("downloaded".getBytes(StandardCharsets.UTF_8));
            }
            exchange.getResponseHeaders().set("Content-Encoding", "gzip");
            send(exchange, 200, "text/plain", output.toByteArray());
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /**
     * 停止本地 HTTP 服务并关闭测试线程池。
     */
    @AfterEach
    void stopServer() {
        server.stop(0);
        executor.shutdownNow();
    }

    /**
     * 混用单项和批量表单时应替换原始请求体，按首次插入顺序发送并且只编码一次。
     */
    @Test
    void appendsAndUpdatesFormFieldsInOrder() {
        HttpUtil.Request request = HttpUtil.createPost(baseUrl + "/echo")
                .body("original")
                .form("user", "first")
                .form(Map.of("field", "a+b &="))
                .form("user", "last");
        assertThat(request.execute().body()).endsWith("|user=last&field=a%2Bb+%26%3D");
        assertThatThrownBy(() -> request.form(null, "value")).isInstanceOf(NullPointerException.class);
    }

    /**
     * 通过同步和异步入口检查参数转义、扩展动词及默认字符集选择。
     *
     * @throws Exception 异步请求未成功完成时抛出
     */
    @Test
    void supportsQueryFormCharsetAndAsynchronousRequests() throws Exception {
        assertThat(HttpUtil.get(baseUrl + "/echo?fixed=1", Map.of("q", "a b+")))
                .startsWith("GET|fixed=1&q=a%20b%2B|");
        assertThat(HttpUtil.post(baseUrl + "/echo", Map.of("q", List.of("a b", "c"))))
                .endsWith("|q=a+b&q=c");
        assertThat(HttpUtil.get(baseUrl + "/latin")).isEqualTo("café");
        assertThat(HttpUtil.get(baseUrl + "/latin", StandardCharsets.ISO_8859_1)).isEqualTo("café");
        assertThat(HttpUtil.post(baseUrl + "/echo", "{\"code\":1}")).isEqualTo("POST|||{\"code\":1}");

        HttpUtil.Response response = HttpUtil.createRequest("PATCH", baseUrl + "/echo")
                .header("X-Test", "value")
                .body("body")
                .executeAsync().get(10, TimeUnit.SECONDS);
        assertThat(response.isOk()).isTrue();
        assertThat(response.body()).isEqualTo("PATCH||value|body");
        assertThat(response.header("CONTENT-TYPE")).isEqualTo("text/plain; charset=UTF-8");
    }

    /**
     * 验证请求可控制重定向，且错误响应正常保留状态码和响应正文。
     */
    @Test
    void exposesRedirectsAndErrorResponses() {
        assertThat(HttpUtil.createGet(baseUrl + "/redirect").execute().getStatus()).isEqualTo(302);
        assertThat(HttpUtil.createGet(baseUrl + "/redirect").setFollowRedirects(true).execute().body())
                .startsWith("GET|");

        HttpUtil.Response error = HttpUtil.createGet(baseUrl + "/error").execute();
        assertThat(error.isOk()).isFalse();
        assertThat(error.getStatus()).isEqualTo(503);
        assertThat(error.body()).isEqualTo("error");
        assertThat(HttpUtil.get(baseUrl + "/redirect")).isEmpty();
        assertThat(HttpUtil.get(baseUrl + "/error")).isEqualTo("error");
        assertThat(HttpUtil.post(baseUrl + "/error", "payload")).isEqualTo("error");
    }

    /**
     * 验证简单文本请求会解压完整响应，并报告声明长度与实际正文不一致的情况。
     */
    @Test
    void decompressesCompleteTextAndRejectsTruncatedResponses() {
        assertThat(HttpUtil.get(baseUrl + "/gzip")).isEqualTo("downloaded");
        assertThatThrownBy(() -> HttpUtil.get(baseUrl + "/partial", 1_000))
                .isInstanceOf(UncheckedIOException.class);
    }

    /**
     * 验证多部分请求包含普通字段和文件，下载可解压并在失败时保留原文件。
     *
     * @param directory JUnit 自动清理的测试目录
     * @throws IOException 无法读写测试文件时抛出
     */
    @Test
    void uploadsMultipartAndSafelyReplacesDownloadedFiles(@TempDir Path directory) throws IOException {
        Path upload = Files.writeString(directory.resolve("sample.txt"), "payload");
        String received = HttpUtil.createPost(baseUrl + "/echo")
                .form(Map.of("field", "value"))
                .multipart("upload", upload)
                .execute().body();
        assertThat(received).contains("name=\"field\"", "value", "filename=\"sample.txt\"", "payload");

        Path target = Files.writeString(directory.resolve("result.txt"), "original");
        assertThatThrownBy(() -> HttpUtil.downloadFile(baseUrl + "/error", target))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("503");
        assertThat(Files.readString(target)).isEqualTo("original");
        assertThat(HttpUtil.downloadFile(baseUrl + "/gzip", target)).isEqualTo(10);
        assertThat(Files.readString(target)).isEqualTo("downloaded");
        assertThat(HttpUtil.downloadBytes(baseUrl + "/gzip")).containsExactly("downloaded".getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 验证多值和空值参数的编码规则以及非 HTTP 地址的校验行为。
     */
    @Test
    void encodesRepeatedParametersAndValidatesAddresses() {
        assertThat(HttpUtil.toParams(Map.of("key", List.of("a b", "c+d")))).isEqualTo("key=a%20b&key=c%2Bd");
        assertThat(HttpUtil.decodeParams("?key=a+b&key=c%2Bd#fragment", StandardCharsets.UTF_8))
                .containsEntry("key", List.of("a b", "c+d"));
        assertThat(HttpUtil.decodeParamMap("key=first&key=second", StandardCharsets.UTF_8))
                .containsEntry("key", "first");
        assertThat(HttpUtil.buildBasicAuth("a", "b", StandardCharsets.UTF_8)).isEqualTo("Basic YTpi");
        assertThat(HttpUtil.getMimeType("file.bin", "fallback")).isEqualTo("application/octet-stream");
        assertThat(HttpUtil.getMimeType("file.unknown", "fallback")).isEqualTo("fallback");
        assertThat(HttpUtil.isHttp("file:/local")).isFalse();
        assertThat(HttpUtil.isHttps("https://example.invalid")).isTrue();
        assertThatThrownBy(() -> HttpUtil.createGet("file:/local")).isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * 回送请求方法、参数、业务头和正文，供客户端断言发送结果。
     *
     * @param exchange 当前服务端请求与响应交换
     * @throws IOException 请求读取或响应写入失败时抛出
     */
    private static void echo(HttpExchange exchange) throws IOException {
        String query = exchange.getRequestURI().getRawQuery();
        String header = exchange.getRequestHeaders().getFirst("X-Test");
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        String text = exchange.getRequestMethod() + "|" + (query == null ? "" : query) + "|"
                + (header == null ? "" : header) + "|" + body;
        send(exchange, 200, "text/plain; charset=UTF-8", text.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 写出固定长度的服务端响应并关闭请求交换。
     *
     * @param exchange    当前请求与响应交换
     * @param status      HTTP 响应状态
     * @param contentType 响应媒体类型
     * @param bytes       完整响应字节
     * @throws IOException 响应发送失败时抛出
     */
    private static void send(HttpExchange exchange, int status, String contentType, byte[] bytes) throws IOException {
        try (exchange) {
            exchange.getResponseHeaders().set("Content-Type", contentType);
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }
}
