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
package easy4j.infra.dbaccess.orm;

import io.github.lbkones.pure.core.LogUtil;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.StrUtil;
import easy4j.infra.dbaccess.orm.plugin.IPlugin;
import easy4j.infra.dbaccess.orm.plugin.Plugins;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

@Component
public class PluginLoader {

    static List<IPlugin> pluginsList = new ArrayList<>();

    @Autowired
    public void setPluginsList(ObjectProvider<IPlugin> pluginProvider) {
        PluginLoader.pluginsList = pluginProvider.orderedStream().collect(Collectors.toList());
    }


    public static void loader(List<String> plugins, AccessConfig accessConfig) {
        if (plugins != null) {
            List<IPlugin> staticAll = Plugins.staticAll;
            List<IPlugin> finalAll = new ArrayList<>();
            ListTs.addAll(finalAll, staticAll);
            if (ListTs.isNotEmpty(pluginsList)) {
                ListTs.addAll(finalAll, pluginsList);
            }
            for (IPlugin iPlugin : finalAll) {
                String name = iPlugin.getName();
                if (StrUtil.isBlank(name)) continue;
                if (plugins.stream().anyMatch(e -> StrUtil.equals(e, name))) {
                    System.out.println(LogUtil.compact("load db access orm plugin " + name));
                    accessConfig.addPlugin(iPlugin);
                }
            }
        }
    }

}
