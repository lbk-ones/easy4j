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
package easy4j.infra.dbaccess;

import easy4j.infra.common.utils.SysLog;
import easy4j.infra.base.starter.env.Easy4j;
import easy4j.infra.context.AutoRegisterContext;
import easy4j.infra.context.Easy4jContext;
import easy4j.infra.dbaccess.orm.*;
import easy4j.infra.dbaccess.orm.plugin.IPlugin;
import easy4j.infra.dbaccess.orm.plugin.Plugins;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.core.env.Environment;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import jakarta.annotation.Resource;

import javax.sql.DataSource;
import java.util.ArrayList;
import java.util.List;

@Configuration
public class Config implements AutoRegisterContext {


    private final DataSource dataSource;

    private final SpringOrmProperties ormProperties;

    @Autowired
    public Config(DataSource dataSource, SpringOrmProperties ormProperties) {
        this.dataSource = dataSource;
        this.ormProperties = ormProperties;
    }

    /**
     * 保留原有 ORM 配置 Bean，使用当前应用的统一属性模型。
     *
     * @param environment 当前应用环境
     * @return 可注入的 ORM 配置
     */
    @Bean(name = SpringOrmProperties.ORM_PREFIX + "-easy4j.infra.dbaccess.orm.SpringOrmProperties")
    public static SpringOrmProperties springOrmProperties(Environment environment) {
        return new SpringOrmProperties(Easy4j.getEjSysPropertiesFromEnv(environment).getOrm());
    }


    @Bean
    @ConditionalOnMissingBean
    PluginLoader pluginLoader() {
        return new PluginLoader();
    }

    @Bean
    @ConditionalOnMissingBean
    public IDBAccess idbAccess() {
        // 默认加入当前事务，且打印全部sql
        AccessConfig accessConfig = new AccessConfig()
                .setDataSource(dataSource)
                .setInTransaction(true)
                .setPrintSqlIs(true)
                .setOnlyPrintSlowSql(false);

        List<String> plugins = ormProperties.getPlugins();
        PluginLoader.loader(plugins, accessConfig);
        return OrmFactory.get(accessConfig, ormProperties, true);
    }


    @Override
    public void registerToContext(Easy4jContext easy4jContext) {
        easy4jContext.register(idbAccess());
    }
}
