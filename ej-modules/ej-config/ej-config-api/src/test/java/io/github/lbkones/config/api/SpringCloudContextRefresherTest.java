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
package io.github.lbkones.config.api;

import io.github.lbkones.pure.spring.SpringUtil;
import org.junit.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.context.environment.EnvironmentChangeEvent;
import org.springframework.cloud.context.scope.refresh.RefreshScope;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.MapPropertySource;

import java.util.Collections;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

public class SpringCloudContextRefresherTest {
    @Test
    public void publishesChangedKeysBeforeRecreatingScopedBean() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(source("old"));
            context.register(Beans.class);
            context.refresh();
            new SpringUtil().setApplicationContext(context);
            ValueBean bean = context.getBean(ValueBean.class);
            assertEquals("old", bean.value());
            AtomicReference<EnvironmentChangeEvent> received = new AtomicReference<>();
            context.addApplicationListener((ApplicationListener<EnvironmentChangeEvent>) event -> {
                assertEquals("new", context.getEnvironment().getProperty("test.value"));
                // The existing scoped instance is still alive while the event is delivered.
                assertEquals("old", bean.value());
                received.set(event);
            });
            context.getEnvironment().getPropertySources().replace("test", source("new"));
            assertTrue(SpringCloudContextRefresher.refresh(Collections.singleton("test.value")));
            assertEquals(Collections.singleton("test.value"), received.get().getKeys());
            assertEquals("new", bean.value());
        }
    }

    @Test
    public void keepsNoArgumentRefreshAvailable() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(Beans.class)) {
            new SpringUtil().setApplicationContext(context);
            AtomicReference<EnvironmentChangeEvent> received = new AtomicReference<>();
            context.addApplicationListener((ApplicationListener<EnvironmentChangeEvent>) received::set);
            assertTrue(SpringCloudContextRefresher.refresh());
            assertTrue(received.get().getKeys().isEmpty());
        }
    }

    @Test
    public void returnsFalseWhenEventNotificationFails() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(Beans.class)) {
            new SpringUtil().setApplicationContext(context);
            context.addApplicationListener((ApplicationListener<EnvironmentChangeEvent>) event -> {
                throw new IllegalStateException("test notification failure");
            });
            assertFalse(SpringCloudContextRefresher.refresh(Collections.singleton("test.value")));
        }
    }

    @Test
    public void returnsFalseWhenRefreshScopeBeanIsMissing() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.refresh();
            new SpringUtil().setApplicationContext(context);
            assertFalse(SpringCloudContextRefresher.refresh(Collections.singleton("test.value")));
        }
    }

    private MapPropertySource source(String value) {
        return new MapPropertySource("test", Collections.singletonMap("test.value", value));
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
        @Value("${test.value:fallback}")
        private String value;

        public String value() {
            return value;
        }
    }
}
