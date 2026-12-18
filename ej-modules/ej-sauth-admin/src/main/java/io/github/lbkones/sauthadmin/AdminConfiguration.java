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
package io.github.lbkones.sauthadmin;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.context.Easy4jContext;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.sauth.config.Config;
import io.github.lbkones.sauth.encryption.IPwdEncryptionService;
import io.github.lbkones.sauth.rbac.RbacService;
import io.github.lbkones.sauth.session.DbSessionStrategy;
import io.github.lbkones.sauth.session.SessionStrategy;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;

/**
 * 在内置授权服务和控制台同时启用时装配管理能力。页面和接口均由控制台 Servlet 提供。
 */
@AutoConfiguration(after = Config.class)
@ConditionalOnBean(RbacService.class)
@ConditionalOnProperty(name = "easy4j.console.enabled", havingValue = "true")
public class AdminConfiguration {
    /**
     * 管理操作固定使用同一数据源和本地事务，避免多数据源环境将审计和变更分开提交。
     *
     * @param source 本地授权数据源
     * @param passwords 应用选择的密码算法
     * @param sessions 当前会话策略
     * @param context 当前应用上下文，图标上传时按需查找存储实现
     * @return 管理服务
     */
    @Bean
    @ConditionalOnProperty(name = "easy4j.sauth.user-impl-type", havingValue = "default", matchIfMissing = true)
    public AccessManagement accessManagement(DataSource source, IPwdEncryptionService passwords,
                                             SessionStrategy sessions, Easy4jContext context) {
        var orm = OrmFactory.getInternal(source, config -> config.setInTransaction(true).setPrintSqlIs(false));
        var tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        var settings = Easy4j.getEjSysProperties();
        return new AccessManagement(orm, tx, passwords, sessions instanceof DbSessionStrategy,
                "default".equals(settings.getSauth().getUserImplType()), context);
    }
}
