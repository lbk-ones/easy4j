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
package io.github.lbkones.scconfignacos;

import com.alibaba.nacos.api.NacosFactory;
import com.alibaba.nacos.api.config.ConfigService;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.annotation.Configuration;
import org.springframework.cloud.autoconfigure.RefreshAutoConfiguration.RefreshProperties;
import org.springframework.cloud.context.config.ContextRefreshedWithApplicationEvent;
import org.springframework.cloud.context.environment.EnvironmentChangeEvent;
import org.springframework.cloud.context.refresh.ConfigDataContextRefresher;
import org.springframework.cloud.context.scope.refresh.RefreshScope;

import java.nio.file.Files;
import java.util.LinkedHashSet;
import java.util.Set;

import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.LinkedBlockingQueue;
import io.github.lbkones.configapi.ConfigCenterFactory;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assume.assumeTrue;

/**
 * 使用显式指定的鉴权 Nacos 验证Spring Cloud Alibaba的配置加载、刷新和删除。
 * 每个用例使用独立分组，结束后撤销测试配置并关闭连接。
 */
public class ScaNacosEnvironmentIntegrationTest {
    @Rule
    public TemporaryFolder files = new TemporaryFolder();

    /**
     * 验证没有本地引导配置时多个 Data ID 可以同时生效，且不同应用的订阅互不串值。
     */
    @Test
    public void loadsMultipleDataIdsWithoutALocalBootstrapConfiguration() throws Exception {
        String address = System.getenv("NACOS_TEST_ADDRESS");
        String password = System.getenv("NACOS_PASSWORD");
        assumeTrue(address != null && !address.isBlank() && password != null && !password.isBlank());
        String group = "ENV_TEST_" + UUID.randomUUID().toString().replace("-", "");
        Properties client = new Properties();
        client.setProperty("serverAddr", address);
        client.setProperty("username", "nacos");
        client.setProperty("password", password);
        client.setProperty("namespace", "public");
        ConfigService fixtures = NacosFactory.createConfigService(client);
        String first = "first.properties";
        String second = "second.properties";
        String other = "other.properties";
        try {
            publish(fixtures, group, first, "easy4j.server-port=${easy4j.review.port}\nreview.first=first");
            publish(fixtures, group, second, "easy4j.review.port=18081\neasy4j.server-name=review-app\nreview.second=second");
            publish(fixtures, group, other, "review.first=other-context");
            var application = new SpringApplication(App.class);
            application.setWebApplicationType(WebApplicationType.NONE);
            application.setDefaultProperties(Map.of(
                    "spring.config.location", files.newFolder().toURI().toString(),
                    "spring.cloud.nacos.discovery.enabled", false,
                    "spring.main.banner-mode", "off"));
            application.setLogStartupInfo(false);
            try (var context = application.run(
                    "--easy4j.nacos-url=" + address + "@nacos:${NACOS_PASSWORD}",
                    "--easy4j.nacos-namespace=public",
                    "--easy4j.nacos-group=" + group,
                    "--easy4j.data-ids=" + first + "," + second,
                    "--easy4j.review.port=18082")) {
                var environment = context.getEnvironment();
                assertEquals("first", environment.getProperty("review.first"));
                assertEquals("second", environment.getProperty("review.second"));
                // 命令行与远端同名时，远端引用与派生键都应采用远端值。
                assertEquals("18081", environment.getProperty("easy4j.review.port"));
                assertEquals("18081", environment.getProperty("easy4j.server-port"));
                assertEquals("18081", environment.getProperty("server.port"));
                assertEquals("review-app", environment.getProperty("spring.application.name"));
                var queue = new LinkedBlockingQueue<String>();
                assertEquals("first", ConfigCenterFactory.get(environment).subscribe("review.first",
                        (key, value, kind) -> queue.offer(value)));
                var sibling = new SpringApplication(App.class);
                sibling.setWebApplicationType(WebApplicationType.NONE);
                sibling.setDefaultProperties(Map.of(
                        "spring.config.location", files.newFolder().toURI().toString(),
                        "spring.cloud.nacos.discovery.enabled", false,
                        "spring.main.banner-mode", "off"));
                try (var secondContext = sibling.run(
                        "--easy4j.nacos-url=" + address + "@nacos:${NACOS_PASSWORD}", "--easy4j.nacos-namespace=public",
                        "--easy4j.nacos-group=" + group, "--easy4j.data-ids=" + other)) {
                    assertEquals("other-context", ConfigCenterFactory.get(secondContext.getEnvironment()).get("review.first"));
                    assertEquals("first", ConfigCenterFactory.get(environment).get("review.first"));
                    assertNull(queue.poll(300, TimeUnit.MILLISECONDS));
                }
            }
        } finally {
            try {
                fixtures.removeConfig(first, group);
                fixtures.removeConfig(second, group);
                fixtures.removeConfig(other, group);
            } finally {
                fixtures.shutDown();
            }
        }
    }

    /**
     * 验证远端占位符优先级、无效 YAML 不覆盖旧值、混合刷新和正常删除后的属性源清理与通知。
     *
     * @throws Exception 测试配置发布、读取或应用启动失败
     */
    @Test
    public void resolvesRemotePlaceholderAndRemovesDeletedYamlDocumentsOnRefresh() throws Exception {
        String address = System.getenv("NACOS_TEST_ADDRESS");
        String password = System.getenv("NACOS_PASSWORD");
        assumeTrue(address != null && !address.isBlank() && password != null && !password.isBlank());
        String group = "ENV_TEST_" + UUID.randomUUID().toString().replace("-", "");
        String document = "review.yaml";
        Properties client = new Properties();
        client.setProperty("serverAddr", address);
        client.setProperty("username", "nacos");
        client.setProperty("password", password);
        client.setProperty("namespace", "public");
        ConfigService fixtures = NacosFactory.createConfigService(client);
        try {
            publish(fixtures, group, document, """
                    easy4j:
                      server-port: 18081
                      server-name: remote-name
                      druid-enable: true
                    spring:
                      datasource:
                        hikari:
                          maximum-pool-size: ${review.limit}
                    ---
                    review:
                      marker: remote-value
                      limit: 7
                    """);
            var directory = files.newFolder().toPath();
            Files.writeString(directory.resolve("application.properties"),
                    "easy4j.review.placeholder=${review.marker}\neasy4j.review.fallback=${review.marker:missing}"
                            + "\nspring.datasource.hikari.pool-name=pool-${review.marker:unknown}");
            var application = new SpringApplication(App.class);
            application.setWebApplicationType(WebApplicationType.NONE);
            application.setDefaultProperties(Map.of(
                    "spring.config.location", directory.toUri().toString(),
                    "spring.cloud.nacos.discovery.enabled", false,
                    "spring.main.banner-mode", "off"));
            application.setLogStartupInfo(false);
            try (var context = application.run(
                    "--easy4j.nacos-url=" + address + "@nacos:${NACOS_PASSWORD}", "--easy4j.nacos-namespace=public",
                    "--easy4j.nacos-group=" + group, "--easy4j.data-ids=" + document,
                    "--easy4j.server-port=18083", "--server.port=18082")) {
                var environment = context.getEnvironment();
                assertEquals("remote-value", environment.getProperty("easy4j.review.placeholder"));
                assertEquals("18081", environment.getProperty("easy4j.server-port"));
                assertEquals("18082", environment.getProperty("server.port"));
                assertEquals("remote-name", environment.getProperty("spring.application.name"));
                String size = "spring.datasource.hikari.maximum-pool-size";
                var center = ConfigCenterFactory.get(environment);
                assertEquals("7", environment.getProperty(size));
                assertEquals("${review.limit}", center.get(size));
                assertEquals("pool-remote-value", environment.getProperty("spring.datasource.hikari.pool-name"));

                Set<String> changes = new LinkedHashSet<>();
                context.addApplicationListener(event -> {
                    if (event instanceof EnvironmentChangeEvent changed) {
                        changes.addAll(changed.getKeys());
                    }
                });
                /*
                 * 可选导入若吞掉 YAML 解析错误，旧文档就会被当成已删除。
                 * 手动刷新必须保留异常，且不能把错误配置写入环境或订阅中心。
                 */
                var refresher = new ConfigDataContextRefresher(context, new RefreshScope(), new RefreshProperties());
                refresher.onApplicationEvent(new ContextRefreshedWithApplicationEvent(application, new String[0], context));
                publish(fixtures, group, document, "review: [invalid");
                assertThrows(RuntimeException.class, refresher::refreshEnvironment);
                assertEquals("remote-value", environment.getProperty("review.marker"));
                assertEquals("remote-value", ConfigCenterFactory.get(environment).get("review.marker"));
                assertTrue(changes.isEmpty());

                /*
                 * 多文档改为单文档，混入无效的启动开关、首次新增的连接池字段和占位符目标变更。
                 * 业务字段仍应更新。环境保留已解析的启动值，订阅中心保留启动时的原始表达式。
                 */
                publish(fixtures, group, document, """
                        easy4j:
                          druidEnable: invalid
                          server-name: remote-name
                        spring:
                          datasource:
                            hikari:
                              minimum-idle: 42
                        review:
                          marker: updated
                          limit: 11
                        """);
                refresher.refreshEnvironment();
                assertEquals("updated", environment.getProperty("review.marker"));
                assertEquals("updated", center.get("review.marker"));
                assertEquals("11", center.get("review.limit"));
                assertEquals("pool-remote-value", environment.getProperty("spring.datasource.hikari.pool-name"));
                assertEquals("7", environment.getProperty(size));
                assertEquals("${review.limit}", center.get(size));
                assertEquals("true", environment.getProperty("easy4j.druid-enable"));
                assertEquals("true", center.get("easy4j.druid-enable"));
                assertNull(environment.getProperty("spring.datasource.hikari.minimum-idle"));
                assertNull(center.get("spring.datasource.hikari.minimum-idle"));
                changes.clear();

                assertTrue(fixtures.removeConfig(document, group));
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                while (fixtures.getConfig(document, group, 1000) != null && System.nanoTime() < deadline) {
                    Thread.sleep(100);
                }
                assertNull(fixtures.getConfig(document, group, 1000));

                refresher.refreshEnvironment();
                assertNull(environment.getProperty("review.marker"));
                assertNull(ConfigCenterFactory.get(environment).get("review.marker"));
                assertEquals("pool-remote-value", environment.getProperty("spring.datasource.hikari.pool-name"));
                assertEquals("7", environment.getProperty(size));
                assertEquals("${review.limit}", center.get(size));
                assertNull(environment.getProperty("spring.application.name"));
                assertEquals("18082", environment.getProperty("server.port"));
                assertEquals("missing", environment.getProperty("easy4j.review.fallback"));
                assertTrue(changes.containsAll(Set.of("review.marker", "spring.application.name")));
            }
        } finally {
            try {
                fixtures.removeConfig(document, group);
            } finally {
                fixtures.shutDown();
            }
        }
    }

    /**
     * 发布一条 Nacos 测试配置并轮询直至能够读取所发布的内容。
     *
     * @param client 用于发布和读取测试配置的 Nacos 客户端
     * @param group 配置或调度任务所属的分组
     * @param dataId 用于写入和轮询测试数据的 Data ID
     * @param body 待发布的配置文本
     */
    private void publish(ConfigService client, String group, String dataId, String body) throws Exception {
        assertTrue(client.publishConfig(dataId, group, body));
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        String content;
        do {
            content = client.getConfig(dataId, group, 1000);
            if (body.equals(content)) {
                return;
            }
            Thread.sleep(100);
        } while (System.nanoTime() < deadline);
        assertEquals(body, content);
    }

    @Configuration(proxyBeanMethods = false)
    static class App {
    }
}
