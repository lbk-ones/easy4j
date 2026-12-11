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
package easy4j.infra.dbaccess.orm.plugin;

import io.github.lbkones.pure.system.ServiceLoaderUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.collection.ListTs;
import easy4j.infra.dbaccess.orm.Access;
import easy4j.infra.dbaccess.orm.AccessConfig;
import easy4j.infra.dbaccess.orm.RuntimeContext;
import easy4j.infra.dbaccess.orm.plugin.impl.LogicDeletePlugin;
import easy4j.infra.dbaccess.orm.plugin.impl.TenantIdPlugin;
import easy4j.infra.dbaccess.orm.plugin.impl.VersionLockPlugin;
import lombok.extern.slf4j.Slf4j;

import javax.sql.DataSource;
import java.util.*;

@Slf4j
public class Plugins {

    private final static List<IPlugin> iSqlDialectList = ServiceLoaderUtil.loadList(IPlugin.class);
    public final static List<IPlugin> staticAll = ServiceLoaderUtil.loadList(IPlugin.class);

    static {
        staticAll.add(new LogicDeletePlugin());
        staticAll.add(new TenantIdPlugin());
        staticAll.add(new VersionLockPlugin());
    }

    public static DataSource getDataSource(Access<?> access, AccessConfig accessConfig) {
        ArrayList<IPlugin> objects = new ArrayList<>();
        ListTs.addAll(objects,iSqlDialectList);
        List<IPlugin> pluginList = accessConfig.getPluginList();
        ListTs.addAll(objects,pluginList);
        for (IPlugin iPlugin : objects) {
            String name = iPlugin.getName();
            if (StrUtil.isBlank(name)) {
                continue;
            }
            DataSource dataSource = iPlugin.getDataSource(access);
            if (dataSource != null) return dataSource;
        }
        return null;
    }

    // 插件初始化 这个时候只有 access 可以往 access 里面放参数
    public static void init(Access<?> access, AccessConfig accessConfig){
        ArrayList<IPlugin> objects = new ArrayList<>();
        ListTs.addAll(objects,iSqlDialectList);
        List<IPlugin> pluginList = accessConfig.getPluginList();
        ListTs.addAll(objects,pluginList);
        for (IPlugin iPlugin : objects) {
            String name = iPlugin.getName();
            if (StrUtil.isBlank(name)) {
                continue;
            }
            iPlugin.init(access);
        }
    }

    public static List<IPlugin> list(RuntimeContext<?> context) {
        List<IPlugin> pluginsRes = new ArrayList<>();
        AccessConfig accessConfig = context.getAccessUtils().getAccessConfig();
        List<IPlugin> pluginList = accessConfig.getPluginList();
        ListTs.addAll(pluginsRes,pluginList);
        for (IPlugin iSqlDialect : iSqlDialectList) {
            String name = iSqlDialect.getName();
            if (StrUtil.isBlank(name)) {
                continue;
            }
            pluginsRes.add(iSqlDialect);
        }
        return pluginsRes;
    }


    public static <T> void finish(RuntimeContext<T> context) {
        List<IPlugin> plugins = list(context);
        for (IPlugin plugin : plugins) {
            try {
                plugin.finish(context);
            } catch (Exception e) {
                log.error("finish error", e);
            }
        }

    }
}
