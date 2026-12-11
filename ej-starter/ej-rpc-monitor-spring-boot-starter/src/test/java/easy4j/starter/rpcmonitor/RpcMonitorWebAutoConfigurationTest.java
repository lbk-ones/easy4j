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
package easy4j.starter.rpcmonitor;

import easy4j.infra.rpc.monitor.query.RpcMonitorQuery;
import easy4j.infra.rpc.monitor.query.RpcMonitorQueryAutoConfiguration;
import easy4j.infra.rpc.monitor.query.RpcMonitorResponses;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletConfig;
import org.springframework.util.ClassUtils;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 验证独立监控只依赖查询接口，页面和响应均经过同一身份验证。
 */
class RpcMonitorWebAutoConfigurationTest {
    /**
     * 使用独立查询地址初始化监控查询 Bean 并装配 Servlet，无需应用主数据源。
     */
    @Test
    void configuresStandaloneReaderFromJdbcSettings() {
        new WebApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(RpcMonitorQueryAutoConfiguration.class, RpcMonitorWebAutoConfiguration.class))
                .withPropertyValues("easy4j.rpc-monitor.query.enabled=true",
                        "easy4j.rpc-monitor.query.datasource.url=jdbc:h2:mem:standalone-config",
                        "easy4j.rpc-monitor.query.datasource.username=sa",
                        "easy4j.console.username=reader", "easy4j.console.password=test-password")
                .run(context -> assertThat(context).hasSingleBean(RpcMonitorQuery.class).hasBean("rpcMonitorServlet"));
    }

    /**
     * 使用内存中的查询实现启动独立入口，验证凭据、静态资源和实体响应。
     *
     * @throws Exception 模拟查询或 Servlet 请求失败
     */
    @Test
    void servesMonitorAndTypedQueryWithAuthentication() throws Exception {
        RpcMonitorQuery reader = mock(RpcMonitorQuery.class);
        when(reader.instances()).thenReturn(new RpcMonitorResponses.Instances(
                true, null, 15_000L, 1L, List.of(), List.of("inventory")));

        new WebApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(RpcMonitorWebAutoConfiguration.class))
                .withBean(RpcMonitorQuery.class, () -> reader)
                .withPropertyValues("easy4j.console.username=reader", "easy4j.console.password=test-password")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(ClassUtils.isPresent("easy4j.infra.rpc.monitor.RpcMonitorCollector", context.getClassLoader()))
                            .isFalse();
                    ServletRegistrationBean<?> registration = context.getBean("rpcMonitorServlet", ServletRegistrationBean.class);
                    assertThat(registration.getUrlMappings()).containsExactly("/e4j/rpc-monitor/*");
                    var servlet = (RpcMonitorServlet) registration.getServlet();
                    var config = new MockServletConfig();
                    registration.getInitParameters().forEach(config::addInitParameter);
                    servlet.init(config);
                    try {
                        for (String path : List.of("/tools/rpc-monitor.html", "/api/rpc-monitor/instances")) {
                            var request = new MockHttpServletRequest("GET", "/app/e4j/rpc-monitor" + path);
                            request.setContextPath("/app");
                            request.setServletPath("/e4j/rpc-monitor");
                            request.setPathInfo(path);
                            var unauthorized = new MockHttpServletResponse();
                            servlet.service(request, unauthorized);
                            assertThat(unauthorized.getStatus()).isEqualTo(401);

                            request.addHeader("Authorization", "Basic " + Base64.getEncoder().encodeToString(
                                    "reader:test-password".getBytes(StandardCharsets.UTF_8)));
                            var response = new MockHttpServletResponse();
                            servlet.service(request, response);
                            assertThat(response.getStatus()).isEqualTo(200);
                            if (path.endsWith(".html")) {
                                assertThat(response.getContentAsString(StandardCharsets.UTF_8))
                                        .contains("微服务 RPC 监控", "rpc-monitor-assets/");
                            } else {
                                assertThat(response.getContentAsString(StandardCharsets.UTF_8))
                                        .contains("\"available\":true", "\"services\":[\"inventory\"]", "\"instances\":[]")
                                        .doesNotContain("\"message\"");
                            }
                        }
                    } finally {
                        servlet.destroy();
                    }
                });
    }
}
