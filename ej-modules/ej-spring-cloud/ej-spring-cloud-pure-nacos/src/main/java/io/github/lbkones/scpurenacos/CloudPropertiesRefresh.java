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

import lombok.extern.apachecommons.CommonsLog;
import org.springframework.beans.BeansException;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;

import java.util.Set;

/**
 * 将 Nacos 配置变更通知给宿主提供的 Spring Cloud Context。
 * 实例随应用上下文创建，由 Nacos 的回调线程调用，不持有独立执行器。
 */
@CommonsLog
public class CloudPropertiesRefresh implements ApplicationContextAware {
    private static final Class<?> REFRESH_SCOPE;
    private static final Class<?> CHANGE_EVENT;

    static {
        /*
         * Spring Cloud Context 由宿主按 Boot 版本选配。缺少相关类型时仍可加载、更新环境属性。
         */
        Class<?> refreshScope = null;
        Class<?> changeEvent = null;
        try {
            ClassLoader loader = CloudPropertiesRefresh.class.getClassLoader();
            refreshScope = loader.loadClass("org.springframework.cloud.context.scope.refresh.RefreshScope");
            changeEvent = loader.loadClass("org.springframework.cloud.context.environment.EnvironmentChangeEvent");
        } catch (ClassNotFoundException ignored) {
        }
        REFRESH_SCOPE = refreshScope;
        CHANGE_EVENT = changeEvent;
    }

    ApplicationContext applicationContext;

    /**
     * 保存当前容器，供配置到达后发布事件和查找刷新作用域。
     *
     * @param applicationContext 注册该组件的应用上下文
     */
    @Override
    public void setApplicationContext(ApplicationContext applicationContext) throws BeansException {
        this.applicationContext = applicationContext;
    }

    /**
     * 属性源更新后，先发布变更事件，再清除刷新作用域中缓存的实例。
     * 宿主没有 Spring Cloud Context 时跳过通知，通知失败时记录异常并保留已更新的属性源。
     *
     * @param keys 新增、修改或删除的配置键，为空时不触发刷新
     */
    public void sendRefreshEvent(Set<String> keys) {
        if (keys == null || keys.isEmpty() || REFRESH_SCOPE == null || CHANGE_EVENT == null) {
            return;
        }
        try {
            Object event = CHANGE_EVENT.getConstructor(Object.class, Set.class).newInstance(applicationContext, keys);
            applicationContext.publishEvent(event);
            Object scope = applicationContext.getBean(REFRESH_SCOPE);
            REFRESH_SCOPE.getMethod("refreshAll").invoke(scope);
            log.info("Refreshed Spring Cloud configuration for keys " + keys);
        } catch (Exception e) {
            log.error("Failed to refresh Spring Cloud configuration for keys " + keys, e);
        }
    }

}
