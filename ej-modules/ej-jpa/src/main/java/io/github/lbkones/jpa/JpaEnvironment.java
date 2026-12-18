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
package io.github.lbkones.jpa;

import io.github.lbkones.base.starter.env.AbstractEasy4jEnvironment;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.system.SysConstant;
import org.hibernate.boot.model.naming.PhysicalNamingStrategyStandardImpl;
import org.springframework.boot.SpringApplication;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.orm.jpa.hibernate.SpringSessionContext;

import java.util.Properties;

/**
 * 在应用启动时提供 JPA 的事务、命名和建表默认值。
 * 方言由 Hibernate 根据 JDBC 元数据选择，使用自定义方言的应用可自行指定。
 */
@Order(value = 17)
public class JpaEnvironment extends AbstractEasy4jEnvironment {
    public static final String PROPERTIES_NAME = "easy4j-module-jpa";

    /**
     * 返回当前模块注册到启动环境的属性源名称。
     *
     * @return JPA 模块的属性源名称
     */
    @Override
    public String getName() {
        return PROPERTIES_NAME;
    }

    /**
     * 生成当前应用的 JPA 默认值。全局关闭自动建表时同步关闭两种 Hibernate 建表配置。
     *
     * @return 供 Spring Boot 绑定的默认属性
     */
    @Override
    public Properties getProperties() {
        /*
         * 在属性处理阶段推断数据库会覆盖 Hibernate 对实际驱动和版本的识别，
         * 也会阻止自定义数据源启动。此处只提供与数据库种类无关的默认值。
         */
        Properties properties = new Properties();
        properties.setProperty(SysConstant.SPRING_JPA_SHOW_SQL, "true");
        properties.setProperty(SysConstant.SPRING_JPA_PROPERTIES_HIBERNATE_FORMAT_SQL, "false");
        properties.setProperty(SysConstant.SPRING_JPA_PROPERTIES_HIBERNATE_USE_SQL_COMMENTS, "true");
        properties.setProperty(SysConstant.SPRING_JPA_HIBERNATE_NAMING_PHYSICAL_STRATEGY,
                PhysicalNamingStrategyStandardImpl.class.getName());
        properties.setProperty(SysConstant.SPRING_JPA_PROPERTIES_HIBERNATE_JDBC_BATCH_SIZE, "200");
        /*
         * Spring 7 将会话上下文移到 JPA 包下，仍由 Spring 事务管理当前会话。
         */
        properties.setProperty(SysConstant.SPRING_JPA_PROPERTIES_HIBERNATE_CURRENT_SESSION_CONTEXT_CLASS,
                SpringSessionContext.class.getName());
        /*
         * Hibernate 原生属性和 Spring Boot 的快捷配置都可能触发结构更新，必须保持一致。
         */
        boolean generateDdl = !Easy4j.isDbAutoDdlDisabled(configEnvironment);
        String strategy = generateDdl ? "update" : "none";
        properties.setProperty(SysConstant.SPRING_JPA_PROPERTIES_HIBERNATE_HBM2DDL_AUTO, strategy);
        properties.setProperty(SysConstant.SPRING_JPA_GENERATE_DDL, Boolean.toString(generateDdl));
        properties.setProperty(SysConstant.SPRING_JPA_HIBERNATE_DDL_AUTO, strategy);
        return properties;
    }

    /**
     * 启动环境由父类应用默认属性，本模块无需额外修改。
     *
     * @param environment 当前应用环境
     * @param application 启动中的应用
     */
    @Override
    public void handlerEnvironMent(ConfigurableEnvironment environment, SpringApplication application) {

    }
}
