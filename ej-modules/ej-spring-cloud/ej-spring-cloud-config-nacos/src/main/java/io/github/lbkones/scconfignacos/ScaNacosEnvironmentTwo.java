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

import io.github.lbkones.base.properties.NacosPropetiesParse;
import io.github.lbkones.base.resolve.BootStrapSpecialVsResolve;
import io.github.lbkones.base.starter.env.AbstractEasy4jEnvironment;
import io.github.lbkones.base.starter.env.EnvironmentResource;
import io.github.lbkones.base.starter.env.PropertySourceConverter;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.configapi.ConfigCenterFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.OriginTrackedMapPropertySource;
import org.springframework.cloud.context.environment.EnvironmentChangeEvent;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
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

/**
 * 在 Spring Boot 完成 Config Data 加载后，合并 Nacos 配置并生成 Easy4j 对应的 Spring 属性。
 */
@Order(ConfigDataEnvironmentPostProcessor.ORDER + 2)
public class ScaNacosEnvironmentTwo extends AbstractEasy4jEnvironment {
    public static final String SYS_OVERIDE_PARAMS = "easy4j-module-nacos-config-system";
    public static final String NOSYS_OVERIDE_PARAMS = "sca-nacos-environment-nosys-overide";
    private static final String MAPPED_PARAMS = "sca-nacos-environment-mapped";

    /**
     * 返回处理器使用的 Easy4j 远端覆盖源名称。
     *
     * @return Easy4j 远端覆盖源的名称
     */
    @Override
    public String getName() {
        return SYS_OVERIDE_PARAMS;
    }

    /**
     * 声明通过环境回调动态生成属性源。
     *
     * @return {@code null}，表示没有可预先注入的固定属性
     */
    @Override
    public Properties getProperties() {
        return null;
    }

    /**
     * 合并已加载的 Nacos 文档，按远端属性优先级解析占位符，再生成 Spring 派生属性。
     * 为连接池提供最低优先级的重绑定排除列表。刷新时同步更新所属上下文，并通知其中已删除的配置键。
     *
     * @param environment 本次处理的环境，启动时是应用环境，刷新时是临时副本
     * @param application Spring Boot 传入的应用实例
     */
    @Override
    public void handlerEnvironMent(ConfigurableEnvironment environment, SpringApplication application) {
        if (!getEnvProperty("spring.cloud.nacos.config.enabled", Boolean.class, true)) {
            return;
        }
        NacosPropetiesParse config = NacosPropetiesParse.build(environment, true);
        MutablePropertySources sources = environment.getPropertySources();
        /*
         * Spring Cloud 5.1 重绑定配置时会尝试重置已启动的 Druid 连接池，破坏驱动和 URL。
         * 保留框架默认的 Hikari 排除项，在 Config Data 加载后追加默认值，让应用的显式设置优先。
         */
        sources.addLast(new MapPropertySource("sca-nacos-refresh-defaults", Map.of(
                "spring.cloud.refresh.never-refreshable",
                "com.zaxxer.hikari.HikariDataSource,com.alibaba.druid.spring.boot4.autoconfigure.DruidDataSourceWrapper")));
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
            // 环境按优先级从高到低排列。反向合并，让同一 Data ID 中优先级较高的文档覆盖较低的文档。
            Collections.reverse(documents);
            for (PropertySource<?> document : documents) {
                combined.putAll(PropertySourceConverter.toMap(document));
            }
        }

        // 按键前缀拆分远端配置，分别保留 Easy4j 键和普通 Spring 键的覆盖顺序。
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
            // Boot 的聚合属性源仍指向原环境。跳过它，让解析器只按本次快照的顺序查找属性。
            MutablePropertySources snapshot = new MutablePropertySources();
            for (PropertySource<?> source : sources) {
                if (!ConfigurationPropertySources.isAttachedConfigurationPropertySource(source)) {
                    snapshot.addLast(source);
                }
            }
            // 先把未解析的远端键放入快照，再解析引用，确保同名远端 Easy4j 键优先于命令行值。
            apply(snapshot, names, new LinkedHashMap<>(system), Map.of(), other);
            PropertySourcesPropertyResolver resolver = new PropertySourcesPropertyResolver(snapshot);
            system.replaceAll((key, value) -> resolver.resolvePlaceholders(value.toString()));
        }
        Map<String, Object> aliases = new LinkedHashMap<>(system);
        new BootStrapSpecialVsResolve().handler(aliases, null);
        // 派生源只保留转换新增的键。远端原有的 Spring 键由普通远端属性源提供。
        system.keySet().forEach(aliases::remove);
        other.keySet().forEach(aliases::remove);
        apply(sources, names, system, aliases, other);

        List<ConfigurableApplicationContext> owners = EnvironmentResource.refreshOwners(environment);
        if (owners.isEmpty()) {
            // 启动时登记合并后的 Nacos 配置，供当前环境的订阅者读取。
            if (!combined.isEmpty()) {
                ConfigCenterFactory.get(environment).change(combined);
            }
            return;
        }

        Set<String> remaining = new LinkedHashSet<>(combined.keySet());
        remaining.addAll(aliases.keySet());
        // 多个上下文共享同一环境时，只清理一次属性源，各上下文分别接收删除事件。
        Map<ConfigurableEnvironment, Set<String>> deletedByEnvironment = new LinkedHashMap<>();
        for (ConfigurableApplicationContext owner : owners) {
            if (owner.isActive()) {
                ConfigurableEnvironment live = owner.getEnvironment();
                Set<String> deleted = deletedByEnvironment.computeIfAbsent(live, current -> {
                    MutablePropertySources active = current.getPropertySources();
                    Set<String> removed = new LinkedHashSet<>();
                    Set<String> removedFromSubscriptions = new LinkedHashSet<>();
                    synchronized (active) {
                        // 移除仍在订阅列表中、但本次刷新未返回的原始 Nacos 文档。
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
                        // 其他 Data ID 仍提供的键继续有效，从删除事件中排除。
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

    /**
     * 判断属性源是否属于指定的 Nacos 配置，兼容多文档 YAML 的文档编号后缀。
     *
     * @param name Spring 属性源名称
     * @param dataId 包含分组的配置标识，格式为 {@code group@dataId}
     * @return 属性源属于该配置时返回 {@code true}
     */
    private boolean isDocument(String name, String dataId) {
        return name.equals(dataId) || name.startsWith(dataId + " (document #");
    }

    /**
     * 按约定顺序替换本处理器生成的三个远端属性源。
     *
     * @param sources 要更新的属性源集合，可以是启动环境、解析快照或刷新后的运行环境
     * @param names 本轮加载的 Nacos 原始文档属性源名称，用于查找备用插入位置
     * @param system 远端 Easy4j 键，放在属性源集合首位
     * @param aliases 由 Easy4j 键转换得到的 Spring 派生属性
     * @param other 远端原有的普通 Spring 属性
     */
    private void apply(MutablePropertySources sources, Set<String> names, Map<String, Object> system,
            Map<String, Object> aliases, Map<String, Object> other) {
        sources.remove(SYS_OVERIDE_PARAMS);
        sources.remove(MAPPED_PARAMS);
        sources.remove(NOSYS_OVERIDE_PARAMS);

        if (!system.isEmpty()) {
            sources.addFirst(new OriginTrackedMapPropertySource(SYS_OVERIDE_PARAMS, system, true));
        }
        // 优先使用 Easy4j 引导源作为插入位置，缺失时使用当前集合中首个已加载的 Nacos 文档源。
        String anchor = sources.contains(FIRST_ENV_NAME) ? FIRST_ENV_NAME : sources.stream()
                .map(PropertySource::getName).filter(names::contains).findFirst().orElse(null);
        insert(sources, MAPPED_PARAMS, aliases, anchor);
        insert(sources, NOSYS_OVERIDE_PARAMS, other, anchor);
    }

    /**
     * 将非空属性源插入指定位置之前，未指定位置时追加到末尾。
     *
     * @param sources 要插入的属性源集合
     * @param name 新属性源的名称
     * @param values 新属性源包含的键值
     * @param anchor 作为插入位置参照的源名称，允许为 {@code null}
     */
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
