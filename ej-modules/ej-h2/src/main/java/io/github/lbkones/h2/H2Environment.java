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
package io.github.lbkones.h2;


import io.github.lbkones.pure.core.Desc;
import io.github.lbkones.base.properties.EjSysProperties;
import io.github.lbkones.base.resolve.DataSourceUrlResolve;
import io.github.lbkones.base.starter.env.AbstractEasy4jEnvironment;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.pure.jdbc.SqlType;
import io.github.lbkones.pure.system.SysConstant;
import org.springframework.boot.SpringApplication;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.ConfigurableEnvironment;

import java.util.Properties;

/**
 * 在应用未配置其他数据库且启用 H2 时提供数据源与控制台参数。
 * 仅在启动阶段设置连接属性，驱动和连接生命周期由应用管理。
 *
 * @author bokun.li
 * @date 2025-05
 */
@Order(value = 14)
public class H2Environment extends AbstractEasy4jEnvironment {

    public static final String H2_SERVER_NAME = "easy4j-module-h2";

    @Override
    public String getName() {
        return H2_SERVER_NAME;
    }

    /**
     * 读取显式启用的 H2 连接简写，已有主库时保留原配置。
     *
     * @return H2 数据源和控制台参数，无需注入时返回 null
     */
    @Desc("jdbc:h2:file:/path/to/your/h2db;DB_CLOSE_ON_EXIT=false 写入文件")
    @Override
    public Properties getProperties() {
        String dbType = getDbType();
        if ("other".equals(dbType)) {
            Properties properties = new Properties();
            EjSysProperties ejSysProperties = Easy4j.getEjSysProperties();
            boolean enableH2 = ejSysProperties.isH2Enable();
            if (enableH2) {
                /*
                 * 通过框架的数据库映射取得驱动名，使用 H2 的应用自行引入驱动。
                 */
                String name = SqlType.getDriverClassName(DbType.H2.getDb());
                String h2Url = ejSysProperties.getH2Url();

                properties.setProperty(SysConstant.DB_URL_DRIVER_CLASS_NAME, name);
                properties.setProperty(SysConstant.SPRING_H2_CONSOLE_ENABLED, "true");
                properties.setProperty(SysConstant.SPRING_H2_CONSOLE_PATH, "/h2-console");
                DataSourceUrlResolve dataSourceUrlResolve = new DataSourceUrlResolve();
                properties.setProperty(SysConstant.DB_USER_NAME, ejSysProperties.getH2ConsoleUsername());
                properties.setProperty(SysConstant.DB_USER_PASSWORD, ejSysProperties.getH2ConsolePassword());
                dataSourceUrlResolve.handler(properties, h2Url);

                return properties;
            }
        }
        return null;
    }

    @Override
    public void handlerEnvironMent(ConfigurableEnvironment environment, SpringApplication application) {

    }
}
