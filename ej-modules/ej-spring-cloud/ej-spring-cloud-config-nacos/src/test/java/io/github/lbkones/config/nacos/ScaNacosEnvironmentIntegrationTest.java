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
package io.github.lbkones.config.nacos;

import com.alibaba.nacos.api.NacosFactory;
import com.alibaba.nacos.api.config.ConfigService;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.annotation.Configuration;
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
import io.github.lbkones.config.api.ConfigCenterFactory;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNull;
import static org.junit.Assume.assumeTrue;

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
                    "--easy4j.nacos-url=" + address,
                    "--easy4j.nacos-username=nacos",
                    "--easy4j.nacos-password=${NACOS_PASSWORD}",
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
                        "--easy4j.nacos-url=" + address, "--easy4j.nacos-username=nacos",
                        "--easy4j.nacos-password=${NACOS_PASSWORD}", "--easy4j.nacos-namespace=public",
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
     * 验证远端占位符按远端优先级解析，并检查多文档 YAML 删除后的属性源清理和通知。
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
                    ---
                    review:
                      marker: remote-value
                    """);
            var directory = files.newFolder().toPath();
            Files.writeString(directory.resolve("application.properties"),
                    "easy4j.review.placeholder=${review.marker}\neasy4j.review.fallback=${review.marker:missing}");
            var application = new SpringApplication(App.class);
            application.setWebApplicationType(WebApplicationType.NONE);
            application.setDefaultProperties(Map.of(
                    "spring.config.location", directory.toUri().toString(),
                    "spring.cloud.nacos.discovery.enabled", false,
                    "spring.main.banner-mode", "off"));
            application.setLogStartupInfo(false);
            try (var context = application.run(
                    "--easy4j.nacos-url=" + address, "--easy4j.nacos-username=nacos",
                    "--easy4j.nacos-password=${NACOS_PASSWORD}", "--easy4j.nacos-namespace=public",
                    "--easy4j.nacos-group=" + group, "--easy4j.data-ids=" + document,
                    "--easy4j.server-port=18083", "--server.port=18082")) {
                var environment = context.getEnvironment();
                assertEquals("remote-value", environment.getProperty("easy4j.review.placeholder"));
                assertEquals("18081", environment.getProperty("easy4j.server-port"));
                assertEquals("18082", environment.getProperty("server.port"));
                assertEquals("remote-name", environment.getProperty("spring.application.name"));

                Set<String> changes = new LinkedHashSet<>();
                context.addApplicationListener(event -> {
                    if (event instanceof EnvironmentChangeEvent changed) {
                        changes.addAll(changed.getKeys());
                    }
                });
                assertTrue(fixtures.removeConfig(document, group));
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                while (fixtures.getConfig(document, group, 1000) != null && System.nanoTime() < deadline) {
                    Thread.sleep(100);
                }
                assertNull(fixtures.getConfig(document, group, 1000));

                var refresher = new ConfigDataContextRefresher(context, new RefreshScope());
                refresher.onApplicationEvent(new ContextRefreshedWithApplicationEvent(application, new String[0], context));
                refresher.refreshEnvironment();
                assertNull(environment.getProperty("review.marker"));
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
