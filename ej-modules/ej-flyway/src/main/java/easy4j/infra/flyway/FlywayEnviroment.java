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
package easy4j.infra.flyway;

import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.pure.system.SystemUtil;
import easy4j.infra.base.starter.env.AbstractEasy4jEnvironment;
import easy4j.infra.base.starter.env.Easy4j;
import easy4j.infra.common.enums.DbType;
import easy4j.infra.common.exception.EasyException;
import easy4j.infra.common.utils.SqlType;
import io.github.lbkones.pure.system.SysConstant;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.util.ClassUtils;

import java.util.Properties;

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

        String dbType1 = getDbType();

        properties.setProperty(FlywayConstant.FLYWAY_LOCATION, "classpath:db/migration/" + dbType1);

//        properties.setProperty("spring.flyway.schemas", "public");
        properties.setProperty(FlywayConstant.FLYWAY_TABLE, "sys_flyway_schema_history");

        // 不允许无序执行
        properties.setProperty(FlywayConstant.FLYWAY_OUT_OF_ORDER, "true");

        // 禁用 flyway clean 命令
        properties.setProperty(FlywayConstant.FLYWAY_CLEAN_DISABLED, "true");
        // 自动创建基线
        properties.setProperty(FlywayConstant.FLYWAY_BASELINE_ON_MIGRATE, "true");
        // 从0开始
        properties.setProperty(FlywayConstant.FLYWAY_BASELINE_VERSION, "0");
        // 跳过检查
        properties.setProperty(FlywayConstant.FLYWAY_VALIDATE_ON_MIGRATE, "false");


        boolean enable = Easy4j.getProperty(SysConstant.EASY4J_FLYWAY_ENABLE, boolean.class);

        if (SystemUtil.getOsInfo().isLinux() || enable) {
            properties.setProperty(SysConstant.EASY4J_FLYWAY_ENABLE, "true");
            properties.setProperty(FlywayConstant.FLYWAY_ENABLED, "true");
        }
        ConnectionString connection = getDbConnection();
        String url = connection.url();
        String dataTypeByUrl = SqlType.getDataTypeByUrl(url);
        DbType dbType = DbType.getDbType(dataTypeByUrl);
        String db = dbType.getDb();
        if ("other".equals(db)) {
            throw new EasyException("the db  " + url + "  is not support!");
        }
        String driverClassName = SqlType.getDriverClassName(db);
        properties.setProperty(FlywayConstant.FLYWAY_URL, url);
        properties.setProperty(FlywayConstant.FLYWAY_DRIVER_CLASS_NAME, driverClassName);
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
