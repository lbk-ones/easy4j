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
package io.github.lbkones.nacosclient3x;

import com.alibaba.nacos.api.NacosFactory;
import com.alibaba.nacos.api.config.ConfigService;
import io.github.lbkones.base.starter.env.Easy4j;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.annotation.Configuration;
import org.springframework.cloud.autoconfigure.RefreshAutoConfiguration.RefreshProperties;
import org.springframework.cloud.context.config.ContextRefreshedWithApplicationEvent;
import org.springframework.cloud.context.refresh.ConfigDataContextRefresher;
import org.springframework.cloud.context.scope.refresh.RefreshScope;
import org.springframework.core.env.StandardEnvironment;
import io.github.lbkones.configapi.CcSpiFactory;

import java.nio.file.Files;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assume.assumeTrue;

/**
 * 使用显式指定的鉴权 Nacos 验证Nacos 3 客户端的配置加载、刷新和删除。
 * 每个用例使用独立分组，结束后撤销测试配置并关闭连接。
 */
public class NacosConfigEnvironmentIntegrationTest {
    @Rule
    public TemporaryFolder files = new TemporaryFolder();

    /**
     * 同一 Data ID 在公共组与配置专用组中的开关相反，验证引导文件指定的配置组优先。
     * 独立客户端只读取本次随机分组，退出时删除夹具并关闭测试连接。
     *
     * @throws Exception 写入本地引导文件或访问测试 Nacos 失败
     */
    @Test
    public void readsDatabaseSwitchFromConfigurationGroup() throws Exception {
        String address = System.getenv("NACOS_TEST_ADDRESS");
        String password = System.getenv("NACOS_PASSWORD");
        assumeTrue(address != null && !address.isBlank() && password != null && !password.isBlank());
        String group = "DDL_" + UUID.randomUUID().toString().replace("-", "");
        String configGroup = group + "_CONFIG";
        String file = "database.yaml";
        Properties client = new Properties();
        client.setProperty("serverAddr", address);
        client.setProperty("username", "nacos");
        client.setProperty("password", password);
        client.setProperty("namespace", "public");
        ConfigService fixtures = NacosFactory.createConfigService(client);
        try {
            assertTrue(fixtures.publishConfig(file, group, "easy4j.disabled.db.autoddl: false"));
            assertTrue(fixtures.publishConfig(file, configGroup,
                    "easy4j:\n  disabled:\n    db:\n      autoddl: true"));
            var directory = files.newFolder().toPath();
            Files.writeString(directory.resolve("bootstrap.properties"), """
                    easy4j.nacos-url=${NACOS_TEST_ADDRESS}@nacos:${NACOS_PASSWORD}
                    easy4j.nacos-group=%s
                    easy4j.nacos-config-group=%s
                    easy4j.data-ids=%s
                    """.formatted(group, configGroup, file));
            var application = new SpringApplication(App.class);
            application.setWebApplicationType(WebApplicationType.NONE);
            try (var context = application.run("--spring.config.location=" + directory.toUri())) {
                assertTrue(Easy4j.isDbAutoDdlDisabled(context.getEnvironment()));
            }
        } finally {
            try {
                fixtures.removeConfig(file, group);
                fixtures.removeConfig(file, configGroup);
            } finally {
                fixtures.shutDown();
            }
        }
    }

    /**
     * 验证推送复用监听线程、删除 Data ID 后撤销配置，以及关闭时停止监听。
     */
    @Test
    public void removesDeletedDataIdAndReusesListenerExecutor() throws Exception {
        String address = System.getenv("NACOS_TEST_ADDRESS");
        String password = System.getenv("NACOS_PASSWORD");
        assumeTrue(address != null && !address.isBlank() && password != null && !password.isBlank());
        String group = "ENV_TEST_" + UUID.randomUUID().toString().replace("-", "");
        String dataId = "app.properties";
        Properties client = new Properties();
        client.setProperty("serverAddr", address);
        client.setProperty("username", "nacos");
        client.setProperty("password", password);
        client.setProperty("namespace", "public");
        ConfigService fixtures = NacosFactory.createConfigService(client);
        long initialThreads = listenerThreads();
        try {
            String initial = "review.value=initial\nreview.removed=old\nreview.port=18081\neasy4j.server-port=${review.port}";
            assertTrue(fixtures.publishConfig(dataId, group, initial));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (!initial.equals(fixtures.getConfig(dataId, group, 1000)) && System.nanoTime() < deadline) {
                Thread.sleep(100);
            }

            var application = new SpringApplication(App.class);
            application.setWebApplicationType(WebApplicationType.NONE);
            application.setDefaultProperties(Map.of(
                    "spring.config.location", files.newFolder().toURI().toString(),
                    "spring.main.banner-mode", "off"));
            application.setLogStartupInfo(false);
            try (var context = application.run(
                    "--easy4j.nacos-url=" + address + "@nacos:${NACOS_PASSWORD}",
                    "--easy4j.nacos-namespace=public",
                    "--easy4j.nacos-group=" + group,
                    "--easy4j.data-ids=" + dataId)) {
                var environment = context.getEnvironment();
                assertEquals("initial", environment.getProperty("review.value"));
                assertEquals("18081", environment.getProperty("server.port"));
                for (String value : new String[]{"one", "two", "three"}) {
                    assertTrue(fixtures.publishConfig(dataId, group, "review.value=" + value));
                    await(value, () -> environment.getProperty("review.value"));
                }
                await(null, () -> environment.getProperty("review.removed"));
                assertEquals(initialThreads + 1, listenerThreads());
                assertTrue(fixtures.removeConfig(dataId, group));
                await(null, () -> environment.getProperty("review.value"));
                await(null, () -> environment.getProperty("server.port"));
            }
            await(initialThreads, this::listenerThreads);
        } finally {
            try {
                fixtures.removeConfig(dataId, group);
            } finally {
                fixtures.shutDown();
            }
        }
    }

    /**
     * 验证远端无配置时只让本次应用启动失败。
     */
    @Test
    public void missingRemoteConfigurationFailsOnlyTheStartingApplication() throws Exception {
        String address = System.getenv("NACOS_TEST_ADDRESS");
        String password = System.getenv("NACOS_PASSWORD");
        assumeTrue(address != null && !address.isBlank() && password != null && !password.isBlank());
        var application = new SpringApplication(App.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        application.setDefaultProperties(Map.of(
                "spring.config.location", files.newFolder().toURI().toString(),
                "spring.main.banner-mode", "off"));
        application.setLogStartupInfo(false);
        String group = "ENV_TEST_" + UUID.randomUUID().toString().replace("-", "");
        IllegalStateException error = assertThrows(IllegalStateException.class, () -> application.run(
                "--easy4j.nacos-url=" + address + "@nacos:${NACOS_PASSWORD}",
                "--easy4j.nacos-namespace=public",
                "--easy4j.nacos-group=" + group,
                "--easy4j.data-ids=missing.properties"));
        assertTrue(error.getMessage().contains("No configuration was returned"));
    }

    /**
     * 验证共享环境关闭与主动刷新不会重建客户端，且 Data ID 重发后恢复原优先级。
     */
    @Test
    public void sharedEnvironmentSurvivesCloseAndCloudRefreshWithoutReorderingDataIds() throws Exception {
        String address = System.getenv("NACOS_TEST_ADDRESS");
        String password = System.getenv("NACOS_PASSWORD");
        assumeTrue(address != null && !address.isBlank() && password != null && !password.isBlank());
        String group = "ENV_TEST_" + UUID.randomUUID().toString().replace("-", "");
        String first = "first.properties";
        String second = "second.properties";
        Properties client = new Properties();
        client.setProperty("serverAddr", address);
        client.setProperty("username", "nacos");
        client.setProperty("password", password);
        client.setProperty("namespace", "public");
        ConfigService fixtures = NacosFactory.createConfigService(client);
        long initialThreads = listenerThreads();
        try {
            String firstContent = "review.winner=first\neasy4j.server-port=18081";
            String secondContent = "review.winner=second";
            assertTrue(fixtures.publishConfig(first, group, firstContent));
            assertTrue(fixtures.publishConfig(second, group, secondContent));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while ((!firstContent.equals(fixtures.getConfig(first, group, 1000))
                    || !secondContent.equals(fixtures.getConfig(second, group, 1000))) && System.nanoTime() < deadline) {
                Thread.sleep(100);
            }
            assertEquals(firstContent, fixtures.getConfig(first, group, 1000));
            assertEquals(secondContent, fixtures.getConfig(second, group, 1000));

            var shared = new StandardEnvironment();
            Map<String, Object> defaults = Map.of(
                    "spring.config.location", files.newFolder().toURI().toString(),
                    "spring.main.banner-mode", "off");
            String[] args = {"--easy4j.nacos-url=" + address + "@nacos:${NACOS_PASSWORD}", "--easy4j.nacos-namespace=public",
                    "--easy4j.nacos-group=" + group, "--easy4j.data-ids=" + first + "," + second,
                    "--easy4j.server-port=18083", "--server.port=18082"};
            var firstApp = application(shared, defaults);
            var secondApp = application(shared, defaults);
            try (var one = firstApp.run(args); var two = secondApp.run(args)) {
                var environment = two.getEnvironment();
                assertEquals("first", environment.getProperty("review.winner"));
                assertEquals("18081", environment.getProperty("easy4j.server-port"));
                assertEquals("18082", environment.getProperty("server.port"));
                // 关闭较早启动的应用后，共享环境仍应服务另一个运行中的应用。
                one.close();
                assertEquals("first", environment.getProperty("review.winner"));

                var beforeRefresh = CcSpiFactory.get();
                var refresher = new ConfigDataContextRefresher(two, new RefreshScope(), new RefreshProperties());
                refresher.onApplicationEvent(new ContextRefreshedWithApplicationEvent(secondApp, args, two));
                refresher.refreshEnvironment();
                assertSame(beforeRefresh, CcSpiFactory.get());

                assertTrue(fixtures.removeConfig(first, group));
                await("second", () -> environment.getProperty("review.winner"));
                assertTrue(fixtures.publishConfig(first, group, firstContent));
                await("first", () -> environment.getProperty("review.winner"));
                assertEquals(initialThreads + 1, listenerThreads());
            }
            await(initialThreads, this::listenerThreads);
        } finally {
            try {
                fixtures.removeConfig(first, group);
                fixtures.removeConfig(second, group);
            } finally {
                fixtures.shutDown();
            }
        }
    }

    /**
     * 创建指定共享环境和默认参数的非 Web 测试应用。
     *
     * @param environment 本次操作所属的 Spring 环境
     * @param defaults 用于初始化应用的默认属性
     * @return 等待启动的 Spring 应用实例
     */
    private SpringApplication application(StandardEnvironment environment, Map<String, Object> defaults) {
        var application = new SpringApplication(App.class);
        application.setEnvironment(environment);
        application.setWebApplicationType(WebApplicationType.NONE);
        application.setDefaultProperties(defaults);
        application.setLogStartupInfo(false);
        return application;
    }

    /**
     * 轮询检查异步配置值是否在规定时间内达到期望值。
     *
     * @param expected 期望读取到的配置值
     * @param actual 用于读取当前实际值的函数
     */
    private void await(Object expected, Supplier<?> actual) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(12);
        while (!Objects.equals(expected, actual.get()) && System.nanoTime() < deadline) {
            Thread.sleep(100);
        }
        assertEquals(expected, actual.get());
    }

    /**
     * 统计仍存活的 Nacos 配置监听线程。
     *
     * @return Nacos 配置监听线程数
     */
    private long listenerThreads() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(thread -> thread.isAlive() && thread.getName().startsWith("nacos-config-listener")).count();
    }

    @Configuration(proxyBeanMethods = false)
    static class App {
    }
}
