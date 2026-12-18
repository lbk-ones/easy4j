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
package io.github.lbkones.dbaccess;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.context.AutoRegisterContext;
import io.github.lbkones.context.Easy4jContext;
import io.github.lbkones.dbaccess.orm.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcOperations;


import javax.sql.DataSource;
import java.util.List;

/**
 * 为当前 Spring 容器创建并导出 ORM，插件和租户提供者与当前应用隔离。
 * 数据源由容器或应用管理，注册到框架上下文时复用已存在的访问对象。
 * 无数据源 Starter 只提供访问接口，缺少 Spring JDBC 时跳过 ORM 装配。
 */
@Configuration
@ConditionalOnClass(JdbcOperations.class)
public class Config implements AutoRegisterContext {


    private final DataSource dataSource;

    private final SpringOrmProperties ormProperties;

    @Autowired
    private PluginLoader loader;

    @Autowired
    private ObjectProvider<IDBAccess> database;

    /**
     * 保存默认数据源和统一绑定的 ORM 属性。
     *
     * @param dataSource 应用默认数据源
     * @param ormProperties 当前应用的 ORM 配置
     */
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
    @Bean(name = SpringOrmProperties.ORM_PREFIX + "-io.github.lbkones.dbaccess.orm.SpringOrmProperties")
    public static SpringOrmProperties springOrmProperties(Environment environment) {
        return new SpringOrmProperties(Easy4j.getEjSysPropertiesFromEnv(environment).getOrm());
    }


    /**
     * 提前注册插件加载器，避免配置类创建期间发生循环引用。
     *
     * @return 可被应用自定义实现替代的加载器
     */
    @Bean
    @ConditionalOnMissingBean
    static PluginLoader pluginLoader() {
        return new PluginLoader();
    }

    /**
     * 为当前应用创建默认 ORM，使用同一容器解析的插件与租户提供者。
     *
     * @return 与业务主库共享事务的访问入口
     */
    @Bean
    @ConditionalOnMissingBean
    public IDBAccess idbAccess() {
        AccessConfig accessConfig = new AccessConfig()
                .setDataSource(dataSource)
                .setInTransaction(true)
                .setPrintSqlIs(true)
                .setOnlyPrintSlowSql(false);

        List<String> plugins = ormProperties.getPlugins();
        loader.configure(plugins, accessConfig);
        return OrmFactory.get(accessConfig, ormProperties, true);
    }


    /**
     * 同步容器实际选中的访问对象，包含应用自定义的主实现。
     *
     * @param easy4jContext 本应用的框架上下文
     */
    @Override
    public void registerToContext(Easy4jContext easy4jContext) {
        easy4jContext.register(database.getObject());
    }
}
