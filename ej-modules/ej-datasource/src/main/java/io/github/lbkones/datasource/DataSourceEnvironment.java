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

import com.alibaba.druid.pool.DruidDataSource;
import com.alibaba.druid.util.JdbcUtils;
import io.github.lbkones.base.diagnostics.StartupFailure;
import io.github.lbkones.base.properties.EjSysProperties;
import io.github.lbkones.base.resolve.DataSourceUrlResolve;
import io.github.lbkones.base.starter.env.AbstractEasy4jEnvironment;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.base.starter.env.EnvironmentRefreshPolicy;
import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.jdbc.SqlType;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.text.StrUtil;
import org.springframework.boot.SpringApplication;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;
import org.springframework.core.io.support.ResourcePropertySource;

import javax.sql.DataSource;
import java.io.IOException;
import java.util.Properties;

/**
 * 在 H2 补齐连接信息后，为当前应用选择主库连接池并展开 Easy4j 连接简写。
 * 这里只准备启动属性，主库由 Druid 或 Spring Boot 的自动配置创建并管理生命周期。
 * 主库配置诊断只引用配置键，避免在启动报告中暴露连接地址或凭据。
 *
 * @author bokun.li
 * @date 2023/11/20
 */
@Order(16)
public class DataSourceEnvironment extends AbstractEasy4jEnvironment {

    /**
     * 保留原有公开常量表示默认连接池，实际类型以当前应用的配置为准。
     */
    public static final Class<? extends DataSource> DATA_SOURCE_CLASS = DruidDataSource.class;

    public static final String DS_NAME = "easy4j-module-datasource";
    private static final String DEFAULT_CONFIG_FILE = DS_NAME + ".properties";
    private static final String HIKARI_CONFIG_FILE = DS_NAME + "-hikari.properties";
    private static final String PRIMARY_URL_KEYS = SysConstant.DB_URL_STR + " 或 " + SysConstant.DB_URL_STR_NEW;

    /**
     * 返回数据源模块的属性源名称，按选中的连接池自行加载对应的默认配置。
     *
     * @return 注册到当前环境的属性源名称
     */
    @Override
    public String getName() {
        return DS_NAME;
    }

    /**
     * 根据启动开关选择主库类型，保留原生 Spring 地址、驱动和凭据的覆盖顺序。
     * HikariCP 模式允许使用框架尚未收录的协议，由应用显式提供驱动或由 Spring Boot 推断。
     *
     * @return 当前连接池的默认属性，显式空密码按原值保留
     * @throws StartupFailure.InvalidArgument 缺少主库地址或 Druid 模式无法识别数据库及其方言
     * @throws IllegalArgumentException 主库连接简写无效
     * @throws IllegalStateException 无法读取 Druid 默认配置
     */
    @Override
    public Properties getProperties() {
        EjSysProperties settings = getEnvEjSysProperties();
        String url = getDbUrl();
        /*
         * H2 已有机会补齐主库地址。两种连接池都需要地址，不能仅凭驱动类启动。
         */
        if (StrUtil.isBlank(url)) {
            throw new StartupFailure.InvalidArgument(
                    "未配置数据源。主库地址 " + SysConstant.DB_URL_STR + " 和 " + SysConstant.DB_URL_STR_NEW + " 均为空。",
                    "请通过 " + SysConstant.DB_URL_STR + " 设置 JDBC 地址，或通过 "
                            + SysConstant.DB_URL_STR_NEW + " 设置连接简写。"
                            + "本地使用 H2 时，可引入 ej-h2 并开启 " + SysConstant.H2_ENABLE + "。");
        }

        SqlType database = SqlType.resolve(url);
        Properties properties = new Properties();
        setProperties(properties, SysConstant.DB_URL_DRIVER_CLASS_NAME, database.driverClassName());
        if (settings.isDruidEnable()) {
            configureDruid(properties, url, database);
        } else {
            properties.put("spring.datasource.hikari.thread-factory",
                    Easy4jThreads.threadFactory("easy4j-hikari-main-", true));
        }
        if (StrUtil.isNotBlank(settings.getDataSourceUrl())) {
            new DataSourceUrlResolve().handler(properties, settings.getDataSourceUrl());
        }
        return properties;
    }

    /**
     * 加载 Druid 专用的连接池、监控和防火墙默认值，按主库方言补齐校验语句。
     *
     * @param properties 接收默认配置的当前应用属性，不能为空
     * @param url 去掉简写凭据的主库地址，用于确定 Druid 过滤器所需的方言名称
     * @param database 根据原始连接协议解析的产品、驱动和校验语句
     * @throws StartupFailure.InvalidArgument Easy4j 无法识别主库协议或 Druid 不支持该地址的方言
     * @throws IllegalStateException 无法读取模块内的默认配置文件
     */
    private void configureDruid(Properties properties, String url, SqlType database) {
        if (database.dbType() == DbType.OTHER) {
            throw new StartupFailure.InvalidArgument(
                    "无法识别数据库类型。主库地址未匹配到 Easy4j 支持的 JDBC 协议。",
                    "请核对 " + PRIMARY_URL_KEYS + " 中的 JDBC 协议。使用自定义协议时，请引入对应驱动，"
                            + "设置 " + SysConstant.DB_URL_DRIVER_CLASS_NAME + "，关闭 easy4j.druid-enable"
                            + " 并重启应用以使用 HikariCP。");
        }
        /*
         * Druid 的过滤器有自己的方言名，例如 openGauss 对应 gaussdb。
         * 此处仅适配过滤器，连接驱动和校验语句继续使用同一次 SqlType 解析的结果。
         */
        String driver = StrUtil.blankToDefault(getProperty(SysConstant.DB_URL_DRIVER_CLASS_NAME),
                database.driverClassName());
        String dialect = JdbcUtils.getDbType(url, driver);
        if (dialect == null) {
            throw new StartupFailure.InvalidArgument(
                    "Druid 无法识别数据库方言，主库统计和防火墙过滤器缺少方言信息。",
                    "请检查 " + PRIMARY_URL_KEYS + " 是否使用 Druid 支持的 JDBC 协议。"
                            + "若无需 Druid 过滤器，可关闭 easy4j.druid-enable 并重启应用以使用 HikariCP。");
        }
        ClassPathResource resource = new ClassPathResource(DEFAULT_CONFIG_FILE, getClass().getClassLoader());
        try {
            PropertiesLoaderUtils.fillProperties(properties, resource);
        } catch (IOException e) {
            throw new IllegalStateException("无法读取 " + DEFAULT_CONFIG_FILE, e);
        }

        properties.setProperty(SysConstant.DB_DATASOURCE_TYPE, DATA_SOURCE_CLASS.getName());
        properties.setProperty("spring.datasource.druid.aop-patterns", Easy4j.mainClassPath + SysConstant.DOT + "dao.*");
        properties.setProperty("spring.datasource.druid.driver-class-name", driver);
        properties.setProperty("spring.datasource.druid.filter.stat.db-type", dialect);
        properties.setProperty("spring.datasource.druid.filter.wall.db-type", dialect);
        properties.setProperty("spring.datasource.druid.filter.wall.config.select-all-column-allow", "true");
        properties.setProperty("spring.datasource.druid.validationQuery", database.validationQuery());
    }

    /**
     * 关闭 Druid 时强制使用 HikariCP，同时清空过滤器和 AOP 规则并关闭统计与监控。
     * 启用时仅在应用启动且显式选择 log4j3 后写入 JVM 日志设置，刷新副本不改变全局状态。
     *
     * @param environment 当前应用的环境，已包含模块默认配置
     * @param application 本轮启动的 Spring 应用
     * @throws IllegalStateException 无法读取 HikariCP 模式的强制配置
     */
    @Override
    public void handlerEnvironMent(ConfigurableEnvironment environment, SpringApplication application) {
        if (!Easy4j.getEjSysPropertiesFromEnv(environment).isDruidEnable()) {
            /*
             * Druid Starter 根据 spring.datasource.type 决定是否导入过滤器和监控配置。
             * 即使应用旧配置显式打开了过滤器，也不能让它们在关闭 Druid 后继续生效。
             * 此属性源只覆盖当前应用的池类型和 Druid 专用项，不改变连接信息的优先级。
             */
            ClassPathResource resource = new ClassPathResource(HIKARI_CONFIG_FILE, getClass().getClassLoader());
            try {
                environment.getPropertySources().addFirst(new ResourcePropertySource(HIKARI_CONFIG_FILE, resource));
            } catch (IOException e) {
                throw new IllegalStateException("无法读取 " + HIKARI_CONFIG_FILE, e);
            }
            return;
        }
        /*
         * 刷新策略只返回本轮允许写入的 JVM 参数，数据源属性仍按本轮配置重新生成。
         */
        EnvironmentRefreshPolicy.druidLogSettings(environment).forEach(System::setProperty);
    }
}
