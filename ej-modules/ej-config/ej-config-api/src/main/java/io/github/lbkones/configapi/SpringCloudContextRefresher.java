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
package io.github.lbkones.configapi;

import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.pure.spring.SpringUtil;
import io.github.lbkones.base.starter.env.Easy4j;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.NoSuchBeanDefinitionException;
import org.springframework.context.ApplicationContext;

import java.util.Collections;
import java.util.Set;

/**
 * 兼容springcloud 配置中心体系
 * @author bokun.li
 */
@Slf4j
public class SpringCloudContextRefresher {

    public static boolean hasSpringCloudEnvironment = false;


    private static Class<?> aClass;
    private static Class<?> eventClass;

    static {
        try {
            aClass = SpringCloudContextRefresher.class.getClassLoader().loadClass("org.springframework.cloud.context.scope.refresh.RefreshScope");
            eventClass = SpringCloudContextRefresher.class.getClassLoader().loadClass("org.springframework.cloud.context.environment.EnvironmentChangeEvent");
            hasSpringCloudEnvironment = true;
        } catch (ClassNotFoundException ignored) {
        }
    }

    /**
     * Notify Spring Cloud after the caller has updated the current Environment.
     * Retained for callers that do not have a set of changed keys.
     */
    public static boolean refresh() {
        return refresh(Collections.emptySet());
    }

    /**
     * 根据当前应用上下文向 Spring Cloud 发布配置变更并刷新作用域。
     *
     * @param keys 发生变更的配置键集合
     * @return 事件通知和作用域刷新都成功时返回 {@code true}
     */
    public static boolean refresh(Set<String> keys) {
        if (!hasSpringCloudEnvironment) return false;
        ApplicationContext context = Easy4j.currentApplicationContext();
        return refresh(context == null ? SpringUtil.getApplicationContext() : context, keys);
    }

    /**
     * 在指定应用中发布环境变更，再使现有 RefreshScope 实例失效。
     *
     * @param context 本次处理所属的上下文
     * @param keys 发生变更的配置键集合
     * @return 上下文可用且两步均成功时返回 {@code true}
     */
    public static boolean refresh(ApplicationContext context, Set<String> keys) {
        if (!hasSpringCloudEnvironment) return false;
        Set<String> changedKeys = keys == null ? Collections.emptySet() : keys;
        try {
            if (context == null) {
                log.warn("Cannot refresh Spring Cloud configuration: application context is unavailable");
                return false;
            }
            Object scope = context.getBean(aClass);
            log.info("Begin refreshing Spring Cloud configuration, keys={}", changedKeys);
            Object event = eventClass.getConstructor(Object.class, Set.class).newInstance(context, changedKeys);
            // 先通知配置属性重新绑定，再使 RefreshScope Bean 失效。
            context.publishEvent(event);
            ReflectUtil.invoke(scope, "refreshAll");
            log.info("Spring Cloud configuration refreshed, keys={}", changedKeys);
            return true;
        } catch (NoSuchBeanDefinitionException e) {
            log.warn("Cannot refresh Spring Cloud configuration: RefreshScope bean is unavailable", e);
        } catch (Exception e) {
            log.error("Failed to refresh Spring Cloud configuration, keys={}", changedKeys, e);
        }
        return false;
    }
}
