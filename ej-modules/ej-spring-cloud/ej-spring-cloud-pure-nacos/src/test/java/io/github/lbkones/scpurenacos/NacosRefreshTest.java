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
package io.github.lbkones.scpurenacos;

import org.junit.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.cloud.context.environment.EnvironmentChangeEvent;
import org.springframework.cloud.context.scope.refresh.RefreshScope;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.StandardEnvironment;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

/**
 * 验证各版本共用的配置解析、属性源替换和 Spring Cloud 作用域刷新。
 * 直接操作内存中的环境，不依赖特定版本的启动接口或远程服务。
 */
public class NacosRefreshTest {
    /**
     * 独立客户端可以从初始化器的专用地址取得连接参数。
     * 旧应用已配置原生专用地址时继续使用原值，不在测试中连接远端服务。
     */
    @Test
    public void usesEasy4jConfigAddressWhenNativeAddressIsAbsent() {
        StandardEnvironment environment = new StandardEnvironment();
        SpringApplication application = new SpringApplication();
        application.setMainApplicationClass(null);
        MutablePropertySources sources = environment.getPropertySources();
        Map<String, Object> sample = new HashMap<>();
        sample.put("spring.application.name", "demo");
        sample.put("easy4j.nacos-config-url", "localhost:8848@reader:test");
        sources.addFirst(new MapPropertySource("sample", sample));
        NacosStandProperties config = NacosStandProperties.parse(environment, application);
        assertEquals("localhost:8848", config.getNacosConfigServerAddr());
        assertEquals("reader", config.getNacosConfigUsername());
        /*
         * 补上旧应用使用的原生专用地址后，它应覆盖初始化器提供的简写地址。
         */
        sources.addFirst(new MapPropertySource("native", Collections.singletonMap(
                "spring.cloud.nacos.config.server-addr", "localhost:8849")));
        assertEquals("localhost:8849", NacosStandProperties.parse(environment, application).getNacosConfigServerAddr());
    }

    /**
     * 变更和删除已订阅的配置后，刷新作用域内的 Bean 应依次读取新值和本地默认值。
     */
    @Test
    public void refreshesScopedBeanFromUpdatedEnvironment() {
        CloudPropertiesRefresh previousRefresh = CloudPropertiesRefreshHolder.cloudPropertiesRefresh;
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            NacosConfigLoader.updatePropertySource(context.getEnvironment(), "group@app", "demo.value=old");
            context.register(Beans.class, NacosCustomAutoConfiguration.class);
            context.refresh();
            ValueBean bean = context.getBean(ValueBean.class);
            assertEquals("old", bean.getValue());
            AtomicReference<Set<String>> notified = new AtomicReference<>();
            context.addApplicationListener((ApplicationListener<EnvironmentChangeEvent>)
                    event -> notified.set(event.getKeys()));

            Set<String> keys = NacosConfigLoader.updatePropertySource(
                    context.getEnvironment(), "group@app", "demo.value=new");
            context.getBean(CloudPropertiesRefresh.class).sendRefreshEvent(keys);
            assertEquals(keys, notified.get());
            assertEquals("new", bean.getValue());

            keys = NacosConfigLoader.updatePropertySource(context.getEnvironment(), "group@app", "");
            context.getBean(CloudPropertiesRefresh.class).sendRefreshEvent(keys);
            assertEquals("fallback", bean.getValue());
            assertNotNull(CloudPropertiesRefreshHolder.cloudPropertiesRefresh);
        } finally {
            /*
             * 刷新入口由静态字段持有，测试容器关闭后应解除对该上下文的引用。
             */
            CloudPropertiesRefreshHolder.cloudPropertiesRefresh = previousRefresh;
        }
    }

    /**
     * 同名键分别来自不同 Data ID 时，移除优先配置后应恢复后一个来源的值。
     */
    @Test
    public void tracksRemovedKeysAndKeepsDataIdsIndependent() {
        StandardEnvironment environment = new StandardEnvironment();
        NacosConfigLoader.updatePropertySource(environment, "first", "demo.value=one\nremoved=yes");
        NacosConfigLoader.updatePropertySource(environment, "second", "demo.value=two");
        assertTrue(NacosConfigLoader.updatePropertySource(environment, "first", "demo.value=one\nremoved=yes").isEmpty());
        assertEquals(new HashSet<>(Arrays.asList("demo.value", "removed")),
                NacosConfigLoader.updatePropertySource(environment, "first", "demo.value=three"));
        assertEquals("three", environment.getProperty("demo.value"));
        NacosConfigLoader.updatePropertySource(environment, "first", null);
        assertEquals("two", environment.getProperty("demo.value"));
    }

    /**
     * 在宿主提供的 YAML 解析器上验证多文档顺序以及仅有注释时的删除行为。
     */
    @Test
    public void handlesFlatYamlMultipleDocumentsAndCommentOnlyContent() {
        StandardEnvironment environment = new StandardEnvironment();
        NacosConfigLoader.updatePropertySource(environment, "yaml", "demo.value: old");
        assertEquals("old", environment.getProperty("demo.value"));
        NacosConfigLoader.updatePropertySource(environment, "yaml", "demo.value: first\n---\ndemo.value: second\nextra: yes");
        assertEquals("first", environment.getProperty("demo.value"));
        assertTrue(NacosConfigLoader.updatePropertySource(environment, "yaml", "# empty").contains("demo.value"));
        assertNull(environment.getProperty("demo.value"));
    }

    @Configuration
    public static class Beans {
        @Bean
        public static RefreshScope refreshScope() {
            return new RefreshScope();
        }

        @Bean
        @org.springframework.cloud.context.config.annotation.RefreshScope
        public ValueBean valueBean() {
            return new ValueBean();
        }
    }

    public static class ValueBean {
        @Value("${demo.value:fallback}")
        private String value;

        public String getValue() {
            return value;
        }
    }
}
