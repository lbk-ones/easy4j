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
package easy4j.module.jpa;

import io.github.lbkones.pure.text.StrUtil;
import easy4j.infra.base.starter.env.AbstractEasy4jEnvironment;
import easy4j.infra.base.starter.env.Easy4j;
import io.github.lbkones.pure.system.SysConstant;
import org.hibernate.boot.model.naming.PhysicalNamingStrategyStandardImpl;
import org.hibernate.community.dialect.DerbyDialect;
import org.hibernate.dialect.*;
import org.springframework.boot.SpringApplication;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.orm.jpa.hibernate.SpringSessionContext;
import org.springframework.orm.jpa.vendor.Database;

import java.util.HashMap;
import java.util.Map;
import java.util.Properties;

/**
 * 在应用启动时按主库类型提供 JPA 和 Hibernate 默认属性。
 * 方言表在类初始化时建立，后续仅读取，Derby 由 Hibernate 社区方言模块提供。
 */
@Order(value = 17)
public class JpaEnvironment extends AbstractEasy4jEnvironment {
    private static final Map<Database, String> DIALECT_MAP = new HashMap<>();

    static {
        DIALECT_MAP.put(Database.DB2, DB2Dialect.class.getName());
        DIALECT_MAP.put(Database.DERBY, DerbyDialect.class.getName());
        DIALECT_MAP.put(Database.H2, H2Dialect.class.getName());
        DIALECT_MAP.put(Database.HSQL, HSQLDialect.class.getName());
        //DIALECT_MAP.put(Database.INFORMIX, InformixDialect.class.getName());
        DIALECT_MAP.put(Database.MYSQL, MySQLDialect.class.getName());
        DIALECT_MAP.put(Database.ORACLE, OracleDialect.class.getName());
        DIALECT_MAP.put(Database.POSTGRESQL, PostgreSQLDialect.class.getName());
        DIALECT_MAP.put(Database.SQL_SERVER, SQLServerDialect.class.getName());
        DIALECT_MAP.put(Database.SYBASE, SybaseDialect.class.getName());
    }


    public static final String PROPERTIES_NAME = "easy4j-module-jpa";

    @Override
    public String getName() {
        return PROPERTIES_NAME;
    }

    /**
     * 按主库方言提供 JPA 默认值。全局关闭自动建表时同步关闭两种 Hibernate 建表配置。
     *
     * @return 供 Spring Boot 绑定的默认属性
     */
    @Override
    public Properties getProperties() {
        String dbType = getDbType();
        Database[] values = Database.values();
        String currDataBase = "";
        Database currDataBaseEnum = null;
        for (Database value : values) {
            String name = value.name();
            String replace = name.replace("_", "").toUpperCase();
            String upperCase = dbType.toUpperCase();
            if (StrUtil.equals(replace, upperCase)) {
                currDataBase = name;
                currDataBaseEnum = value;
                break;
            }
        }
        if (StrUtil.isBlank(currDataBase)) {
            System.err.println(dbType + "当前数据库不支持");
            System.exit(1);
            return null;
        }
        Properties properties = new Properties();
        properties.setProperty(SysConstant.SPRING_JPA_DATABASE, currDataBase);
        properties.setProperty(SysConstant.SPRING_JPA_SHOW_SQL, "true");
        properties.setProperty(SysConstant.SPRING_JPA_PROPERTIES_HIBERNATE_FORMAT_SQL, "false");
        properties.setProperty(SysConstant.SPRING_JPA_PROPERTIES_HIBERNATE_USE_SQL_COMMENTS, "true");
        properties.setProperty(SysConstant.SPRING_JPA_HIBERNATE_NAMING_PHYSICAL_STRATEGY, PhysicalNamingStrategyStandardImpl.class.getName());
        properties.setProperty(SysConstant.SPRING_JPA_PROPERTIES_HIBERNATE_JDBC_BATCH_SIZE, "200");
        String s = DIALECT_MAP.get(currDataBaseEnum);
        properties.setProperty(SysConstant.SPRING_JPA_PROPERTIES_HIBERNATE_DIALECT, s);
        properties.setProperty(SysConstant.SPRING_JPA_DATABASE_PLATFORM, s);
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

    @Override
    public void handlerEnvironMent(ConfigurableEnvironment environment, SpringApplication application) {

    }
}
