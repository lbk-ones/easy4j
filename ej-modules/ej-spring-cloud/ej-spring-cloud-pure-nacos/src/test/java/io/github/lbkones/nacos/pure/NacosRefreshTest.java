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
package io.github.lbkones.nacos.pure;

import org.junit.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.context.environment.EnvironmentChangeEvent;
import org.springframework.cloud.context.scope.refresh.RefreshScope;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.ApplicationListener;
import org.springframework.core.env.StandardEnvironment;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

public class NacosRefreshTest {
    @Test
    public void refreshesScopedBeanFromUpdatedEnvironment() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            NacosConfigCenterEnvironment.updatePropertySource(context.getEnvironment(), "group@app", "demo.value=old");
            context.register(Beans.class, NacosCustomAutoConfiguration.class);
            context.refresh();
            ValueBean bean = context.getBean(ValueBean.class);
            assertEquals("old", bean.getValue());
            AtomicReference<Set<String>> notified = new AtomicReference<>();
            context.addApplicationListener((ApplicationListener<EnvironmentChangeEvent>) event -> notified.set(event.getKeys()));

            Set<String> keys = NacosConfigCenterEnvironment.updatePropertySource(context.getEnvironment(), "group@app", "demo.value=new");
            context.getBean(CloudPropertiesRefresh.class).sendRefreshEvent(keys);
            assertEquals(keys, notified.get());
            assertEquals("new", bean.getValue());

            keys = NacosConfigCenterEnvironment.updatePropertySource(context.getEnvironment(), "group@app", "");
            context.getBean(CloudPropertiesRefresh.class).sendRefreshEvent(keys);
            assertEquals("fallback", bean.getValue());
            assertNotNull(CloudPropertiesRefreshHolder.cloudPropertiesRefresh);
        }
    }

    @Test
    public void tracksRemovedKeysAndKeepsDataIdsIndependent() {
        StandardEnvironment environment = new StandardEnvironment();
        NacosConfigCenterEnvironment.updatePropertySource(environment, "first", "demo.value=one\nremoved=yes");
        NacosConfigCenterEnvironment.updatePropertySource(environment, "second", "demo.value=two");
        assertTrue(NacosConfigCenterEnvironment.updatePropertySource(environment, "first", "demo.value=one\nremoved=yes").isEmpty());
        assertEquals(new HashSet<>(Arrays.asList("demo.value", "removed")),
                NacosConfigCenterEnvironment.updatePropertySource(environment, "first", "demo.value=three"));
        assertEquals("three", environment.getProperty("demo.value"));
        NacosConfigCenterEnvironment.updatePropertySource(environment, "first", null);
        assertEquals("two", environment.getProperty("demo.value"));
    }

    @Test
    public void handlesFlatYamlMultipleDocumentsAndCommentOnlyContent() {
        StandardEnvironment environment = new StandardEnvironment();
        NacosConfigCenterEnvironment.updatePropertySource(environment, "yaml", "demo.value: old");
        assertEquals("old", environment.getProperty("demo.value"));
        NacosConfigCenterEnvironment.updatePropertySource(environment, "yaml", "demo.value: first\n---\ndemo.value: second\nextra: yes");
        assertEquals("first", environment.getProperty("demo.value"));
        assertTrue(NacosConfigCenterEnvironment.updatePropertySource(environment, "yaml", "# empty").contains("demo.value"));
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
