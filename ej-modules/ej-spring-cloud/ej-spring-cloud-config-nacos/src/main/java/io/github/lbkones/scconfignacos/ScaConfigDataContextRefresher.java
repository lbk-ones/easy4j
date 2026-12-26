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

import org.springframework.cloud.autoconfigure.RefreshAutoConfiguration.RefreshProperties;
import org.springframework.cloud.context.properties.ConfigurationPropertiesRebinder;
import org.springframework.cloud.context.refresh.ConfigDataContextRefresher;
import org.springframework.cloud.context.scope.refresh.RefreshScope;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.util.Set;

/**
 * 复用 Spring Cloud 的环境副本、处理链和差异计算，延迟提交当前应用的 Nacos 订阅。
 * 同一应用的推送和手动刷新串行执行，失败仅恢复属性源和可重新绑定的配置，
 * 不重复广播事件或撤销业务监听器已经产生的外部副作用。
 */
final class ScaConfigDataContextRefresher extends ConfigDataContextRefresher {
    private MutablePropertySources candidate;

    /**
     * 使用当前应用的刷新范围和保留属性源设置。
     *
     * @param context 所属应用上下文
     * @param scope 由 Spring Cloud 管理的刷新作用域
     * @param properties 当前应用的刷新配置
     */
    ScaConfigDataContextRefresher(ConfigurableApplicationContext context, RefreshScope scope,
            RefreshProperties properties) {
        super(context, scope, properties);
    }

    /**
     * 刷新环境并销毁旧的作用域实例，成功后再通知按键订阅者。
     *
     * @return Spring Cloud 计算出的变更键
     * @throws RuntimeException 环境重建、重绑定或作用域刷新失败
     */
    @Override
    public synchronized Set<String> refresh() {
        return refresh(true);
    }

    /**
     * 仅刷新环境和配置绑定，保留手动刷新时不重建作用域的语义。
     *
     * @return Spring Cloud 计算出的变更键
     * @throws RuntimeException 环境重建或重绑定失败
     */
    @Override
    public synchronized Set<String> refreshEnvironment() {
        return refresh(false);
    }

    /**
     * 记录本轮临时属性源，失败时只撤回 Spring Cloud 从该副本合并的对象。
     * 刷新入口持有当前刷新器的锁，退出时清除引用。
     *
     * @param source 正在运行的应用环境
     * @return 由 Spring Cloud 按保留列表生成的环境副本
     */
    @Override
    protected StandardEnvironment copyEnvironment(ConfigurableEnvironment source) {
        StandardEnvironment copy = super.copyEnvironment(source);
        candidate = copy.getPropertySources();
        return copy;
    }

    /**
     * 在所有环境处理器成功后由父类合并属性源，标记本轮快照由当前刷新器负责提交。
     */
    @Override
    protected void updateEnvironment() {
        super.updateEnvironment();
        NacosConfigSnapshot current = NacosConfigSnapshot.get(getContext().getEnvironment());
        if (current != null) {
            current.managed = true;
        }
    }

    /**
     * 保存属性源引用和顺序，统一控制刷新成功与失败的提交边界。
     *
     * @param refreshScope 是否同步刷新作用域
     * @return 本轮变更键
     * @throws RuntimeException 刷新失败时传回原异常，恢复失败作为附加异常保留
     */
    private Set<String> refresh(boolean refreshScope) {
        if (candidate != null) {
            throw new IllegalStateException("环境刷新期间不能在同一应用中再次触发刷新");
        }
        var environment = getContext().getEnvironment();
        MutablePropertySources active = environment.getPropertySources();
        MutablePropertySources before = new MutablePropertySources(active);
        boolean refreshingScope = false;
        NacosConfigSnapshot previous = NacosConfigSnapshot.get(environment);
        try {
            /*
             * 父类的 refresh() 会先调用 refreshEnvironment()。这里显式保留相同顺序，
             * 避免内部调用在作用域刷新之前就向订阅队列写入本次变更。
             */
            Set<String> changed = super.refreshEnvironment();
            if (refreshScope) {
                refreshingScope = true;
                getScope().refreshAll();
            }
            NacosConfigSnapshot current = NacosConfigSnapshot.get(environment);
            if (current != null && current != previous) {
                current.commit(environment);
            }
            return changed;
        } catch (RuntimeException | Error failure) {
            boolean merged = NacosConfigSnapshot.get(environment) != previous;
            try {
                if (candidate != null) {
                    restore(active, before);
                }
                /*
                 * 变更事件可能已经重绑部分 Bean。只在进入合并阶段后用旧值补偿，
                 * 不重新发布失败事件，也不重新加载远端配置。
                 */
                if (merged && getContext().isActive()) {
                    getContext().getBeanProvider(ConfigurationPropertiesRebinder.class)
                            .ifAvailable(ConfigurationPropertiesRebinder::rebind);
                }
            } catch (RuntimeException | Error rollbackFailure) {
                failure.addSuppressed(rollbackFailure);
            }
            if (refreshingScope) {
                /*
                 * 作用域事件监听器可能已按失败配置创建实例。清缓存后按旧环境懒加载，
                 * 不再调用 refreshAll，避免再次投递同一事件。
                 */
                try {
                    getScope().destroy();
                } catch (RuntimeException | Error cleanupFailure) {
                    failure.addSuppressed(cleanupFailure);
                }
            }
            throw failure;
        } finally {
            candidate = null;
        }
    }

    /**
     * 只替换本轮发生变化的属性源并移除新源，避免清空属性源期间暂时丢失系统配置。
     *
     * @param active 正式环境的属性源
     * @param before 开始刷新时按优先级保存的属性源
     */
    private void restore(MutablePropertySources active, MutablePropertySources before) {
        synchronized (active) {
            /*
             * Spring Cloud 只对同名源做原位替换或插入新增源。按对象身份回撤这些操作，
             * 保留原有优先级，也不误删刷新期间由其他线程登记的环境资源。
             */
            for (PropertySource<?> source : candidate) {
                String name = source.getName();
                PropertySource<?> original = before.get(name);
                if (active.get(name) != source || original == source) {
                    continue;
                }
                if (original == null) {
                    active.remove(name);
                } else {
                    active.replace(name, original);
                }
            }
        }
    }
}
