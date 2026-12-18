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
package io.github.lbkones.dbaccess.orm.plugin;

import io.github.lbkones.dbaccess.orm.*;
import io.github.lbkones.dbaccess.orm.plugin.impl.*;
import io.github.lbkones.pure.system.ServiceLoaderUtil;
import io.github.lbkones.pure.text.StrUtil;
import lombok.extern.slf4j.Slf4j;

import javax.sql.DataSource;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * 组装无状态内置插件和自动发现的 SPI。每次操作只选择一次插件，任何阶段均使用相同顺序。
 * Spring 插件由应用自己的 AccessConfig 持有，避免不同容器之间共享实例。
 */
@Slf4j
public class Plugins {
    private static final List<IPlugin> SPI = List.copyOf(ServiceLoaderUtil.loadList(IPlugin.class));
    public static final List<IPlugin> staticAll = new ArrayList<>(SPI);

    static {
        staticAll.add(new LogicDeletePlugin());
        staticAll.add(new TenantIdPlugin());
        staticAll.add(new VersionLockPlugin());
        staticAll.add(new BlockAttackPlugin());
        staticAll.add(new PageLimitPlugin());
        staticAll.add(new QueryTimeoutPlugin());
    }

    /**
     * 先取显式配置，再补入未重复的 SPI 插件。无插件的常用路径不创建临时集合。
     *
     * @param config 当前 ORM 配置
     * @return 名称唯一、顺序稳定的本次插件快照
     */
    public static List<IPlugin> chain(AccessConfig config) {
        var configured = config.getPluginList();
        if (SPI.isEmpty() && (configured == null || configured.isEmpty())) return List.of();
        /*
         * 单插件无需构造临时索引。默认列表支持并发替换，大小判断只作提示，
         * 再通过同一迭代器的快照确认确实只有一个元素，避免遗漏后加入的插件。
         */
        if (SPI.isEmpty() && configured != null && configured.size() == 1) {
            var iterator = configured.iterator();
            if (!iterator.hasNext()) return List.of();
            var only = iterator.next();
            if (!iterator.hasNext()) {
                return only != null && StrUtil.isNotBlank(only.getName()) ? List.of(only) : List.of();
            }
        }
        var selected = new LinkedHashMap<String, IPlugin>();
        if (configured != null) {
            for (var plugin : configured) {
                if (plugin != null && StrUtil.isNotBlank(plugin.getName())) selected.putIfAbsent(plugin.getName(), plugin);
            }
        }
        for (var plugin : SPI) {
            if (StrUtil.isNotBlank(plugin.getName())) selected.putIfAbsent(plugin.getName(), plugin);
        }
        return List.copyOf(selected.values());
    }

    /**
     * 兼容独立调用的插件路由入口。
     *
     * @param access 输入参数
     * @param config 当前 ORM 配置
     * @return 首个匹配的数据源，未匹配时返回空
     */
    public static DataSource getDataSource(Access<?> access, AccessConfig config) {
        for (var plugin : chain(config)) {
            DataSource selected = plugin.getDataSource(access);
            if (selected != null) return selected;
        }
        return null;
    }

    /**
     * 兼容独立执行的参数初始化入口。
     *
     * @param access 当前输入参数
     * @param config 当前配置
     */
    public static void init(Access<?> access, AccessConfig config) {
        for (var plugin : chain(config)) plugin.init(access);
    }

    /**
     * 读取本次调用的插件快照，手工创建的上下文使用所属配置。
     *
     * @param context 执行上下文
     * @return 生效的插件
     */
    public static List<IPlugin> list(RuntimeContext<?> context) {
        return context.getPlugins() == null ? chain(context.getConfig()) : context.getPlugins();
    }

    /**
     * 按执行快照逆序通知语句结束。观测回调异常只记录日志，避免覆盖数据库异常或改变事务结果。
     *
     * @param plugins 本条语句开始时选定的插件快照
     * @param context 仍由当前线程持有的语句上下文
     * @param elapsedNanos 本条语句的处理耗时，单位纳秒，不含本轮通知
     * @param failure 执行失败时的异常，成功时为空
     */
    public static void afterStatement(List<IPlugin> plugins, RuntimeContext<?> context,
                                      long elapsedNanos, Throwable failure) {
        for (int index = plugins.size() - 1; index >= 0; index--) {
            try {
                plugins.get(index).afterStatement(context, elapsedNanos, failure);
            } catch (RuntimeException observerFailure) {
                log.error("ORM 语句观测回调失败", observerFailure);
            }
        }
    }

    /**
     * 按进入顺序的逆序释放插件资源，单个插件失败不会阻断其他清理。
     *
     * @param context 即将关闭的上下文
     * @param <T> 本次实体类型
     */
    public static <T> void finish(RuntimeContext<T> context) {
        var plugins = list(context);
        for (int index = plugins.size() - 1; index >= 0; index--) {
            try {
                plugins.get(index).finish(context);
            } catch (Exception failure) {
                log.error("ORM 插件清理失败", failure);
            }
        }
    }
}
