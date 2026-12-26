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

import com.alibaba.cloud.nacos.NacosConfigSpringCloudAutoConfiguration;
import com.alibaba.cloud.nacos.refresh.NacosConfigRefreshEvent;
import io.github.lbkones.base.starter.env.EnvironmentResource;
import io.github.lbkones.configapi.ConfigCenterFactory;
import org.junit.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.DefaultPropertiesPropertySource;
import org.springframework.cloud.endpoint.event.RefreshEvent;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

/**
 * 在独立 Spring 容器内验证 SCA 同步转发刷新事件的异常边界。
 * 每个用例关闭自己的容器，无需连接 Nacos 服务端。
 */
public class ScaNacosRefreshTest {

    /**
     * 模拟高优先级文档被删除，低优先级文档同时修改连接简写、添加原生地址和更新业务值。
     * 两个处理器按实际顺序执行，验证旧地址及其派生属性保留，普通远端键仍然更新。
     */
    @Test
    public void retainsStartupAliasesAndDocumentPriority() {
        String lower = "DEFAULT_GROUP@orders.yaml (document #0)";
        String higher = "DEFAULT_GROUP@orders.yaml (document #1)";
        String url = "easy4j.data-source-url";
        String pool = "spring.datasource.druid.max-active";
        var application = new SpringApplication(ScaNacosRefreshTest.class);
        var settings = new MapPropertySource("test-nacos", Map.of(
                "easy4j.nacos-url", "127.0.0.1:8848", "easy4j.data-ids", "orders.yaml"));
        try (var context = new AnnotationConfigApplicationContext()) {
            var live = context.getEnvironment();
            var sources = live.getPropertySources();
            sources.addFirst(settings);
            sources.addLast(new MapPropertySource(higher, Map.of(url, "jdbc:h2:mem:first@sa:", pool, "200")));
            sources.addLast(new MapPropertySource(lower, Map.of(pool, "100", "orders.banner", "first")));
            new ScaNacosEnvironmentTwo().postProcessEnvironment(live, application);
            new ScaRunner().initialize(context);
            context.refresh();
            EnvironmentResource.attach(context);
            assertEquals("200", live.getProperty(pool));

            /*
             * 新文档中同时使用简写、原生键和近似前缀，新值不能绕开启动字段的保护。
             */
            var copy = new StandardEnvironment();
            copy.getPropertySources().addFirst(settings);
            copy.getPropertySources().addLast(sources.get(DefaultPropertiesPropertySource.NAME));
            copy.getPropertySources().addLast(new MapPropertySource(lower, Map.of(
                    "easy4j.dataSourceUrl", "jdbc:h2:mem:ignored", "spring.datasource.url", "invalid",
                    "spring.datasource-extra.limit", "8", "orders.banner", "second")));
            new ScaNacosEnvironmentTwo.RetainStartupProperties().postProcessEnvironment(copy, application);
            new ScaNacosEnvironmentTwo().postProcessEnvironment(copy, application);

            assertEquals("200", copy.getProperty(pool));
            assertEquals("jdbc:h2:mem:first@sa:", copy.getProperty(url));
            assertEquals("jdbc:h2:mem:first", copy.getProperty("spring.datasource.url"));
            assertEquals("sa", copy.getProperty("spring.datasource.username"));
            assertEquals("8", copy.getProperty("spring.datasource-extra.limit"));
            assertEquals("second", copy.getProperty("orders.banner"));
            assertEquals("first", live.getProperty("orders.banner"));
        }
    }

    /**
     * 确认连接池的排除规则以最低优先级提供，用户的显式设置在环境合并后仍然生效。
     */
    @Test
    public void keepsExplicitRebindingExclusionsAheadOfPoolDefaults() {
        String key = "spring.cloud.refresh.never-refreshable";
        var environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("test-nacos", Map.of(
                "easy4j.nacos-url", "127.0.0.1:8848", "easy4j.data-ids", "orders.properties")));
        environment.getPropertySources().addFirst(new MapPropertySource("application", Map.of(key, "custom.Pool")));
        new ScaNacosEnvironmentTwo().postProcessEnvironment(environment, new SpringApplication(getClass()));
        assertEquals("custom.Pool", environment.getProperty(key));

        /*
         * 应用移除覆盖后回退到两个连接池的类型名，普通数据源配置键不参与该列表。
         */
        environment.getPropertySources().remove("application");
        assertEquals("com.zaxxer.hikari.HikariDataSource,com.alibaba.druid.spring.boot4.autoconfigure.DruidDataSourceWrapper",
                environment.getProperty(key));
    }

    /**
     * 用已解析的属性源代替外部 Nacos 服务。模拟后续环境处理器拒绝副本，
     * 验证正常加载和文档删除都不能提前修改应用或订阅缓存。
     */
    @Test
    public void keepsUnfinishedEnvironmentChangesLocalToTheCopy() {
        String document = "DEFAULT_GROUP@orders.properties";
        String key = "orders.banner";
        var application = new SpringApplication(ScaNacosRefreshTest.class);
        var settings = new MapPropertySource("test-nacos", Map.of(
                "easy4j.nacos-url", "127.0.0.1:8848", "easy4j.data-ids", "orders.properties"));
        try (var context = new AnnotationConfigApplicationContext()) {
            var live = context.getEnvironment();
            live.getPropertySources().addFirst(settings);
            live.getPropertySources().addLast(new MapPropertySource(document, Map.of(key, "first")));
            new ScaNacosEnvironmentTwo().postProcessEnvironment(live, application);
            new ScaRunner().initialize(context);
            context.refresh();
            EnvironmentResource.attach(context);
            var center = ConfigCenterFactory.get(live);
            assertEquals("first", center.get(key));

            /*
             * 与 Spring Cloud 一样只复制启动参数和默认属性，不复制正在使用的文档。
             * 两份候选配置在环境链末尾被丢弃，均不得改变上一份成功配置。
             */
            for (boolean deleted : List.of(false, true)) {
                var copy = new StandardEnvironment();
                copy.getPropertySources().addFirst(settings);
                copy.getPropertySources().addLast(live.getPropertySources().get(DefaultPropertiesPropertySource.NAME));
                if (!deleted) {
                    copy.getPropertySources().addLast(new MapPropertySource(document,
                            Map.of(key, "rejected", "orders.failed", "true")));
                }
                new ScaNacosEnvironmentTwo().postProcessEnvironment(copy, application);
                assertEquals(deleted ? null : "rejected", copy.getProperty(key));
                assertEquals("first", live.getProperty(key));
                assertEquals("first", center.get(key));
                assertNull(live.getProperty("orders.failed"));
                assertNull(center.get("orders.failed"));
            }
        }
    }

    /**
     * 模拟刷新链抛出异常，验证 Nacos 回调正常返回、后续通知仍能转发，
     * 同一异常在直接发布 Spring Cloud 刷新事件时仍向调用方传播。
     */
    @Test
    public void isolatesOnlyNacosRefreshFailures() {
        try (var context = new AnnotationConfigApplicationContext(
                NacosConfigSpringCloudAutoConfiguration.class, ScaNacosAutoConfiguration.class)) {
            var failure = new IllegalStateException("环境重建失败");
            List<Object> attempts = new ArrayList<>();
            context.addApplicationListener(event -> {
                if (event instanceof RefreshEvent refresh) {
                    attempts.add(refresh.getSource());
                    if ("invalid".equals(refresh.getSource())) {
                        throw failure;
                    }
                    if ("missing-class".equals(refresh.getSource())) {
                        throw new NoClassDefFoundError("模拟可选组件加载失败");
                    }
                }
            });

            /*
             * 使用真实的 SCA 转发器，确认失败后没有丢失下一次推送或重复注册监听器。
             */
            context.publishEvent(new NacosConfigRefreshEvent("invalid", null, "配置变更"));
            context.publishEvent(new NacosConfigRefreshEvent("missing-class", null, "配置变更"));
            context.publishEvent(new NacosConfigRefreshEvent("fixed", null, "配置变更"));
            assertEquals(List.of("invalid", "missing-class", "fixed"), attempts);
            assertSame(failure, assertThrows(IllegalStateException.class,
                    () -> context.publishEvent(new RefreshEvent("invalid", null, "手动刷新"))));
        }
    }
}
