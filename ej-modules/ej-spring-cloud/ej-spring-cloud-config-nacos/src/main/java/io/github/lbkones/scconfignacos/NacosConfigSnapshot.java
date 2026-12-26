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

import io.github.lbkones.base.starter.env.EnvironmentRefreshPolicy;
import io.github.lbkones.configapi.ConfigCenterFactory;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * 在当前环境的默认属性源中携带一次 Nacos 合并结果，不向 Spring 暴露额外的业务键。
 * 刷新副本随处理失败而丢弃，成功时由刷新器提交一次。只保存上轮的键名，不串联历史快照。
 */
final class NacosConfigSnapshot extends MapPropertySource {
    private static final String NAME = "sca-nacos-refresh-defaults";
    private final Map<String, String> values;
    private final Set<String> sources;
    private final Set<String> dataIds;
    private final Set<String> removedKeys = new LinkedHashSet<>();
    private final Set<String> removedSources = new LinkedHashSet<>();
    private boolean committed;
    volatile boolean managed;

    /**
     * 保留 Hikari 和 Boot 4 的 Druid 重绑定排除项，应用的显式配置仍优先。
     * 只清理本模块上一轮提供、且已无其他文档提供的源和键。
     *
     * @param values 按配置优先级合并的原始订阅值
     * @param sources 当前快照持有的文档和派生源名称
     * @param dataIds 带分组的订阅标识，也包括本轮尚无内容的文档
     * @param previous 上一次成功的快照，首次加载时为空
     */
    NacosConfigSnapshot(Map<String, String> values, Set<String> sources, Set<String> dataIds,
            NacosConfigSnapshot previous) {
        super(NAME, EnvironmentRefreshPolicy.SPRING_CLOUD_DEFAULTS);
        this.values = new LinkedHashMap<>(values);
        this.sources = Set.copyOf(sources);
        this.dataIds = Set.copyOf(dataIds);
        if (previous != null) {
            removedKeys.addAll(previous.values.keySet());
            removedKeys.removeAll(values.keySet());
            /*
             * 环境中保留的是已解析的启动值，订阅缓存保留原始字符串。
             * 更新和删除都排除启动字段，避免重新解析占位符引发虚假回调。
             */
            this.values.keySet().removeIf(EnvironmentRefreshPolicy::isStartupOnly);
            removedKeys.removeIf(EnvironmentRefreshPolicy::isStartupOnly);
            removedSources.addAll(previous.sources);
            removedSources.removeAll(sources);
        }
    }

    /**
     * 判断指定源是否对应当前应用的订阅清单，包含空文档首次发布及 YAML 拆分的情况。
     *
     * @param name 当前属性源名称
     * @return 属于已订阅文档时返回 true
     */
    boolean containsDocument(String name) {
        return dataIds.stream().anyMatch(dataId -> isDocument(name, dataId));
    }

    /**
     * 匹配 SCA 加载器生成的原始配置源名及其多文档后缀。
     *
     * @param name Spring 属性源名称
     * @param dataId 格式为 group@dataId 的订阅标识
     * @return 同一份订阅文档时返回 true
     */
    static boolean isDocument(String name, String dataId) {
        return name.equals(dataId) || name.startsWith(dataId + " (document #");
    }

    /**
     * 在指定环境中查找本模块的快照，不从父容器或进程全局状态推断。
     *
     * @param environment 当前环境或刷新副本
     * @return 当前快照，未加载 Nacos 时返回空
     */
    static NacosConfigSnapshot get(ConfigurableEnvironment environment) {
        return environment.getPropertySources().get(NAME) instanceof NacosConfigSnapshot snapshot ? snapshot : null;
    }

    /**
     * 登记本次配置及待删除文档的空属性源，由 Spring Cloud 在处理链通过后统一合并。
     *
     * @param target 本次启动的环境或刷新临时副本的属性源
     */
    void install(MutablePropertySources target) {
        for (String name : removedSources) {
            target.addLast(new MapPropertySource(name, Map.of()));
        }
        target.addLast(this);
    }

    /**
     * 清理合并时用于覆盖旧文档的空源，再提交本轮订阅变化。
     * 启动和手动刷新可能从多个生命周期入口抵达，同一份快照只发布一次。
     *
     * @param environment 已完成合并的应用环境
     */
    synchronized void commit(ConfigurableEnvironment environment) {
        if (committed || get(environment) != this) {
            return;
        }
        var active = environment.getPropertySources();
        for (String name : removedSources) {
            if (active.get(name) instanceof MapPropertySource source && source.getSource().isEmpty()) {
                active.remove(name);
            }
        }
        if (!values.isEmpty() || !removedKeys.isEmpty()) {
            ConfigCenterFactory.replace(environment, removedKeys, values);
        }
        committed = true;
    }
}
