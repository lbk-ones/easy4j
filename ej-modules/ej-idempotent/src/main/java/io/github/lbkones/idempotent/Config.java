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
package io.github.lbkones.idempotent;

import io.github.lbkones.context.api.idempotent.Easy4jIdempotentKeyGenerator;
import io.github.lbkones.context.api.idempotent.Easy4jIdempotentStorage;
import io.github.lbkones.idempotent.rules.*;
import org.springframework.boot.autoconfigure.AutoConfigureAfter;
import org.springframework.boot.autoconfigure.condition.AnyNestedCondition;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

/**
 * 数据源或 Redis 幂等存储就绪后装配键生成器和工厂。
 * 只有 Redis 的应用也可以使用请求幂等，无需为此提供 JDBC 数据源。
 *
 * @author bokun.li
 * @date 2025-05
 */
@Configuration
@AutoConfigureAfter(value = DataSourceAutoConfiguration.class, name = "io.github.lbkones.redis.Config")
@Conditional(Config.StorageAvailable.class)
public class Config {
    /**
     * 按已注册的存储依赖判断能否装配，避免仅凭配置推断 Redis 组件是否存在。
     */
    static class StorageAvailable extends AnyNestedCondition {
        /**
         * 等待数据源和 Redis 自动配置完成 Bean 定义注册后再检查。
         */
        StorageAvailable() {
            super(ConfigurationPhase.REGISTER_BEAN);
        }

        /**
         * 数据源可供本模块创建数据库存储。
         */
        @ConditionalOnBean(DataSource.class)
        static class Database {
        }

        /**
         * Redis 模块或应用已经按幂等工厂的命名约定提供了存储。
         */
        @ConditionalOnBean(name = "redisIdempotentStorage")
        static class Redis {
        }
    }

    @Bean
    public IdempotentToolFactory idempotentToolFactory() {
        return new IdempotentToolFactory();
    }


    @Bean("headerKeyGenerator")
    public Easy4jIdempotentKeyGenerator takeKeyGenerator() {
        return new HeaderEasy4jIdempotentKeyGenerator();
    }

    @Bean("queryKeyGenerator")
    public Easy4jIdempotentKeyGenerator queryKeyGenerator() {
        return new QueryEasy4jIdempotentKeyGenerator();
    }

    @Bean("formKeyGenerator")
    public Easy4jIdempotentKeyGenerator formKeyGenerator() {
        return new FormEasy4jIdempotentKeyGenerator();
    }

    @Bean("tokenKeyGenerator")
    public Easy4jIdempotentKeyGenerator tokenKeyGenerator() {
        return new TokenEasy4jIdempotentKeyGenerator();
    }

    /**
     * 仅向有数据源的应用提供数据库幂等存储。
     *
     * @return 由容器管理的数据库幂等存储
     */
    @Bean("dbIdempotentStorage")
    @ConditionalOnBean(DataSource.class)
    public Easy4jIdempotentStorage dbIdempotentStorage() {
        return new DbEasy4jIdempotentStorage();
    }


}
