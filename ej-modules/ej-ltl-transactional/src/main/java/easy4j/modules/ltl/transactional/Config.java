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
package easy4j.modules.ltl.transactional;

import easy4j.infra.base.properties.EjSysProperties;
import easy4j.modules.ltl.transactional.component.LocalMessageDispatcher;
import easy4j.modules.ltl.transactional.component.LtlTransactionService;
import easy4j.infra.base.starter.env.Easy4j;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

import javax.sql.DataSource;
import java.util.List;

/**
 * 在业务数据源装配后启用本地消息模块。业务和发件共用应用选择的主数据源。
 */
@AutoConfiguration(after = DataSourceAutoConfiguration.class)
@ConditionalOnProperty(name = Config.EASY4J_LTL_ENABLE, havingValue = "true")
@EnableConfigurationProperties(EjSysProperties.class)
public class Config {
    /**
     * 本地消息模块启用键。
     */
    public static final String EASY4J_LTL_ENABLE = "easy4j.ltl.enable";

    /**
     * 创建事务内发件服务，并兼容全局禁止自动 DDL 的开关。
     *
     * @param dataSource 应用选定的业务数据源
     * @param configuration Easy4j 统一配置
     * @param environment 提供已有的全局 DDL 禁用项
     * @return 事务内发件及消息查询服务
     */
    @Bean
    public LtlTransactionService ltlTransactionService(DataSource dataSource, EjSysProperties configuration,
                                                       Environment environment) {
        boolean globalDdlDisabled = Easy4j.isDbAutoDdlDisabled(environment);
        var settings = configuration.getLtl();
        return new LtlTransactionService(dataSource, settings, settings.isInitializeSchema() && !globalDdlDisabled);
    }

    /**
     * 装配本地投递器及应用显式提供的主题处理器。
     *
     * @param service 已初始化的消息服务
     * @param configuration Easy4j 统一配置
     * @param handlers 当前应用的处理器列表，可以为空
     * @return 由容器管理生命周期的投递器
     */
    @Bean
    public LocalMessageDispatcher localMessageDispatcher(LtlTransactionService service, EjSysProperties configuration,
                                                         List<LocalMessageHandler> handlers) {
        return new LocalMessageDispatcher(service, configuration.getLtl(), handlers,
                configuration.getDisabled().getDb().isAutoddl());
    }
}
