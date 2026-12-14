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
package easy4j.infra.quartz;

import io.github.lbkones.pure.core.LogUtil;
import io.github.lbkones.pure.net.NetUtil;
import io.github.lbkones.pure.system.SystemUtil;
import easy4j.infra.base.starter.env.AbstractEasy4jEnvironment;
import easy4j.infra.base.starter.env.Easy4j;
import easy4j.infra.common.enums.DbType;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.system.SysConstant;
import easy4j.infra.dbaccess.OrmInternal;
import easy4j.infra.dbaccess.TempDataSource;
import easy4j.infra.dbaccess.dialect.DialectFactory;
import easy4j.infra.dbaccess.dialect.Dialect;
import easy4j.infra.dbaccess.dll.op.meta.TableMetadata;
import easy4j.infra.dbaccess.helper.JdbcHelper;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.sql.Connection;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * 为当前应用选择 Quartz 存储、线程和调度方式。
 * JDBC 禁用时同时约束 Boot 的初始化脚本和调度器生命周期，不创建临时连接。
 */
public class Environment extends AbstractEasy4jEnvironment {

    private static final String JDBC_DISABLED = "easy4j-quartz-jdbc-disabled";

    /**
     * 标识本模块的低优先级属性源。
     *
     * @return Quartz 默认配置源名称
     */
    @Override
    public String getName() {
        return "easy4j-module-quartz";
    }

    /**
     * 为启用了 Quartz 的应用提供调度器、任务存储和工作线程池的默认配置。
     * 初始化阶段读取数据库类型和表结构，用于选择 JDBC 代理及初始化策略。
     *
     * @return 供 Spring Boot 绑定的 Quartz 默认配置，缺少 Quartz 时返回 null
     */
    @Override
    public Properties getProperties() {
        Properties properties = new Properties();

        try {
            Class.forName("org.quartz.Scheduler");
        } catch (ClassNotFoundException e) {
            return null;
        }

        // Quartz 自动启动设置
        properties.setProperty("spring.quartz.auto-startup", "false");

        // 任务存储类型（使用 JDBC 存储）
        properties.setProperty("spring.quartz.job-store-type", "jdbc");

        String tablePrefix = getEnvProperty("spring.quartz.properties.org.quartz.jobStore.tablePrefix", String.class, "QRTZ_");
        String jobStoreType = getEnvProperty("spring.quartz.job-store-type");
        String serverName = getEnvProperty(SysConstant.EASY4J_SERVER_NAME);
        /*
         * 禁用自动建表时跳过临时连接和表探测，明确要求 Spring Boot 不执行 Quartz 初始化脚本。
         */
        boolean jdbcStore = QzConstant.JDBC.equalsIgnoreCase(jobStoreType) || jobStoreType == null;
        boolean initializeSchema = false;
        if (jdbcStore && !Easy4j.isDbAutoDdlDisabled(configEnvironment)) {
            TempDataSource tempDataSource = OrmInternal.getTempDataSource();
            Connection quietConnection = tempDataSource.getQuietConnection();
            try {
                Dialect select = DialectFactory.get(quietConnection);
                List<TableMetadata> allTableInfoByTableType = select.getAllTableInfoByTableType(tablePrefix + "%", new String[]{"TABLE"});
                if(ListTs.isEmpty(allTableInfoByTableType)){
                    allTableInfoByTableType = select.getAllTableInfoByTableType(tablePrefix.toLowerCase() + "%", new String[]{"TABLE"});
                    if(ListTs.isEmpty(allTableInfoByTableType)){
                        initializeSchema = true;
                    }
                }
            } finally {
                JdbcHelper.close(quietConnection);
            }
        }

        properties.setProperty("spring.quartz.jdbc.initialize-schema", initializeSchema ? "always" : "never");
        if (jdbcStore) {
            /*
             * JDBC 存储使用数据库表和集群成员协调；内存模式由 Quartz 选择本地存储。
             */
            properties.setProperty("spring.quartz.properties.org.quartz.jobStore.isClustered", "true");
            properties.setProperty("spring.quartz.properties.org.quartz.jobStore.class", "org.springframework.scheduling.quartz.LocalDataSourceJobStore");
            properties.setProperty("spring.quartz.properties.org.quartz.jobStore.tablePrefix", tablePrefix);
            properties.setProperty("spring.quartz.properties.org.quartz.jobStore.acquireTriggersWithinLock", "true");
            properties.setProperty("spring.quartz.properties.org.quartz.jobStore.useProperties", "false");
            properties.setProperty("spring.quartz.properties.org.quartz.jobStore.misfireThreshold", "60000");
            properties.setProperty("spring.quartz.properties.org.quartz.jobStore.driverDelegateClass", getDriverDelegateByDatabase());
            properties.setProperty("spring.quartz.properties.org.quartz.jobStore.clusterCheckinInterval", "5000");
        }
        // 调度器实例ID生成策略：AUTO表示自动生成（集群中每个实例ID唯一）
        properties.setProperty("spring.quartz.properties.org.quartz.scheduler.instanceId", "AUTO");
        // 默认所有线上环境都是linux系统
        if (SystemUtil.getOsInfo().isLinux()) {
            // 调度器实例名称（通常包含服务名，便于集群中区分不同实例）
            properties.setProperty("spring.quartz.properties.org.quartz.scheduler.instanceName", serverName + "-QuartzScheduler");
        }else{
            // 本地单独起一个集群不然会和线上冲突导致触发器ERROR
            String hostName = NetUtil.getLocalhost().getHostName();
            System.out.println(LogUtil.compact("the env is local so quartz instance name will be set to current hostname " + hostName));
            properties.setProperty("spring.quartz.properties.org.quartz.scheduler.instanceName", hostName + "-QzLocalScheduler");
        }
        /*
         * 由 Quartz 管理工作池生命周期，工作线程通过 Easy4jThreads 创建。
         * 沿用已有容量、优先级和守护属性的默认值。
         */
        properties.setProperty("spring.quartz.properties.org.quartz.threadPool.class", Easy4jQuartzThreadPool.class.getName());
        properties.setProperty("spring.quartz.properties.org.quartz.threadPool.makeThreadsDaemons", "true");
        properties.setProperty("spring.quartz.properties.org.quartz.threadPool.threadPriority", "5");
        properties.setProperty("spring.quartz.properties.org.quartz.threadPool.threadCount", "25");
        // 是否将调度器主线程设置为守护线程（默认false）
        properties.setProperty("spring.quartz.properties.org.quartz.scheduler.makeSchedulerThreadDaemon", "true");
        // 每次批量获取触发器的最大数量（集群环境下控制并发获取触发器的数量，默认1）
        properties.setProperty("spring.quartz.properties.org.quartz.scheduler.batchTriggerAcquisitionMaxCount", "1");
        return properties;
    }

    /**
     * 从当前环境的 JDBC 地址判断调度存储方言，不需要探测数据库表。
     *
     * @return 对应数据库的 Quartz 代理类名，其他数据库沿用标准代理
     */
    private String getDriverDelegateByDatabase() {
        String dbType = getDbType().toLowerCase();
        if (DbType.POSTGRE_SQL.getDb().equals(dbType)) {
            return "org.quartz.impl.jdbcjobstore.PostgreSQLDelegate";
        } else if (DbType.ORACLE.getDb().equals(dbType)) {
            return "org.quartz.impl.jdbcjobstore.OracleDelegate";
        } else if (DbType.SQL_SERVER.getDb().equals(dbType)) {
            return "org.quartz.impl.jdbcjobstore.MSSQLDelegate";
        } else if (DbType.DB2.getDb().equals(dbType)) {
            return "org.quartz.impl.jdbcjobstore.DB2v6Delegate";
        } else {
            // 默认使用通用 delegate（可能存在兼容性问题）
            return "org.quartz.impl.jdbcjobstore.StdJDBCDelegate";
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
        var sources = environment.getPropertySources();
        sources.remove(JDBC_DISABLED);
        if (QzConstant.JDBC.equalsIgnoreCase(environment.getProperty("spring.quartz.job-store-type"))
                && Easy4j.isDbAutoDdlDisabled(environment)) {
            sources.addFirst(new MapPropertySource(JDBC_DISABLED, Map.of(
                    "spring.quartz.auto-startup", false,
                    "spring.quartz.jdbc.initialize-schema", "never")));
        }
    }
}
