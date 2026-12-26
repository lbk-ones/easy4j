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
import io.github.lbkones.base.starter.env.EnvironmentRefreshPolicy;
import io.github.lbkones.base.starter.env.PropertySourceConverter;
import io.github.lbkones.pure.system.SysConstant;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.OriginTrackedMapPropertySource;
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

/**
 * 在 Config Data 加载后合并 Nacos 文档并生成 Spring 派生属性。
 * 刷新期间只构建当前副本，其他处理器仍可拒绝本次配置。
 */
@Order(ConfigDataEnvironmentPostProcessor.ORDER + 3)
public class ScaNacosEnvironmentTwo extends AbstractEasy4jEnvironment {
    public static final String SYS_OVERIDE_PARAMS = "easy4j-module-nacos-config-system";
    public static final String NOSYS_OVERIDE_PARAMS = "sca-nacos-environment-nosys-overide";
    private static final String MAPPED_PARAMS = "sca-nacos-environment-mapped";

    /**
     * 紧跟 Config Data 加载阶段处理受管文档。在本地占位符展开和 Easy4j 全量绑定前恢复启动属性。
     * 启动时没有原应用环境，原始文档按正常流程加载。
     */
    @Order(ConfigDataEnvironmentPostProcessor.ORDER + 1)
    public static final class RetainStartupProperties implements EnvironmentPostProcessor {

        /**
         * 以上一次有效订阅清单定位文档，避免提前绑定本次推送中本应忽略的非法值。
         *
         * @param environment 当前启动环境或刷新副本
         * @param application 当前 Spring 应用
         */
        @Override
        public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
            EnvironmentRefreshPolicy.refreshSource(environment).ifPresent(live -> {
                NacosConfigSnapshot previous = NacosConfigSnapshot.get(live);
                if (previous != null) {
                    EnvironmentRefreshPolicy.retainStartupProperties(environment.getPropertySources(), live,
                            previous::containsDocument);
                }
            });
        }
    }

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
     * 将订阅快照随副本传递到刷新完成阶段，避免后续处理器失败时污染运行环境。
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
        Map<String, String> combined = new LinkedHashMap<>();
        Set<String> names = new LinkedHashSet<>();
        Set<String> dataIds = new LinkedHashSet<>();
        for (NacosPropetiesParse.NacosDataId entry : config.getDataIds()) {
            String dataId = entry.getGroup() + "@" + entry.getDataId();
            dataIds.add(dataId);
            List<PropertySource<?>> documents = new ArrayList<>();
            for (PropertySource<?> source : sources) {
                if (NacosConfigSnapshot.isDocument(source.getName(), dataId)) {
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
            /*
             * 先把未解析的远端键放入快照，再解析引用，确保同名远端 Easy4j 键优先于命令行值。
             */
            apply(snapshot, names, new LinkedHashMap<>(system), Map.of(), other);
            PropertySourcesPropertyResolver resolver = new PropertySourcesPropertyResolver(snapshot);
            system.replaceAll((key, value) -> resolver.resolvePlaceholders(value.toString()));
        }
        Map<String, Object> aliases = new LinkedHashMap<>(system);
        new BootStrapSpecialVsResolve().handler(aliases, null);
        /*
         * 派生源只保留转换新增的键。远端原有的 Spring 键由普通远端属性源提供。
         */
        system.keySet().forEach(aliases::remove);
        other.keySet().forEach(aliases::remove);
        apply(sources, names, system, aliases, other);

        /*
         * Spring Cloud 只新增或覆盖属性源。为消失的原始文档和派生源提供同名空源，
         * 让整条链成功后的合并和差异计算同时覆盖删除场景。
         */
        NacosConfigSnapshot previous = EnvironmentRefreshPolicy.refreshSource(environment)
                .map(NacosConfigSnapshot::get).orElse(null);
        names.addAll(List.of(SYS_OVERIDE_PARAMS, MAPPED_PARAMS, NOSYS_OVERIDE_PARAMS));
        names.removeIf(name -> !sources.contains(name));
        var snapshot = new NacosConfigSnapshot(combined, names, dataIds, previous);
        snapshot.install(sources);
    }

    /**
     * 按约定顺序替换本处理器生成的三个远端属性源。
     *
     * @param sources 要更新的属性源集合，可以是启动环境、解析快照或刷新副本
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
