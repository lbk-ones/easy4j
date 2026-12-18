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
package io.github.lbkones.es;

import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.base.starter.env.AbstractEasy4jEnvironment;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;

import java.util.Properties;

/**
 * 为 Elasticsearch 模块提供启动属性，只转换连接参数，客户端由 Spring Boot 管理。
 */
public class EsEnv extends AbstractEasy4jEnvironment {
    public static final String NAME = "easy4j-module-elasticsearch";

    @Override
    public String getName() {
        return NAME;
    }

    /**
     * 将一个或多个 HTTP 节点及共享凭据交给 Spring Boot 的 Elasticsearch 客户端。
     * 未配置简写时不写入连接属性，保留原生配置和默认地址。
     *
     * @return 当前应用的 Elasticsearch 模块属性
     */
    @Override
    public Properties getProperties() {
        Properties properties = new Properties();
        properties.put("spring.data.elasticsearch.repositories.enabled", "false");
        ConnectionString connection = ConnectionString.parse(getEnvProperty(SysConstant.EASY4J_ELASTICSEARCH_URL));
        setProperties(properties, "spring.elasticsearch.uris", connection.url());
        setProperties(properties, "spring.elasticsearch.username", connection.username());
        setProperties(properties, "spring.elasticsearch.password", connection.password());
        return properties;
    }

    @Override
    public void handlerEnvironMent(ConfigurableEnvironment environment, SpringApplication application) {

    }
}
