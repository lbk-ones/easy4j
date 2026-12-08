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

import easy4j.infra.base.properties.NacosPropetiesParse;
import easy4j.infra.base.resolve.BootStrapSpecialVsResolve;
import easy4j.infra.base.starter.env.AbstractEasy4jEnvironment;
import easy4j.infra.base.starter.env.EnvironmentResource;
import easy4j.infra.base.starter.env.PropertySourceConverter;
import easy4j.infra.common.utils.SysConstant;
import io.github.lbkones.config.api.ConfigCenterFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.OriginTrackedMapPropertySource;
import org.springframework.cloud.context.environment.EnvironmentChangeEvent;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.PropertySourcesPropertyResolver;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

@Order(ConfigDataEnvironmentPostProcessor.ORDER + 2)
public class ScaNacosEnvironmentTwo extends AbstractEasy4jEnvironment {
    public static final String SYS_OVERIDE_PARAMS = "sca-nacos-environment-sys-overide";
    public static final String NOSYS_OVERIDE_PARAMS = "sca-nacos-environment-nosys-overide";
    private static final String MAPPED_PARAMS = "sca-nacos-environment-mapped";

    @Override
    public String getName() {
        return SYS_OVERIDE_PARAMS;
    }

    @Override
    public Properties getProperties() {
        return null;
    }

    @Override
    public void handlerEnvironMent(ConfigurableEnvironment environment, SpringApplication application) {
        if (!getEnvProperty("spring.cloud.nacos.config.enabled", Boolean.class, true)) {
            return;
        }
        NacosPropetiesParse config = NacosPropetiesParse.build(environment, true);
        MutablePropertySources sources = environment.getPropertySources();
        Map<String, String> combined = new LinkedHashMap<>();
        Set<String> names = new LinkedHashSet<>();
        Set<String> dataIds = new LinkedHashSet<>();
        for (NacosPropetiesParse.NacosDataId entry : config.getDataIds()) {
            String dataId = entry.getGroup() + "@" + entry.getDataId();
            dataIds.add(dataId);
            List<PropertySource<?>> documents = new ArrayList<>();
            for (PropertySource<?> source : sources) {
                if (isDocument(source.getName(), dataId)) {
                    documents.add(source);
                    names.add(source.getName());
                }
            }
            // Property sources are ordered from highest to lowest priority.
            Collections.reverse(documents);
            for (PropertySource<?> document : documents) {
                combined.putAll(PropertySourceConverter.toMap(document));
            }
        }

        Map<String, Object> system = new LinkedHashMap<>();
        Map<String, Object> other = new LinkedHashMap<>();
        combined.forEach((key, value) -> {
            if (key.startsWith(SysConstant.PARAM_PREFIX_DOT)) {
                system.put(key, value);
            } else {
                other.put(key, value);
            }
        });
        if (!system.isEmpty()) {
            MutablePropertySources snapshot = new MutablePropertySources();
            for (PropertySource<?> source : sources) {
                if (!ConfigurationPropertySources.isAttachedConfigurationPropertySource(source)) {
                    snapshot.addLast(source);
                }
            }
            apply(snapshot, names, new LinkedHashMap<>(system), Map.of(), other);
            PropertySourcesPropertyResolver resolver = new PropertySourcesPropertyResolver(snapshot);
            system.replaceAll((key, value) -> resolver.resolvePlaceholders(value.toString()));
        }
        Map<String, Object> aliases = new LinkedHashMap<>(system);
        new BootStrapSpecialVsResolve().handler(aliases, null);
        system.keySet().forEach(aliases::remove);
        other.keySet().forEach(aliases::remove);
        apply(sources, names, system, aliases, other);

        List<ConfigurableApplicationContext> owners = EnvironmentResource.refreshOwners(environment);
        if (owners.isEmpty()) {
            if (!combined.isEmpty()) {
                ConfigCenterFactory.get(environment).change(combined);
            }
            return;
        }

        Set<String> remaining = new LinkedHashSet<>(combined.keySet());
        remaining.addAll(aliases.keySet());
        Map<ConfigurableEnvironment, Set<String>> deletedByEnvironment = new LinkedHashMap<>();
        for (ConfigurableApplicationContext owner : owners) {
            if (owner.isActive()) {
                ConfigurableEnvironment live = owner.getEnvironment();
                Set<String> deleted = deletedByEnvironment.computeIfAbsent(live, current -> {
                    MutablePropertySources active = current.getPropertySources();
                    Set<String> removed = new LinkedHashSet<>();
                    Set<String> removedFromSubscriptions = new LinkedHashSet<>();
                    synchronized (active) {
                        for (PropertySource<?> source : active) {
                            String name = source.getName();
                            if (dataIds.stream().anyMatch(dataId -> isDocument(name, dataId)) && !names.contains(name)) {
                                Set<String> keys = PropertySourceConverter.toMap(source).keySet();
                                removed.addAll(keys);
                                removedFromSubscriptions.addAll(keys);
                                active.remove(name);
                            }
                        }
                        for (String name : List.of(SYS_OVERIDE_PARAMS, MAPPED_PARAMS, NOSYS_OVERIDE_PARAMS)) {
                            Set<String> keys = PropertySourceConverter.toMap(active.get(name)).keySet();
                            removed.addAll(keys);
                            if (!MAPPED_PARAMS.equals(name)) {
                                removedFromSubscriptions.addAll(keys);
                            }
                        }
                        apply(active, names, system, aliases, other);
                        removed.removeAll(remaining);
                    }
                    ConfigCenterFactory.replace(current, removedFromSubscriptions, combined);
                    return removed;
                });
                if (!deleted.isEmpty()) {
                    owner.publishEvent(new EnvironmentChangeEvent(owner, deleted));
                }
            }
        }
    }

    private boolean isDocument(String name, String dataId) {
        return name.equals(dataId) || name.startsWith(dataId + " (document #");
    }

    private void apply(MutablePropertySources sources, Set<String> names, Map<String, Object> system,
            Map<String, Object> aliases, Map<String, Object> other) {
        sources.remove(SYS_OVERIDE_PARAMS);
        sources.remove(MAPPED_PARAMS);
        sources.remove(NOSYS_OVERIDE_PARAMS);

        if (!system.isEmpty()) {
            sources.addFirst(new OriginTrackedMapPropertySource(SYS_OVERIDE_PARAMS, system, true));
        }
        String anchor = sources.contains(FIRST_ENV_NAME) ? FIRST_ENV_NAME : sources.stream()
                .map(PropertySource::getName).filter(names::contains).findFirst().orElse(null);
        insert(sources, MAPPED_PARAMS, aliases, anchor);
        insert(sources, NOSYS_OVERIDE_PARAMS, other, anchor);
    }

    private void insert(MutablePropertySources sources, String name, Map<String, Object> values, String anchor) {
        if (!values.isEmpty()) {
            PropertySource<?> source = new OriginTrackedMapPropertySource(name, values, true);
            if (anchor == null) {
                sources.addLast(source);
            } else {
                sources.addBefore(anchor, source);
            }
        }
    }
}
