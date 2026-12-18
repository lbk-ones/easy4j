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
package io.github.lbkones.base.starter.env;

import org.springframework.boot.env.DefaultPropertiesPropertySource;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.PropertySource;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Retains environment resources until their last context closes. */
public final class EnvironmentResource<T> extends PropertySource<T> {
    private static final String OWNERS = EnvironmentResource.class.getName() + ".owners";
    private final List<ConfigurableApplicationContext> contexts = new ArrayList<>();
    private final Consumer<ConfigurableEnvironment> release;
    private boolean closed;

    /**
     * 建立由环境持有的资源记录，保存最后一个上下文关闭时执行的释放动作。
     *
     * @param name 用来登记资源的属性源名称
     * @param source 需要随环境释放的实际资源
     * @param release 最后一个应用离开时执行的资源释放动作
     */
    public EnvironmentResource(String name, T source, Consumer<ConfigurableEnvironment> release) {
        super(name, source);
        this.release = release;
    }

    /**
     * 实现属性源读取接口，该源仅用于存放环境资源。
     *
     * @param name 属性解析器传入的查询键
     * @return 固定返回 {@code null}
     */
    @Override
    public Object getProperty(String name) {
        return null;
    }

    /**
     * 复制当前仍登记在此资源上的应用上下文列表。
     *
     * @return 调用时的上下文列表快照
     */
    public synchronized List<ConfigurableApplicationContext> contexts() {
        return List.copyOf(contexts);
    }

    /**
     * 登记使用资源的上下文，拒绝将已关闭资源绑定到新上下文。
     *
     * @param context 本次处理所属的上下文
     */
    private synchronized void add(ConfigurableApplicationContext context) {
        if (closed) {
            throw new IllegalStateException("Environment resource already closed: " + getName());
        }
        if (!contexts.contains(context)) {
            contexts.add(context);
        }
    }

    /**
     * 移除指定上下文的登记，并在无人使用时释放资源和清理对应属性源。
     *
     * @param context 本次处理所属的上下文
     * @param environment 本次操作所属的 Spring 环境
     */
    private void remove(ConfigurableApplicationContext context, ConfigurableEnvironment environment) {
        synchronized (this) {
            if (context != null) {
                contexts.remove(context);
            }
            if (closed || !contexts.isEmpty()) {
                return;
            }
            // 只有最后一个持有者离开时才标记关闭；在锁外执行实际释放。
            closed = true;
        }
        try {
            release.accept(environment);
        } finally {
            var sources = environment.getPropertySources();
            synchronized (sources) {
                // 只移除当前资源自己的登记，避免清掉此后安装的同名源。
                if (sources.get(getName()) == this) {
                    sources.remove(getName());
                }
            }
        }
    }

    /**
     * 将当前环境中的资源与应用上下文绑定，注册只处理本上下文关闭事件的监听器。
     *
     * @param context 本次处理所属的上下文
     */
    public static void attach(ConfigurableApplicationContext context) {
        ConfigurableEnvironment environment = context.getEnvironment();
        var sources = environment.getPropertySources();
        synchronized (sources) {
            Owners owners = owners(environment);
            if (owners == null) {
                owners = new Owners();
                PropertySource<?> defaults = sources.get(DefaultPropertiesPropertySource.NAME);
                Map<String, Object> values = new LinkedHashMap<>();
                if (defaults != null && defaults.getSource() instanceof Map<?, ?> map) {
                    map.forEach((key, value) -> values.put(key.toString(), value));
                }
                // Spring Cloud 刷新副本会保留默认属性，因此可借此找到运行中的持有者。
                values.put(OWNERS, owners);
                DefaultPropertiesPropertySource source = new DefaultPropertiesPropertySource(values);
                if (defaults == null) {
                    sources.addLast(source);
                } else {
                    sources.replace(defaults.getName(), source);
                }
            }

            Owners attachedOwners = owners;
            attachedOwners.add(context);
            context.addApplicationListener(event -> {
                if (event instanceof ContextClosedEvent closed && closed.getApplicationContext() == context) {
                    close(context, environment);
                }
            });
            for (PropertySource<?> source : sources) {
                if (source instanceof EnvironmentResource<?> resource) {
                    resource.add(context);
                }
            }
        }
    }

    /**
     * 将资源安装到环境，并登记环境当前已有的持有者。
     *
     * @param environment 本次操作所属的 Spring 环境
     * @param resource 待加载或登记的资源
     */
    public static void install(ConfigurableEnvironment environment, EnvironmentResource<?> resource) {
        var sources = environment.getPropertySources();
        synchronized (sources) {
            Owners owners = owners(environment);
            if (owners != null) {
                // 允许应用启动后新增资源，并让已启动的上下文参与其关闭管理。
                owners.snapshot().forEach(resource::add);
            }
            sources.addLast(resource);
        }
    }

    /**
     * 通过刷新副本保留的默认属性关联到原运行上下文。
     *
     * @param candidate 待判断的环境，可能是刷新副本
     * @return 属于该刷新副本的应用上下文列表；普通环境返回空列表
     */
    public static List<ConfigurableApplicationContext> refreshOwners(ConfigurableEnvironment candidate) {
        Owners owners = owners(candidate);
        if (owners != null) {
            List<ConfigurableApplicationContext> contexts = owners.snapshot();
            if (contexts.stream().noneMatch(context -> context.getEnvironment() == candidate)) {
                return contexts;
            }
        }
        return List.of();
    }

    /**
     * 解除环境对指定上下文的登记，并尝试释放该环境中的资源。
     *
     * @param context 本次处理所属的上下文
     * @param environment 本次操作所属的 Spring 环境
     */
    public static void close(ConfigurableApplicationContext context, ConfigurableEnvironment environment) {
        if (environment == null) {
            return;
        }
        Owners owners = owners(environment);
        if (context != null && owners != null) {
            owners.remove(context);
        }
        for (PropertySource<?> source : environment.getPropertySources()) {
            if (source instanceof EnvironmentResource<?> resource) {
                resource.remove(context, environment);
            }
        }
    }

    /**
     * 读取环境默认属性源中保存的持有者记录。
     *
     * @param environment 本次操作所属的 Spring 环境
     * @return 持有者记录；尚未登记时返回 {@code null}
     */
    private static Owners owners(ConfigurableEnvironment environment) {
        PropertySource<?> defaults = environment.getPropertySources().get(DefaultPropertiesPropertySource.NAME);
        return defaults != null && defaults.getProperty(OWNERS) instanceof Owners owners ? owners : null;
    }

    private static final class Owners {
        private final List<ConfigurableApplicationContext> contexts = new ArrayList<>();

        /**
         * 记下正在使用该环境的应用上下文。
         *
         * @param context 本次处理所属的上下文
         */
        synchronized void add(ConfigurableApplicationContext context) {
            contexts.add(context);
        }

        /**
         * 从环境持有者列表移除关闭的上下文。
         *
         * @param context 本次处理所属的上下文
         */
        synchronized void remove(ConfigurableApplicationContext context) {
            contexts.remove(context);
        }

        /**
         * 复制环境持有者列表，供刷新和资源安装时遍历。
         *
         * @return 当前持有者列表的快照
         */
        synchronized List<ConfigurableApplicationContext> snapshot() {
            return List.copyOf(contexts);
        }
    }
}
