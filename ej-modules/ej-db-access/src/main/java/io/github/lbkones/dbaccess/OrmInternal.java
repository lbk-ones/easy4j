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
package io.github.lbkones.dbaccess;

import io.github.lbkones.base.resolve.StandAbstractEasy4jResolve;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.dbaccess.dialect.DatabaseVariants;
import io.github.lbkones.dbaccess.dll.op.DynamicDDL;
import io.github.lbkones.dbaccess.helper.DDlHelper;
import io.github.lbkones.dbaccess.helper.JdbcHelper;
import io.github.lbkones.dbaccess.orm.DBAccessImpl;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.core.LogUtil;
import io.github.lbkones.pure.spring.SpringUtil;
import io.github.lbkones.pure.system.ServiceLoaderUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptStatementFailedException;

import javax.sql.DataSource;
import java.io.File;
import java.lang.ref.WeakReference;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 在主库初始化框架脚本与模块实体。显式建表和 Flyway 前置阶段使用传入的数据源，
 * 运行期内部 ORM 保留原有非事务行为。初始化状态按数据源隔离，释放数据源后允许回收。
 *
 * @author bokun.li
 * @date 2025-05
 */
@Slf4j
public class OrmInternal extends StandAbstractEasy4jResolve {
    public static final String CACHE_KEY = "easy4j-no-transaction-master-orm";
    public static final Set<SqlFileEnums> INITED_FILE_PATH = ConcurrentHashMap.newKeySet();
    public static final Set<SqlFileEnums> INIT_DB_FILE_PATH = Collections.synchronizedSet(new LinkedHashSet<>());
    /*
     * 旧的公开集合保留为已执行项汇总。实际跳过条件还要检查当前数据源，
     * 否则提前建表或运行第二个应用会使 Flyway 所在的库漏建表。所有读写均在登记集合的锁内。
     */
    private static final Map<Object, Set<SqlFileEnums>> COMPLETED = new WeakHashMap<>();
    /*
     * ORM 内部持有数据源。键和值都必须允许回收，否则缓存值会反向持有已关闭的连接池。
     */
    private static final Map<DataSource, WeakReference<IDBAccess>> INTERNAL_ORM = new WeakHashMap<>();

    static {
        INIT_DB_FILE_PATH.add(SqlFileEnums.DB_LOG);
        INIT_DB_FILE_PATH.add(SqlFileEnums.DB_SIMPLE_LOCK);
    }

    /**
     * 复用当前主库的非事务 ORM，并检查新登记的脚本。连接池的生命周期由应用容器管理。
     *
     * @return 绑定当前数据源的内部访问对象
     * @throws IllegalStateException 多个应用并存且调用线程未绑定所属上下文
     */
    public static IDBAccess getNoTransactionOrm() {
        DataSource source = primaryDataSource();
        IDBAccess access;
        /*
         * 同一 JVM 重启后主库地址可能不变，必须依据当前池选择访问对象。
         * 同步区内只负责创建和复用，离开后再执行需要借用连接的初始化。
         */
        synchronized (INTERNAL_ORM) {
            var reference = INTERNAL_ORM.get(source);
            access = reference == null ? null : reference.get();
            if (access == null) {
                access = OrmFactory.getInternal(source, config -> {
                    config.setInTransaction(false);
                    config.setPrintSqlIs(true);
                    config.setOnlyPrintSlowSql(false);
                });
                INTERNAL_ORM.put(source, new WeakReference<>(access));
            }
        }
        init(access);
        return access;
    }

    /**
     * 优先在调用线程所属的 Easy4j 上下文中解析主库，保留普通 Spring 应用的查找方式。
     *
     * @return 所属容器管理的主数据源
     * @throws IllegalStateException 多个应用并存且调用线程未绑定所属上下文
     */
    private static DataSource primaryDataSource() {
        var application = Easy4j.currentApplicationContext();
        return application != null ? application.getBean(DataSource.class) : SpringUtil.getBean(DataSource.class);
    }

    /**
     * 子服务首次使用系统表前可显式初始化指定项，不等待 Flyway 或单例初始化回调。
     *
     * @param path 需要提前创建的脚本或实体组
     * @throws IllegalStateException 初始化失败时保留原因，调用方可在故障恢复后重试
     */
    public static void initDb(SqlFileEnums path) {
        if (!Easy4j.isDbAutoDdlDisabled(null)) {
            initDb(primaryDataSource(), List.of(path));
        }
    }

    /**
     * 在指定库同步执行一组初始化项。只处理本次请求，避免把一个应用的可选模块登记到其他应用。
     *
     * @param dataSource 建表和执行脚本使用的目标数据源，连接由本次初始化负责释放
     * @param items 按依赖顺序排列的初始化项，重复项只执行一次
     * @throws IllegalStateException 任一已提供的脚本或实体组执行失败
     */
    public static void initDb(DataSource dataSource, Collection<SqlFileEnums> items) {
        if (items.isEmpty() || Easy4j.isDbAutoDdlDisabled(null)) return;
        CheckUtils.notNull(dataSource, "dataSource");
        initialize(null, dataSource, items, true);
    }

    /**
     * 在主库 Flyway 修复与迁移之前收集模块声明。仅使用当前环境的配置，不能把 SPI 结果写回全局集合。
     *
     * @param dataSource Flyway 实际使用的数据源
     * @throws IllegalStateException 建表失败，阻止迁移脚本访问残缺的表结构
     */
    public static void exeAll(DataSource dataSource) {
        if (Easy4j.isDbAutoDdlDisabled(null)) return;
        Set<SqlFileEnums> items;
        synchronized (INIT_DB_FILE_PATH) {
            items = new LinkedHashSet<>(INIT_DB_FILE_PATH);
        }
        for (SqlFileSpi provider : ServiceLoaderUtil.loadList(SqlFileSpi.class)) {
            List<SqlFileEnums> collected = provider.collect();
            if (ListTs.isNotEmpty(collected)) {
                items.addAll(collected);
            }
        }
        initDb(dataSource, items);
    }

    /**
     * 按原有运行期策略尝试已登记脚本。失败时保留日志并继续，后续获取 ORM 时可重试失败项。
     *
     * @param jdbcDbAccess 当前 ORM，为空时跳过
     */
    public static void init(IDBAccess jdbcDbAccess) {
        if (jdbcDbAccess == null || Easy4j.isDbAutoDdlDisabled(null)) return;
        DataSource source = jdbcDbAccess instanceof DBAccessImpl access
                ? access.getAccessUtils().getAccessConfig().getDataSource() : null;
        initialize(jdbcDbAccess, source, INIT_DB_FILE_PATH, false);
    }

    /**
     * 在同一临界区内检查并执行初始化。相邻 SQL 脚本共享连接，切换到实体前先归还连接，
     * 允许只有一个可用连接的池运行动态 DDL。整组成功后才标记完成。
     *
     * @param access 旧入口提供的 ORM，已显式指定数据源时可以为空
     * @param source 实体 DDL 使用的数据源，非框架 ORM 未公开数据源时为空
     * @param items 当前批次要执行的项
     * @param required 显式建表和迁移前置阶段为真，失败时立即中止
     * @throws IllegalStateException 必需项执行失败
     */
    private static void initialize(IDBAccess access, DataSource source,
                                   Collection<SqlFileEnums> items, boolean required) {
        synchronized (INIT_DB_FILE_PATH) {
            var completed = COMPLETED.computeIfAbsent(source == null ? access : source,
                    key -> EnumSet.noneOf(SqlFileEnums.class));
            Connection connection = null;
            String databaseType = null;
            try {
                for (SqlFileEnums item : items) {
                    if (completed.contains(item) && INITED_FILE_PATH.contains(item)) continue;
                    String path = item.getPath();
                    boolean models = item.isModelGroup() || item.getAutoDDLClass() != null;
                    try {
                        if (models) {
                            JdbcHelper.close(connection);
                            connection = null;
                            initializeModels(source, item);
                        } else {
                            if (connection == null) {
                                connection = source == null ? access.getConnection() : source.getConnection();
                                databaseType = JdbcHelper.getDatabaseType(connection);
                            }
                            /*
                             * 优先部署产品专用脚本。只有提供者明确兼容时才允许复用原协议脚本，
                             * 避免向分析库下发包含 InnoDB、字符集和普通唯一约束的 MySQL 脚本。
                             */
                            path += "/" + databaseType + ".sql";
                            var variant = DatabaseVariants.get(databaseType);
                            if (variant != null && variant.supportsBaseScripts()
                                    && !new File(path).isFile() && !new ClassPathResource(path).exists()) {
                                path = item.getPath() + "/" + variant.baseType().getDb() + ".sql";
                            }
                            if (!new File(path).isFile() && !new ClassPathResource(path).exists()) {
                                Set<Class<?>> fallbackModels = findModels(item);
                                if (fallbackModels.isEmpty()) {
                                    log.warn(LogUtil.prefix() + "skipped database initialization, SQL script not found: {}", path);
                                } else {
                                    /*
                                     * 独占连接池只有一个连接时，必须先释放脚本连接再由动态 DDL 借用连接。
                                     * 模型建表失败不能按脚本的重复对象错误判定为成功。
                                     */
                                    JdbcHelper.close(connection);
                                    connection = null;
                                    models = true;
                                    initializeModels(source, fallbackModels);
                                }
                            } else {
                                DDlHelper.execDDL(connection, null, List.of(path), false);
                                log.info(LogUtil.compact("the " + path + " db initialization succeeded"));
                            }
                        }
                    } catch (Exception failure) {
                        JdbcHelper.close(connection);
                        connection = null;
                        if (!models && isExistingObject(databaseType, failure)) {
                            log.info(LogUtil.prefix() + "database object already exists for script {}", path);
                        } else if (required) {
                            throw new IllegalStateException("初始化数据库失败 " + item + " (" + path + ")", failure);
                        } else {
                            log.error(LogUtil.prefix() + "database initialization failed for script {}", path, failure);
                            continue;
                        }
                    }
                    completed.add(item);
                    INITED_FILE_PATH.add(item);
                }
            } finally {
                JdbcHelper.close(connection);
            }
        }
    }

    /**
     * 在同一个目标库按声明顺序建表或补列。业务实体由所属模块解析，未注册提供者时不能误报完成。
     *
     * @param source 指定数据源，非标准 ORM 未公开时沿用主库连接配置
     * @param item 框架实体或业务实体组
     * @throws IllegalStateException 实体组缺少提供者
     */
    private static void initializeModels(DataSource source, SqlFileEnums item) {
        Set<Class<?>> models = item.isModelGroup() ? findModels(item) : Set.of(item.getAutoDDLClass());
        if (models.isEmpty()) {
            throw new IllegalStateException("未找到建表实体，请检查 SqlFileSpi 注册 " + item);
        }
        initializeModels(source, models);
    }

    /**
     * 从模块提供者收集实体，供实体组及缺少方言脚本时的后备建表使用。
     *
     * @param item 当前初始化项
     * @return 按提供者顺序去重后的实体集合，未提供时为空
     */
    private static Set<Class<?>> findModels(SqlFileEnums item) {
        Set<Class<?>> models = new LinkedHashSet<>();
        for (SqlFileSpi provider : ServiceLoaderUtil.loadList(SqlFileSpi.class)) {
            models.addAll(provider.models(item));
        }
        return models;
    }

    /**
     * 在目标库按顺序执行实体建表，每次动态 DDL 独立持有并释放连接。
     *
     * @param source 目标数据源，空时沿用主库连接配置
     * @param models 有序的建表实体
     */
    private static void initializeModels(DataSource source, Set<Class<?>> models) {
        DataSource target = source == null ? getTempDataSource() : source;
        for (Class<?> model : models) {
            try (var ddl = new DynamicDDL(target, null, model)) {
                ddl.autoDDLByJavaClass(true);
            }
        }
    }

    /**
     * 判断初始化 SQL 是否因数据库对象已经存在而中止，避免将语法、权限或连接错误误判为成功。
     *
     * @param databaseType JDBC 元数据识别出的框架方言名，未识别时为空
     * @param failure      当前初始化项抛出的异常
     * @return 仅当方言报告明确的重复对象错误时返回 {@code true}
     */
    private static boolean isExistingObject(String databaseType, Exception failure) {
        if (databaseType == null || !(failure instanceof ScriptStatementFailedException)
                || !(failure.getCause() instanceof SQLException sqlFailure)) {
            return false;
        }
        return switch (DatabaseVariants.baseType(databaseType)) {
            case "db2" -> sqlFailure.getErrorCode() == -601;
            case "h2", "mysql" -> "42S01".equals(sqlFailure.getSQLState());
            case "oracle" -> sqlFailure.getErrorCode() == 955;
            case "postgresql" -> "42P07".equals(sqlFailure.getSQLState());
            case "sqlserver" -> sqlFailure.getErrorCode() == 2714;
            default -> false;
        };
    }

    /**
     * 按应用主库配置创建不占用连接池的临时数据源。
     *
     * @return 每次请求新建 JDBC 连接的数据源
     */
    public static TempDataSource getTempDataSource() {
        return new TempDataSource(getDbConnection());
    }

    /**
     * 使用主库连接配置按实体尝试自动建表，沿用独立调用时记录失败日志的行为。
     * 全局禁用时不创建临时数据源。需要阻止迁移的模块应使用显式初始化入口。
     *
     * @param aclass 声明表结构的实体类
     */
    public static void autoDDL(Class<?> aclass) {
        if (Easy4j.isDbAutoDdlDisabled(null)) return;
        try (var ddl = new DynamicDDL(getTempDataSource(), null, aclass)) {
            ddl.autoDDLByJavaClass(true);
        } catch (Exception failure) {
            log.error("实体自动建表失败 {}", aclass, failure);
        }
    }
}
