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
package io.github.lbkones.datasource.dynamic;

import com.alibaba.druid.pool.DruidDataSource;
import com.alibaba.druid.spring.boot4.autoconfigure.DruidDataSourceAutoConfigure;
import com.zaxxer.hikari.HikariDataSource;
import io.github.lbkones.base.properties.DataSourceProperties;
import io.github.lbkones.base.properties.DynamicDataSourceProperties;
import io.github.lbkones.base.properties.EjSysProperties;
import io.github.lbkones.context.DataSourceContextHolder;
import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.core.LogUtil;
import io.github.lbkones.pure.core.ObjectUtil;
import io.github.lbkones.pure.jdbc.SqlType;
import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.text.StrUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.aop.Advisor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.boot.autoconfigure.AutoConfigureAfter;
import org.springframework.boot.autoconfigure.AutoConfigureBefore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Role;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;
import java.util.Map;
import java.util.Optional;

/**
 * 在主库自动装配后注册首选的路由数据源，避免 Spring Boot 检测到路由 Bean 后跳过主库。
 * 动态库与主库共用连接池开关，路由负责关闭自行创建的池，主库仍由容器管理。
 *
 * @author bokun
 */
@Configuration
@ConditionalOnProperty(prefix = SysConstant.PARAM_PREFIX, name = "dynamic-data-source.enabled", havingValue = "true")
@AutoConfigureAfter({DruidDataSourceAutoConfigure.class, DataSourceAutoConfiguration.class})
@AutoConfigureBefore(DataSourceTransactionManagerAutoConfiguration.class)
@Slf4j
public class DataSourceConfig {

    @Autowired
    private EjSysProperties settings;

    @Autowired
    private Environment environment;

    /**
     * 按当前应用的配置创建独立的延迟初始化连接池。保留主库标识，跳过缺失必要参数的条目，
     * 显式空密码仍可使用。创建过程中不借用连接，首次路由到目标库时才启动对应的池。
     *
     * @return 由路由数据源接管的动态库映射，不包含默认主库
     * @throws IllegalArgumentException 连接简写或池参数不合法
     */
    private Map<Object, Object> createAllDataSources() {
        Map<String, DataSourceProperties> sources = Optional.ofNullable(settings.getDynamicDataSource())
                .map(DynamicDataSourceProperties::getDatasource)
                .orElseGet(Map::of);
        Map<Object, Object> targets = MapUtil.newHashMap(sources.size());
        for (Map.Entry<String, DataSourceProperties> entry : sources.entrySet()) {
            String key = entry.getKey();
            DataSourceProperties source = entry.getValue();
            if (source == null || StrUtil.isBlank(key) || DataSourceContextHolder.DEFAULT_KEY.equals(key)) {
                continue;
            }
            ConnectionString connection = source.resolveConnection();
            if (StrUtil.hasEmpty(connection.url(), connection.username()) || connection.password() == null) {
                continue;
            }

            DataSource pool = settings.isDruidEnable()
                    ? createDruidDataSource(key, source, connection)
                    : createHikariDataSource(key, source, connection);
            targets.put(key, pool);
        }
        return targets;
    }

    /**
     * 为动态库创建 Druid 连接池。容量和等待时间优先取分库配置，校验语句按分库地址选择。
     *
     * @param key 非空的路由标识，用于区分连接池名称
     * @param source 当前动态库的池参数，未指定的项沿用模块的 Druid 配置
     * @param connection 已合并简写和独立凭据的动态库连接
     * @return 尚未获取连接的 Druid 数据源
     */
    private DruidDataSource createDruidDataSource(String key, DataSourceProperties source,
                                                   ConnectionString connection) {
        DruidDataSource pool = new DruidDataSource();
        pool.setName(key + "DruidDataSource");
        pool.setUrl(connection.url());
        pool.setUsername(connection.username());
        pool.setPassword(connection.password());
        SqlType database = SqlType.resolve(connection.url());
        pool.setDriverClassName(StrUtil.blankToDefault(source.getDriverClassName(), database.driverClassName()));
        pool.setInitialSize(ObjectUtil.defaultIfNull(source.getInitialSize(),
                environment.getProperty("spring.datasource.druid.initial-size", Integer.class)));
        pool.setMinIdle(ObjectUtil.defaultIfNull(source.getMinIdle(),
                environment.getProperty("spring.datasource.druid.min-idle", Integer.class)));
        pool.setMaxActive(ObjectUtil.defaultIfNull(source.getMaxActive(),
                environment.getProperty("spring.datasource.druid.max-active", Integer.class)));
        pool.setMaxWait(ObjectUtil.defaultIfNull(source.getMaxWait(),
                environment.getProperty("spring.datasource.druid.max-wait", Long.class)));
        pool.setValidationQuery(database.validationQuery());
        pool.setTestWhileIdle(true);
        return pool;
    }

    /**
     * 为动态库创建 HikariCP 连接池。只共享容量和等待时间，避免主库的 URL、凭据、
     * 驱动和连接校验 SQL 覆盖异构动态库。HikariCP 没有独立的初始连接数参数。
     *
     * @param key 非空的路由标识，用于命名连接池和后台线程
     * @param source 当前动态库的池参数，等待时间单位为毫秒
     * @param connection 已合并简写和独立凭据的动态库连接
     * @return 由路由数据源负责关闭的 HikariCP 数据源
     * @throws IllegalArgumentException 连接池容量或等待时间不符合 HikariCP 的约束
     */
    private HikariDataSource createHikariDataSource(String key, DataSourceProperties source,
                                                     ConnectionString connection) {
        HikariDataSource pool = new HikariDataSource();
        pool.setPoolName(key + "HikariDataSource");
        pool.setThreadFactory(Easy4jThreads.threadFactory("easy4j-hikari-" + key + "-", true));
        pool.setJdbcUrl(connection.url());
        pool.setUsername(connection.username());
        pool.setPassword(connection.password());
        /*
         * 只按 JDBC 协议识别驱动，避免主机或库名中的产品名造成误判。
         * 未识别的协议仍可通过显式驱动或 JDBC 的驱动发现机制连接。
         */
        String driver = StrUtil.blankToDefault(source.getDriverClassName(),
                SqlType.getDriverClassNameByUrl(connection.url()));
        if (StrUtil.isNotBlank(driver)) {
            pool.setDriverClassName(driver);
        }

        Integer maxSize = ObjectUtil.defaultIfNull(source.getMaxActive(),
                environment.getProperty("spring.datasource.hikari.maximum-pool-size", Integer.class));
        Integer minIdle = ObjectUtil.defaultIfNull(source.getMinIdle(),
                environment.getProperty("spring.datasource.hikari.minimum-idle", Integer.class));
        Long maxWait = ObjectUtil.defaultIfNull(source.getMaxWait(),
                environment.getProperty("spring.datasource.hikari.connection-timeout", Long.class));
        if (maxSize != null) {
            pool.setMaximumPoolSize(maxSize);
        }
        if (minIdle != null) {
            pool.setMinimumIdle(minIdle);
        }
        if (maxWait != null) {
            /*
             * 原动态库允许用负数表示无限等待，HikariCP 使用 0 表达相同语义。
             */
            pool.setConnectionTimeout(Math.max(0L, maxWait));
        }
        return pool;
    }

    /**
     * 将自动装配的主库作为默认目标，未设置或未命中的路由标识继续回退到主库。
     *
     * @param dataSource 已由容器管理的主库数据源
     * @return 对业务注入和事务管理优先可见的路由数据源
     */
    @Primary
    @Qualifier("dataSource")
    @Bean("dynamicDataSource")
    public DataSource dynamicDataSource(DataSource dataSource) {
        log.info(LogUtil.compact("启用动态数据源"));
        DynamicDataSource routing = new DynamicDataSource();
        routing.setTargetDataSources(createAllDataSources());
        routing.setDefaultTargetDataSource(dataSource);
        routing.setLenientFallback(true);
        return routing;
    }

    /**
     * 在事务获取连接前按数据源注解设置线程路由标识，由拦截器在调用结束时清理。
     *
     * @return 优先于事务通知执行的路由切面
     */
    @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
    @Bean
    public Advisor dynamicDatasourceAnnotationAdvisor() {
        DynamicDataSourceAnnotationInterceptor interceptor = new DynamicDataSourceAnnotationInterceptor(true);
        DynamicDataSourceAnnotationAdvisor advisor = new DynamicDataSourceAnnotationAdvisor(
                interceptor, io.github.lbkones.datasource.dynamic.DataSource.class);
        advisor.setOrder(Integer.MIN_VALUE);
        return advisor;
    }

    /**
     * 使用首选的路由数据源创建事务管理器，确保事务和业务访问使用同一数据源实例。
     *
     * @param dataSource 容器中标为首选的路由数据源
     * @return 按路由结果获取并管理事务连接的管理器
     */
    @Bean
    public PlatformTransactionManager transactionManager(DataSource dataSource) {
        return new DataSourceTransactionManager(dataSource);
    }
}
