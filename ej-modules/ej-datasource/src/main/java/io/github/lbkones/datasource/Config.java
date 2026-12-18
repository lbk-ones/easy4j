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
package io.github.lbkones.datasource;

import io.github.lbkones.datasource.dynamic.DsExecutor;
import io.github.lbkones.pure.system.SysConstant;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 注册各类连接池共用的事务执行器，并按开关装配 Druid 专用的日志过滤器。
 * 主库的创建和关闭由相应的连接池自动配置负责。
 *
 * @author bokun.li
 * @date 2025-05
 */
@Configuration
public class Config {

    /**
     * 仅在启用 Druid 且应用显式开启日志过滤时注册，允许应用提供自己的实现。
     *
     * @return 由 Spring 绑定日志属性的过滤器
     */
    @Bean
    @ConfigurationProperties("spring.datasource.druid.filter.log4j3")
    @ConditionalOnProperty(prefix = SysConstant.PARAM_PREFIX, name = "druid-enable",
            havingValue = "true", matchIfMissing = true)
    @ConditionalOnProperty(
            prefix = "spring.datasource.druid.filter.log4j3",
            name = {"enabled"}
    )
    @ConditionalOnMissingBean
    public Log4j3Filter log4j3Filter() {
        return new Log4j3Filter();
    }

    /**
     * 提供独立事务回调入口，路由切换后可用新事务取得当前数据源的连接。
     *
     * @return 由容器管理的事务执行器
     */
    @Bean
    public DsExecutor dsExecutor() {
        return new DsExecutor();
    }

}
