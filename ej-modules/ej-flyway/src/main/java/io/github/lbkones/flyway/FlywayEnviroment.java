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
package io.github.lbkones.flyway;

import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.pure.system.SystemUtil;
import io.github.lbkones.base.starter.env.AbstractEasy4jEnvironment;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.pure.jdbc.SqlType;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.system.SysConstant;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.util.ClassUtils;

import java.util.Properties;

/**
 * 在主库连接确定后准备 Flyway 启动参数，迁移目录按产品选择，驱动按实际连接协议选择。
 * 本阶段只读取环境，不打开连接或执行迁移。
 */
public class FlywayEnviroment extends AbstractEasy4jEnvironment {

    public static final String FLYWAY_ENV_NAME = "easy4j-module-flyway";

    @Override
    public String getName() {
        return FLYWAY_ENV_NAME;
    }

    /**
     * 无数据源 Starter 保留迁移模块的 API，但运行环境没有 Spring JDBC。
     * 在读取主库地址和推断驱动之前跳过处理，避免 Linux 默认启用迁移。
     *
     * @return 当前类路径缺少 Spring JDBC 时返回真
     */
    @Override
    public boolean isSkip() {
        return !ClassUtils.isPresent("org.springframework.jdbc.core.JdbcOperations", getClass().getClassLoader());
    }

    /**
     * 复用主库的有效连接参数初始化迁移配置，未设置凭据时交给驱动处理。
     *
     * @return 当前环境的 Flyway 配置
     * @throws EasyException 主库类型不受支持
     */
    @Override
    public Properties getProperties() {
        Properties properties = new Properties();

        ConnectionString connection = getDbConnection();
        SqlType database = SqlType.resolve(connection.url());
        if (database.dbType() == DbType.OTHER) {
            throw new EasyException("无法识别 Flyway 主库类型，请检查 " + SysConstant.DB_URL_STR_NEW
                    + " 或 " + SysConstant.DB_URL_STR);
        }
        /*
         * 同一产品的不同 JDBC 协议可以共用迁移脚本，驱动则必须与连接地址匹配。
         * 优先沿用应用明确指定的主库驱动，避免丢失包装驱动或厂商特定的驱动。
         */
        String driver = StrUtil.blankToDefault(getProperty(SysConstant.DB_URL_DRIVER_CLASS_NAME),
                database.driverClassName());
        properties.setProperty(FlywayConstant.FLYWAY_URL, connection.url());
        properties.setProperty(FlywayConstant.FLYWAY_DRIVER_CLASS_NAME, driver);
        properties.setProperty(FlywayConstant.FLYWAY_LOCATION,
                "classpath:db/migration/" + database.dbType().getDb());
        properties.setProperty(FlywayConstant.FLYWAY_TABLE, "sys_flyway_schema_history");

        /*
         * 保留已有迁移基线和顺序约束，禁止清库。
         */
        properties.setProperty(FlywayConstant.FLYWAY_OUT_OF_ORDER, "true");
        properties.setProperty(FlywayConstant.FLYWAY_CLEAN_DISABLED, "true");
        properties.setProperty(FlywayConstant.FLYWAY_BASELINE_ON_MIGRATE, "true");
        properties.setProperty(FlywayConstant.FLYWAY_BASELINE_VERSION, "0");
        properties.setProperty(FlywayConstant.FLYWAY_VALIDATE_ON_MIGRATE, "false");

        boolean enable = Easy4j.getProperty(SysConstant.EASY4J_FLYWAY_ENABLE, boolean.class);

        if (SystemUtil.getOsInfo().isLinux() || enable) {
            properties.setProperty(SysConstant.EASY4J_FLYWAY_ENABLE, "true");
            properties.setProperty(FlywayConstant.FLYWAY_ENABLED, "true");
        }
        setProperties(properties, FlywayConstant.FLYWAY_USER, connection.username());
        if (connection.password() != null) {
            properties.setProperty(FlywayConstant.FLYWAY_PASSWORD, connection.password());
        }

        return properties;
    }

    @Override
    public void handlerEnvironMent(ConfigurableEnvironment environment, SpringApplication application) {

    }
}
