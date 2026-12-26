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
package io.github.lbkones.schedule;

import io.github.lbkones.pure.core.LogUtil;
import io.github.lbkones.pure.net.NetUtil;
import io.github.lbkones.pure.system.SystemUtil;
import io.github.lbkones.base.starter.env.AbstractEasy4jEnvironment;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.base.starter.env.EnvironmentRefreshPolicy;
import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.dbaccess.OrmInternal;
import io.github.lbkones.dbaccess.TempDataSource;
import io.github.lbkones.dbaccess.dialect.DialectFactory;
import io.github.lbkones.dbaccess.dialect.Dialect;
import io.github.lbkones.dbaccess.dll.op.meta.TableMetadata;
import io.github.lbkones.dbaccess.helper.JdbcHelper;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;
import org.quartz.impl.StdSchedulerFactory;
import org.quartz.impl.jdbcjobstore.Constants;
import org.quartz.impl.jdbcjobstore.DB2v6Delegate;
import org.quartz.impl.jdbcjobstore.MSSQLDelegate;
import org.quartz.impl.jdbcjobstore.PostgreSQLDelegate;
import org.quartz.impl.jdbcjobstore.StdJDBCDelegate;
import org.quartz.impl.jdbcjobstore.oracle.OracleDelegate;
import org.springframework.boot.SpringApplication;
import org.springframework.scheduling.quartz.LocalDataSourceJobStore;
import org.springframework.util.ClassUtils;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.sql.Connection;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static io.github.lbkones.base.starter.env.EnvironmentRefreshPolicy.QUARTZ_INITIALIZE_SCHEMA;
import static io.github.lbkones.base.starter.env.EnvironmentRefreshPolicy.QUARTZ_SCHEMA_NEVER;

/**
 * 为当前应用选择 Quartz 存储、线程和调度方式。
 * 仅在应用启动且允许 JDBC 建表时打开临时连接，读取元数据后立即关闭。
 * 刷新副本复用所属应用的建表判断，其他默认属性按本轮配置重新生成。
 */
public class Environment extends AbstractEasy4jEnvironment {

    /*
     * Quartz 为可选依赖，探测时保留类名字符串，避免在没有 Quartz 的应用中触发类加载。
     */
    private static final String SCHEDULER_CLASS = "org.quartz.Scheduler";
    private static final String PROPERTY_SOURCE = "easy4j-module-schedule";
    private static final String AUTO_STARTUP = "spring.quartz.auto-startup";
    private static final String MEMORY = "memory";
    private static final String TABLE_TYPE = "TABLE";

    /*
     * Spring Boot 去掉属性前缀后把剩余配置交给 Quartz，优先使用 Quartz 自身公开的键名。
     */
    private static final String PROPERTIES = "spring.quartz.properties.";
    private static final String JOB_STORE = PROPERTIES + StdSchedulerFactory.PROP_JOB_STORE_PREFIX + SP.DOT;
    private static final String JOB_STORE_CLASS = PROPERTIES + StdSchedulerFactory.PROP_JOB_STORE_CLASS;
    private static final String TABLE_PREFIX = JOB_STORE + StdSchedulerFactory.PROP_TABLE_PREFIX;
    private static final String USE_PROPERTIES = PROPERTIES + StdSchedulerFactory.PROP_JOB_STORE_USE_PROP;
    private static final String CLUSTERED = JOB_STORE + "isClustered";
    private static final String ACQUIRE_WITHIN_LOCK = JOB_STORE + "acquireTriggersWithinLock";
    private static final String MISFIRE_THRESHOLD = JOB_STORE + "misfireThreshold";
    private static final String DRIVER_DELEGATE = JOB_STORE + "driverDelegateClass";
    private static final String CHECK_IN_INTERVAL = JOB_STORE + "clusterCheckinInterval";
    private static final String INSTANCE_ID = PROPERTIES + StdSchedulerFactory.PROP_SCHED_INSTANCE_ID;
    private static final String INSTANCE_NAME = PROPERTIES + StdSchedulerFactory.PROP_SCHED_INSTANCE_NAME;
    private static final String DAEMON_SCHEDULER = PROPERTIES
            + StdSchedulerFactory.PROP_SCHED_MAKE_SCHEDULER_THREAD_DAEMON;
    private static final String MAX_BATCH_SIZE = PROPERTIES + StdSchedulerFactory.PROP_SCHED_MAX_BATCH_SIZE;
    private static final String THREAD_POOL = PROPERTIES + StdSchedulerFactory.PROP_THREAD_POOL_PREFIX + SP.DOT;
    private static final String THREAD_POOL_CLASS = PROPERTIES + StdSchedulerFactory.PROP_THREAD_POOL_CLASS;
    private static final String DAEMON_THREADS = THREAD_POOL + "makeThreadsDaemons";
    private static final String THREAD_PRIORITY = THREAD_POOL + "threadPriority";
    private static final String THREAD_COUNT = THREAD_POOL + "threadCount";

    private static final int DEFAULT_MISFIRE_MILLIS = 60_000;
    private static final int DEFAULT_CHECK_IN_MILLIS = 5_000;
    private static final int DEFAULT_THREAD_COUNT = 25;
    private static final String CLUSTER_NAME_SUFFIX = "-Scheduler";
    private static final String LOCAL_NAME_SUFFIX = "-LocalScheduler";
    private static final String JDBC_DISABLED = "easy4j-schedule-jdbc-disabled";

    /**
     * 标识本模块的低优先级属性源。
     *
     * @return Quartz 默认配置源名称
     */
    @Override
    public String getName() {
        return PROPERTY_SOURCE;
    }

    /**
     * 为启用了 Quartz 的应用提供调度器、任务存储和工作线程池的默认配置。
     * 根据本轮数据库类型选择 JDBC 代理，只有启动时需要读取表结构。
     *
     * @return 供 Spring Boot 绑定的 Quartz 默认配置，缺少 Quartz 时返回 null
     */
    @Override
    public Properties getProperties() {
        Properties properties = new Properties();

        if (!ClassUtils.isPresent(SCHEDULER_CLASS, getClass().getClassLoader())) {
            return null;
        }

        /*
         * Worker 只创建待机的内存调度器，避免探测 Quartz 表或获取共享库的触发器。
         */
        if (Config.worker(configEnvironment)) {
            properties.setProperty(AUTO_STARTUP, SP.FALSE);
            properties.setProperty(ScheduleConstants.JOB_STORE_TYPE, MEMORY);
            properties.setProperty(QUARTZ_INITIALIZE_SCHEMA, QUARTZ_SCHEMA_NEVER);
            properties.setProperty(THREAD_POOL_CLASS,
                    ScheduleZeroSizeThreadPool.class.getName());
            return properties;
        }
        properties.setProperty(AUTO_STARTUP, SP.FALSE);

        /*
         * 只在存在主库地址时默认启用 JDBC。纯内存应用不创建临时连接，明确配置的
         * JDBC 仍然按原流程校验，避免因数据库连接错误意外切换为非持久化调度。
         */
        boolean hasDatabase = StrUtil.isNotBlank(configEnvironment.getProperty(SysConstant.DB_URL_STR))
                || StrUtil.isNotBlank(configEnvironment.getProperty(SysConstant.DB_URL_STR_NEW));
        String jobStoreType = configEnvironment.getProperty(ScheduleConstants.JOB_STORE_TYPE,
                hasDatabase ? ScheduleConstants.JDBC : MEMORY);
        properties.setProperty(ScheduleConstants.JOB_STORE_TYPE, jobStoreType);

        String tablePrefix = getEnvProperty(TABLE_PREFIX, String.class, Constants.DEFAULT_TABLE_PREFIX);
        String serverName = getEnvProperty(SysConstant.EASY4J_SERVER_NAME);
        /*
         * 禁用自动建表时跳过临时连接和表探测，明确要求 Spring Boot 不执行 Quartz 初始化脚本。
         */
        boolean jdbcStore = ScheduleConstants.JDBC.equalsIgnoreCase(jobStoreType);
        String schemaMode = EnvironmentRefreshPolicy.quartzSchemaMode(configEnvironment, PROPERTY_SOURCE,
                jdbcStore, () -> quartzTablesMissing(tablePrefix));
        properties.setProperty(QUARTZ_INITIALIZE_SCHEMA, schemaMode);
        if (jdbcStore) {
            /*
             * JDBC 存储使用数据库表和集群成员协调；内存模式由 Quartz 选择本地存储。
             */
            properties.setProperty(CLUSTERED, SP.TRUE);
            properties.setProperty(JOB_STORE_CLASS, LocalDataSourceJobStore.class.getName());
            properties.setProperty(TABLE_PREFIX, tablePrefix);
            properties.setProperty(ACQUIRE_WITHIN_LOCK, SP.TRUE);
            properties.setProperty(USE_PROPERTIES, SP.FALSE);
            properties.setProperty(MISFIRE_THRESHOLD, Integer.toString(DEFAULT_MISFIRE_MILLIS));
            properties.setProperty(DRIVER_DELEGATE, getDriverDelegateByDatabase());
            properties.setProperty(CHECK_IN_INTERVAL, Integer.toString(DEFAULT_CHECK_IN_MILLIS));
        }
        /*
         * Quartz 自动生成唯一实例 ID。Linux 节点按服务名组成集群，其他环境按主机名隔离。
         */
        properties.setProperty(INSTANCE_ID, StdSchedulerFactory.AUTO_GENERATE_INSTANCE_ID);
        if (SystemUtil.getOsInfo().isLinux()) {
            properties.setProperty(INSTANCE_NAME, serverName + CLUSTER_NAME_SUFFIX);
        } else {
            String hostName = NetUtil.getLocalhost().getHostName();
            System.out.println(LogUtil.compact(
                    "本地调度器使用当前主机名 " + hostName));
            properties.setProperty(INSTANCE_NAME, hostName + LOCAL_NAME_SUFFIX);
        }
        /*
         * 由 Quartz 管理工作池生命周期，工作线程通过 Easy4jThreads 创建。
         * 沿用已有容量、优先级和守护属性的默认值。
         */
        properties.setProperty(THREAD_POOL_CLASS, Easy4jScheduleThreadPool.class.getName());
        properties.setProperty(DAEMON_THREADS, SP.TRUE);
        properties.setProperty(THREAD_PRIORITY, Integer.toString(Thread.NORM_PRIORITY));
        properties.setProperty(THREAD_COUNT, Integer.toString(DEFAULT_THREAD_COUNT));
        properties.setProperty(DAEMON_SCHEDULER, SP.TRUE);
        /*
         * 默认每次只获取一个触发器，避免集群节点一次占用过多待执行任务。
         */
        properties.setProperty(MAX_BATCH_SIZE, SP.ONE);
        return properties;
    }

    /**
     * 启动时用临时连接探测 Quartz 表，读取元数据后立即关闭连接。
     *
     * @param tablePrefix 当前调度器的表名前缀
     * @return 未找到任务表时返回 true
     * @throws RuntimeException 数据库连接或表结构查询失败
     */
    private boolean quartzTablesMissing(String tablePrefix) {
        TempDataSource tempDataSource = OrmInternal.getTempDataSource();
        Connection quietConnection = tempDataSource.getQuietConnection();
        try {
            Dialect select = DialectFactory.get(quietConnection);
            /*
             * 各库元数据可能使用小写表名，两种前缀均未命中时才交给 Boot 建表。
             */
            String[] tableTypes = {TABLE_TYPE};
            List<TableMetadata> tables = select.getAllTableInfoByTableType(tablePrefix + SP.PERCENT, tableTypes);
            if (ListTs.isEmpty(tables)) {
                tables = select.getAllTableInfoByTableType(tablePrefix.toLowerCase() + SP.PERCENT, tableTypes);
            }
            return ListTs.isEmpty(tables);
        } finally {
            JdbcHelper.close(quietConnection);
        }
    }

    /**
     * 从当前环境的 JDBC 地址判断调度存储方言，不需要探测数据库表。
     *
     * @return 对应数据库的 Quartz 代理类名，其他数据库沿用标准代理
     */
    private String getDriverDelegateByDatabase() {
        String dbType = getDbType().toLowerCase();
        if (DbType.POSTGRE_SQL.getDb().equals(dbType)) {
            return PostgreSQLDelegate.class.getName();
        } else if (DbType.ORACLE.getDb().equals(dbType) || DbType.ORACLE_12C.getDb().equals(dbType)) {
            return OracleDelegate.class.getName();
        } else if (DbType.SQL_SERVER.getDb().equals(dbType)) {
            return MSSQLDelegate.class.getName();
        } else if (DbType.DB2.getDb().equals(dbType)) {
            return DB2v6Delegate.class.getName();
        } else {
            return StdJDBCDelegate.class.getName();
        }
    }


    /**
     * Boot 可在框架的任务注册回调之前建表，也可独立启动集群心跳。
     * 禁用 JDBC 时这两个开关必须覆盖应用原有的 always 和自动启动配置。
     *
     * @param environment 已完成配置中心加载的当前环境
     * @param application 当前启动的应用
     */
    @Override
    public void handlerEnvironMent(ConfigurableEnvironment environment, SpringApplication application) {
        /*
         * 没有 Quartz 运行时的 Starter 仍会进入该回调，不能在检查依赖前加载引用了
         * SchedulerException 的自动配置类。
         */
        if (!ClassUtils.isPresent(SCHEDULER_CLASS, getClass().getClassLoader())) {
            return;
        }
        var sources = environment.getPropertySources();
        sources.remove(JDBC_DISABLED);
        if (Config.worker(environment)) {
            sources.addFirst(new MapPropertySource(JDBC_DISABLED, Map.of(
                    AUTO_STARTUP, false,
                    ScheduleConstants.JOB_STORE_TYPE, MEMORY,
                    QUARTZ_INITIALIZE_SCHEMA, QUARTZ_SCHEMA_NEVER)));
            return;
        }
        if (ScheduleConstants.JDBC.equalsIgnoreCase(environment.getProperty(ScheduleConstants.JOB_STORE_TYPE))
                && Easy4j.isDbAutoDdlDisabled(environment)) {
            sources.addFirst(new MapPropertySource(JDBC_DISABLED, Map.of(
                    AUTO_STARTUP, false,
                    QUARTZ_INITIALIZE_SCHEMA, QUARTZ_SCHEMA_NEVER)));
        }
    }
}
