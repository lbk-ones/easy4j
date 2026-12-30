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
package io.github.lbkones.console;

import tools.jackson.databind.json.JsonMapper;
import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.context.api.cache.RedisMonitorQuery;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletConfig;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证控制台静态页面和查询接口沿用同一套访问认证。
 */
class ConsoleServletTest {
    /**
     * 通过控制台 Servlet 验证文案接口沿用登录认证，读取所属应用绑定的配置并保留未配置的默认值。
     *
     * @throws Exception Servlet 处理或 JSON 读取失败
     */
    @Test
    void exposesOnlyConfiguredAppearanceThroughAuthenticatedConsole() throws Exception {
        try (var context = new GenericApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("console-access", Map.of(
                    "easy4j.console.username", "reader",
                    "easy4j.console.password", "test-password")));
            context.refresh();
            var registration = new ConsoleConfig().consoleServlet(context);
            var servlet = registration.getServlet();
            var config = new MockServletConfig();
            registration.getInitParameters().forEach(config::addInitParameter);
            servlet.init(config);
            try {
                String path = "/api/appearance";
                var request = new MockHttpServletRequest("GET", "/app/e4j/console" + path);
                request.setContextPath("/app");
                request.setServletPath("/e4j/console");
                request.setPathInfo(path);
                var response = new MockHttpServletResponse();
                servlet.service(request, response);
                assertEquals(401, response.getStatus());

                request.addHeader("Authorization", "Basic " + Base64.getEncoder().encodeToString(
                        "reader:test-password".getBytes(StandardCharsets.UTF_8)));
                var mapper = JsonMapper.shared();
                response = new MockHttpServletResponse();
                servlet.service(request, response);
                assertEquals(200, response.getStatus());
                assertEquals("no-store", response.getHeader("Cache-Control"));
                assertEquals(mapper.valueToTree(Map.of(
                                "brandName", "Easy4j",
                                "brandSubtitle", "运维工作台",
                                "homeEyebrow", "EASY4J CONSOLE",
                                "homeTitle", "运维工作台",
                                "homeDescription", "应用运行状态与开发工具，一处掌握。",
                                "footerText", "")),
                        mapper.readTree(response.getContentAsString(StandardCharsets.UTF_8)));

                /*
                 * 保留一个缺省字段并显式清空副标题，区分未配置与主动隐藏。
                 * 同时加入无法绑定的其他模块配置，验证请求只绑定控制台子树。
                 */
                context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("console-appearance", Map.of(
                        "easy4j.server-port", "invalid",
                        "easy4j.console.appearance.brand-name", "订单平台",
                        "easy4j.console.appearance.brand-subtitle", "",
                        "easy4j.console.appearance.home-title", "运维中心",
                        "easy4j.console.appearance.home-description", "订单 <生产环境>",
                        "easy4j.console.appearance.footer-text", "平台运维团队")));
                response = new MockHttpServletResponse();
                servlet.service(request, response);
                assertEquals(200, response.getStatus());
                assertEquals(mapper.valueToTree(Map.of(
                                "brandName", "订单平台",
                                "brandSubtitle", "",
                                "homeEyebrow", "EASY4J CONSOLE",
                                "homeTitle", "运维中心",
                                "homeDescription", "订单 <生产环境>",
                                "footerText", "平台运维团队")),
                        mapper.readTree(response.getContentAsString(StandardCharsets.UTF_8)));
            } finally {
                servlet.destroy();
            }
        }
    }

    /**
     * 验证 Redis 新接口仍受控制台认证保护，窗口和缓存标识会传给所属应用的采样服务。
     *
     * @throws Exception Servlet 或 JSON 处理失败
     */
    @Test
    void redisMonitorUsesConsoleAuthenticationAndApplicationSamples() throws Exception {
        try (var context = new GenericApplicationContext()) {
            context.registerBean(RedisMonitorQuery.class, () -> (minutes, cacheId) -> {
                var cache = new RedisMonitorQuery.Cache("1", "orders", "fallback", "open",
                        Map.of("LOAD", 4L), Map.of("hitRatio", 0.75));
                var point = new RedisMonitorQuery.Point(1L, "ready", Map.of("loadPerSecond", 1.0));
                if (cacheId != null) {
                    assertEquals(5, minutes);
                    assertEquals("1", cacheId);
                }
                return new RedisMonitorQuery.Report(true, null, 15_000, 1L,
                        new RedisMonitorQuery.Node("offline", 1L, null, Map.of()), Map.of(), Map.of(),
                        1, List.of(cache), List.of(), List.of(point));
            });
            context.refresh();
            var servlet = new ConsoleServlet(context);
            var config = new MockServletConfig();
            config.addInitParameter("enableBasicAuth", "true");
            config.addInitParameter("username", "reader");
            config.addInitParameter("password", "test-password");
            servlet.init(config);
            try {
                for (String endpoint : List.of("overview", "trends", "caches", "nodes")) {
                    String path = "/api/redis/" + endpoint;
                    var request = new MockHttpServletRequest("GET", "/app/e4j/console" + path);
                    request.setContextPath("/app");
                    request.setServletPath("/e4j/console");
                    request.setPathInfo(path);
                    request.addParameter("minutes", "5");
                    request.addParameter("cacheId", "1");
                    var response = new MockHttpServletResponse();
                    servlet.service(request, response);
                    assertEquals(401, response.getStatus());
                    request.addHeader("Authorization", "Basic " + Base64.getEncoder().encodeToString(
                            "reader:test-password".getBytes(StandardCharsets.UTF_8)));
                    response = new MockHttpServletResponse();
                    servlet.service(request, response);
                    assertEquals(200, response.getStatus());
                    var json = JsonMapper.shared().readTree(response.getContentAsString(StandardCharsets.UTF_8));
                    assertTrue(json.path("available").asBoolean(), json::toString);
                    if ("overview".equals(endpoint)) {
                        assertEquals("offline", json.path("node").path("status").asString());
                        assertEquals(0.75, json.path("caches").path(0).path("metrics").path("hitRatio").asDouble());
                        assertEquals(1.0, json.path("cacheTrend").path(0).path("values").path("loadPerSecond").asDouble());
                    }
                }
            } finally {
                servlet.destroy();
            }
        }
    }

    /**
     * 校验 Java 实体输出沿用列表和权限字段的 JSON 名称，失败响应只包含可用状态及提示。
     *
     * @throws Exception 响应 JSON 读取失败
     */
    @Test
    void typedSnapshotsRetainConsoleJsonFields() throws Exception {
        var mapper = JsonMapper.shared();
        var user = new ConsoleResponses.User(1L, "reader", "查看者", null, true, 0);
        var snapshot = new ConsoleResponses.Snapshot<>(true, null, "数据库用户", List.of(user), 20, false, null);
        var data = mapper.readTree(JacksonUtil.toJsonContainNull(snapshot));
        assertTrue(data.path("available").asBoolean());
        assertEquals("1", data.path("records").path(0).path("user_id").asString());
        assertTrue(data.path("records").path(0).path("is_enabled").asBoolean());
        assertFalse(data.has("runningCount"));
        assertFalse(data.has("message"));

        var unavailable = new ConsoleResponses.Snapshot<>(false, "查询不可用", null, null, null, null, null);
        var failure = mapper.readTree(JacksonUtil.toJsonContainNull(unavailable));
        assertEquals(2, failure.size());
        assertEquals("查询不可用", failure.path("message").asString());
    }

    @Test
    void pageRequiresCredentialsAndLoadsFromClasspath() throws Exception {
        ConsoleServlet servlet = new ConsoleServlet();
        MockServletConfig config = new MockServletConfig();
        config.addInitParameter("enableBasicAuth", "true");
        config.addInitParameter("username", "reader");
        config.addInitParameter("password", "test-password");
        servlet.init(config);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/e4j/console/index.html");
        request.setServletPath("/e4j/console");
        MockHttpServletResponse response = new MockHttpServletResponse();
        servlet.service(request, response);
        assertEquals(401, response.getStatus());
        request.addHeader("Authorization", "Basic " + Base64.getEncoder().encodeToString(
                "reader:test-password".getBytes(StandardCharsets.UTF_8)));
        response = new MockHttpServletResponse();
        servlet.service(request, response);
        assertEquals(200, response.getStatus());
        assertTrue(response.getContentAsString().contains("Easy4j 运维工作台"));
        assertEquals("no-cache", response.getHeader("Cache-Control"));
    }

    @Test
    void apiRejectsUnauthenticatedRequests() throws Exception {
        ConsoleServlet servlet = new ConsoleServlet();
        MockServletConfig config = new MockServletConfig();
        config.addInitParameter("enableBasicAuth", "true");
        config.addInitParameter("username", "reader");
        config.addInitParameter("password", "test-password");
        servlet.init(config);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/e4j/console/api/logs/requests");
        request.setServletPath("/e4j/console");
        MockHttpServletResponse response = new MockHttpServletResponse();
        servlet.service(request, response);
        assertEquals(401, response.getStatus());
        servlet.destroy();
    }

    /**
     * 验证应用配置上下文路径时，工具页面仍通过控制台 Servlet 加载并要求登录。
     *
     * @throws Exception Servlet 初始化、处理请求或读取响应内容时出错
     */
    @Test
    void toolkitPageSharesConsoleAuthenticationUnderAContextPath() throws Exception {
        ConsoleServlet servlet = new ConsoleServlet();
        MockServletConfig config = new MockServletConfig();
        config.addInitParameter("enableBasicAuth", "true");
        config.addInitParameter("username", "reader");
        config.addInitParameter("password", "test-password");
        servlet.init(config);
        try {
            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/app/e4j/console/tools/intranet-toolkit.html");
            request.setContextPath("/app");
            request.setServletPath("/e4j/console");
            request.setPathInfo("/tools/intranet-toolkit.html");

            MockHttpServletResponse response = new MockHttpServletResponse();
            servlet.service(request, response);
            assertEquals(401, response.getStatus());

            request.addHeader("Authorization", "Basic " + Base64.getEncoder().encodeToString(
                    "reader:test-password".getBytes(StandardCharsets.UTF_8)));
            response = new MockHttpServletResponse();
            servlet.service(request, response);
            assertEquals(200, response.getStatus());
            assertTrue(response.getContentType().startsWith("text/html"));
            assertTrue(response.getContentAsString().contains("<title>内网工具集 · V5</title>"));
            assertEquals("no-cache", response.getHeader("Cache-Control"));
        } finally {
            servlet.destroy();
        }
    }

    /**
     * 验证监控入口、构建产物及接口来自同一个受认证的 Servlet。
     * 使用非根上下文路径检查入口生成的资源地址可由控制台实际读取。
     *
     * @throws Exception Servlet 初始化或处理请求失败
     */
    @Test
    void rpcMonitorPageAndTrendUseConsoleAuthentication() throws Exception {
        ConsoleServlet servlet = new ConsoleServlet();
        MockServletConfig config = new MockServletConfig();
        config.addInitParameter("enableBasicAuth", "true");
        config.addInitParameter("username", "reader");
        config.addInitParameter("password", "test-password");
        servlet.init(config);
        try {
            for (String path : new String[]{"/tools/rpc-monitor.html", "/api/rpc-monitor/trend"}) {
                MockHttpServletRequest request = new MockHttpServletRequest("GET", "/app/e4j/console" + path);
                request.setContextPath("/app");
                request.setServletPath("/e4j/console");
                request.setPathInfo(path);
                MockHttpServletResponse response = new MockHttpServletResponse();
                servlet.service(request, response);
                assertEquals(401, response.getStatus());
                String authorization = "Basic " + Base64.getEncoder().encodeToString(
                        "reader:test-password".getBytes(StandardCharsets.UTF_8));
                request.addHeader("Authorization", authorization);
                response = new MockHttpServletResponse();
                servlet.service(request, response);
                assertEquals(200, response.getStatus());
                String content = response.getContentAsString(StandardCharsets.UTF_8);
                assertTrue(content
                        .contains(path.endsWith(".html") ? "<title>微服务 RPC 监控 · Easy4j</title>" : "\"available\":false"));
                if (path.endsWith(".html")) {
                    verifyMonitorAssets(servlet, content, authorization);
                }
            }
        } finally {
            servlet.destroy();
        }
    }

    /**
     * 按入口中的相对地址访问前端构建产物，验证脚本和样式经过相同认证配置。
     *
     * @param servlet 当前测试的控制台 Servlet
     * @param html 监控入口的实际响应内容
     * @param authorization 测试登录的 Basic 认证头
     * @throws Exception 静态资源请求或响应读取失败
     */
    private void verifyMonitorAssets(ConsoleServlet servlet, String html, String authorization) throws Exception {
        var assets = Pattern.compile("(?:src|href)=\"\\./(rpc-monitor-assets/[^\"]+)\"").matcher(html);
        boolean script = false;
        boolean stylesheet = false;
        while (assets.find()) {
            String asset = "/tools/" + assets.group(1);
            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/app/e4j/console" + asset);
            request.setContextPath("/app");
            request.setServletPath("/e4j/console");
            request.setPathInfo(asset);
            var response = new MockHttpServletResponse();
            servlet.service(request, response);
            assertEquals(401, response.getStatus());
            request.addHeader("Authorization", authorization);
            response = new MockHttpServletResponse();
            servlet.service(request, response);
            assertEquals(200, response.getStatus());
            assertTrue(response.getContentAsByteArray().length > 0);
            script |= asset.endsWith(".js");
            stylesheet |= asset.endsWith(".css");
        }
        assertTrue(script);
        assertTrue(stylesheet);
    }
}
