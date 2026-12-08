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

import easy4j.infra.base.resolve.BootStrapSpecialVsResolve;
import easy4j.infra.base.starter.env.AbstractEasy4jEnvironment;
import easy4j.infra.base.starter.env.EnvironmentResource;
import easy4j.infra.base.starter.env.PropertySourceConverter;
import easy4j.infra.common.utils.SysConstant;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.PropertySourcesPropertyResolver;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

@Order(ConfigDataEnvironmentPostProcessor.ORDER - 2)
public class Easy4jConfigEnvironment extends AbstractEasy4jEnvironment {
    public static final String EASY4j_ENV_NAME = "easy4j-config-environment";
    public static final String E_NAME_2 = "easy4j-cc-";
    static final String RESOURCE_NAME = "easy4j-config-client";
    private static final String PRIORITY_PREFIX = "easy4j-remote-priority-";

    @Override
    public String getName() {
        return EASY4j_ENV_NAME;
    }

    @Override
    public Properties getProperties() {
        return null;
    }

    @Override
    public void handlerEnvironMent(ConfigurableEnvironment environment, SpringApplication application) {
        synchronized (environment) {
            startClient(environment);
        }
    }

    private void startClient(ConfigurableEnvironment environment) {
        MutablePropertySources sources = environment.getPropertySources();
        if (isSca() || sources.contains(RESOURCE_NAME) || !EnvironmentResource.refreshOwners(environment).isEmpty()) {
            return;
        }
        CcSpi client = CcSpiFactory.newClient();
        if (DefaultCcSpi.DEFAULT_SPI.equals(client.getName())) {
            return;
        }
        Map<String, Map<String, Object>> pending = new LinkedHashMap<>();
        AtomicBoolean initialized = new AtomicBoolean();
        AtomicBoolean closed = new AtomicBoolean();
        EnvironmentResource<CcSpi> resource = new EnvironmentResource<>(RESOURCE_NAME, client, current -> {
            closed.set(true);
            try {
                client.destroy();
            } finally {
                removeClientSources(sources);
                if (current != environment) {
                    removeClientSources(current.getPropertySources());
                    if (sources.get(RESOURCE_NAME) != null && sources.get(RESOURCE_NAME).getSource() == client) {
                        sources.remove(RESOURCE_NAME);
                    }
                }
            }
        });
        try {
            client.setBootParameters(PropertySourceConverter.toMap(sources.get(FIRST_ENV_NAME)));
            client.subscribe((key, properties) -> {
                if (closed.get() || key == null || key.isBlank() || properties == null) {
                    return;
                }
                synchronized (sources) {
                    if (!initialized.get()) {
                        pending.put(key, new LinkedHashMap<>(properties));
                        return;
                    }
                }
                List<ConfigurableApplicationContext> contexts = resource.contexts();
                if (contexts.isEmpty()) {
                    update(environment, key, properties);
                } else {
                    Map<ConfigurableEnvironment, Set<String>> changedByEnvironment = new LinkedHashMap<>();
                    for (ConfigurableApplicationContext context : contexts) {
                        if (context.isActive() && !closed.get()) {
                            Set<String> changed = changedByEnvironment.computeIfAbsent(context.getEnvironment(),
                                    current -> update(current, key, properties));
                            if (!changed.isEmpty()) {
                                SpringCloudContextRefresher.refresh(context, changed);
                            }
                        }
                    }
                }
            });
            client.start(environment);
            Map<String, Properties> loaded = client.getConfig();
            if (loaded == null || loaded.values().stream().noneMatch(p -> p != null && !p.isEmpty())) {
                throw new IllegalStateException("No configuration was returned by " + client.getName());
            }
            synchronized (sources) {
                client.getConfigOrder().forEach(key -> update(environment, key, Map.of()));
                loaded.forEach((key, properties) -> {
                    if (key != null && !key.isBlank() && properties != null && !properties.isEmpty()) {
                        Map<String, Object> values = new LinkedHashMap<>();
                        properties.forEach((name, value) -> values.put(name.toString(), value));
                        update(environment, key, values);
                    }
                });
                pending.forEach((key, properties) -> update(environment, key, properties));
                pending.clear();
                initialized.set(true);
            }
            sources.addLast(resource);
        } catch (RuntimeException | Error failure) {
            closed.set(true);
            removeClientSources(sources);
            try {
                client.destroy();
            } catch (RuntimeException | Error cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    private void removeClientSources(MutablePropertySources sources) {
        sources.stream().map(PropertySource::getName).filter(name -> name.startsWith(E_NAME_2) || name.startsWith(PRIORITY_PREFIX))
                .toList().forEach(sources::remove);
    }

    private Set<String> update(ConfigurableEnvironment environment, String key, Map<String, Object> properties) {
        MutablePropertySources sources = environment.getPropertySources();
        String name = E_NAME_2 + key;
        String priorityName = PRIORITY_PREFIX + key;
        synchronized (sources) {
            Map<String, Object> nativeValues = new LinkedHashMap<>();
            Map<String, Object> easy4jValues = new LinkedHashMap<>();
            properties.forEach((property, value) -> {
                if (property != null && value != null) {
                    Map<String, Object> target = property.startsWith(SysConstant.PARAM_PREFIX_DOT)
                            ? easy4jValues : nativeValues;
                    target.put(property, value.toString());
                }
            });
            Map<String, Object> mapped = new LinkedHashMap<>();
            if (!properties.isEmpty()) {
                MutablePropertySources snapshot = new MutablePropertySources();
                sources.forEach(source -> {
                    if (!ConfigurationPropertySources.isAttachedConfigurationPropertySource(source)) {
                        snapshot.addLast(source);
                    }
                });
                insert(snapshot, new MapPropertySource(name, nativeValues), false);
                insert(snapshot, new MapPropertySource(priorityName, easy4jValues), true);
                PropertySourcesPropertyResolver resolver = new PropertySourcesPropertyResolver(snapshot);
                easy4jValues.replaceAll((property, value) -> resolver.resolvePlaceholders(value.toString()));
                nativeValues.replaceAll((property, value) -> resolver.resolvePlaceholders(value.toString()));
                mapped.putAll(easy4jValues);
                mapped.putAll(nativeValues);
                new BootStrapSpecialVsResolve().handler(mapped, null);
                easy4jValues.keySet().forEach(mapped::remove);
                mapped.putAll(nativeValues);
            }
            Map<String, String> oldValues = PropertySourceConverter.toMap(sources.get(name));
            oldValues.putAll(PropertySourceConverter.toMap(sources.get(priorityName)));
            Map<String, Object> newValues = new LinkedHashMap<>(mapped);
            newValues.putAll(easy4jValues);
            Set<String> changed = new HashSet<>(oldValues.keySet());
            changed.addAll(newValues.keySet());
            changed.removeIf(property ->
                    Objects.equals(oldValues.get(property), Objects.toString(newValues.get(property), null)));
            // Retain an empty source so a recreated Data ID resumes its configured position.
            insert(sources, new MapPropertySource(name, mapped), false);
            insert(sources, new MapPropertySource(priorityName, easy4jValues), true);
            return changed;
        }
    }

    private void insert(MutablePropertySources sources, MapPropertySource source, boolean priority) {
        if (sources.contains(source.getName())) {
            sources.replace(source.getName(), source);
        } else if (priority) {
            String last = null;
            for (PropertySource<?> candidate : sources) {
                if (candidate.getName().startsWith(PRIORITY_PREFIX)) {
                    last = candidate.getName();
                }
            }
            if (last == null) {
                sources.addFirst(source);
            } else {
                sources.addAfter(last, source);
            }
        } else if (sources.contains(FIRST_ENV_NAME)) {
            sources.addBefore(FIRST_ENV_NAME, source);
        } else {
            sources.addLast(source);
        }
    }
}
