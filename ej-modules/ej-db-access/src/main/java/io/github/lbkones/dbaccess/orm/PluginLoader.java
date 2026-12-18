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
package io.github.lbkones.dbaccess.orm;

import io.github.lbkones.dbaccess.orm.plugin.IObtainTenantId;
import io.github.lbkones.dbaccess.orm.plugin.IPlugin;
import io.github.lbkones.dbaccess.orm.plugin.Plugins;
import io.github.lbkones.pure.spring.SpringUtil;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;

/**
 * 每个 Spring 容器单独持有可选插件提供者。在构造 ORM 时按配置顺序解析，
 * 避免全局静态列表导致的多应用串用及 Bean 初始化顺序问题。
 */
@Component
public class PluginLoader {
    private ObjectProvider<IPlugin> providers;
    @Autowired
    private ObjectProvider<IObtainTenantId> tenants;

    /**
     * 延迟发现 Spring 插件，不在创建加载器时提前实例化业务组件。
     *
     * @param provider 当前容器中的插件提供者
     */
    @Autowired
    public void setPluginsList(ObjectProvider<IPlugin> provider) {
        this.providers = provider;
    }

    /**
     * 为独立构造的访问对象加载插件，没有 Spring 容器时只解析内置名称。
     *
     * @param plugins 需要启用的插件列表，空时不加载
     * @param config 待装配配置
     */
    public static void loader(List<String> plugins, AccessConfig config) {
        var context = SpringUtil.getApplicationContext();
        var loader = context == null ? null : context.getBeanProvider(PluginLoader.class).getIfAvailable();
        (loader == null ? new PluginLoader() : loader).configure(plugins, config);
    }

    /**
     * 显式配置的同名 Spring 实现优先于内置插件，重复名称在执行链中只出现一次。
     *
     * @param plugins 按期望顺序声明的插件名称
     * @param config 只属于当前 ORM 实例的配置
     * @throws IllegalArgumentException 找不到配置的插件，防止策略静默失效
     */
    public void configure(List<String> plugins, AccessConfig config) {
        if (plugins == null || plugins.isEmpty()) return;
        var available = new LinkedHashMap<String, IPlugin>();
        if (providers != null) providers.orderedStream().forEach(p -> available.putIfAbsent(p.getName(), p));
        for (var plugin : Plugins.staticAll) available.putIfAbsent(plugin.getName(), plugin);
        for (String name : plugins) {
            var plugin = available.get(name);
            if (plugin == null) throw new IllegalArgumentException("没有名为 " + name + " 的 ORM 插件");
            config.addPlugin(plugin);
        }
        if (plugins.contains("tenantIdPlugin") && config.getIObtainTenantId() == null && tenants != null) {
            config.setIObtainTenantId(tenants.getIfAvailable());
        }
    }
}
