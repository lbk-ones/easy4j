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
package easy4j.infra.dbaccess;

import com.mysql.cj.log.Log;
import io.github.lbkones.pure.system.ServiceLoaderUtil;
import io.github.lbkones.pure.core.LogUtil;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.StrUtil;
import easy4j.infra.base.resolve.StandAbstractEasy4jResolve;
import easy4j.infra.base.starter.env.AbstractEasy4jEnvironment;
import easy4j.infra.common.utils.*;
import easy4j.infra.dbaccess.dll.op.DynamicDDL;
import easy4j.infra.dbaccess.helper.DDlHelper;
import easy4j.infra.dbaccess.helper.JdbcHelper;
import easy4j.infra.dbaccess.orm.OrmFactory;
import easy4j.infra.dbaccess.orm.IDBAccess;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptStatementFailedException;

import javax.sql.DataSource;

import java.io.File;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 模块内部使用的orm工具类，内部使用orm默认都为主数据源
 *
 * @author bokun.li
 * @date 2025-05
 */
@Setter
@Getter
@Slf4j
public class OrmInternal extends StandAbstractEasy4jResolve {
    public static final String CACHE_KEY = "easy4j-no-transaction-master-orm";
    public static final Set<SqlFileEnums> INITED_FILE_PATH = new HashSet<>();
    public static final Set<SqlFileEnums> INIT_DB_FILE_PATH = new HashSet<>();

    // 初始化的两个表，这两个表会默认创建
    static {
        INIT_DB_FILE_PATH.add(SqlFileEnums.DB_LOG);
        INIT_DB_FILE_PATH.add(SqlFileEnums.DB_SIMPLE_LOCK);
    }

    /**
     *
     * 获取不带事务,且不被全局属性影响的orm实例(只受spring中的printSqlIs属性的实时值影响)
     * datasource为获取当前Spring中的主数据源
     * 内部使用orm默认都为主数据源 所以直接缓存
     */
    public static IDBAccess getNoTransactionOrm() {
        if (ObjectHolder.INSTANCE.getObject(CACHE_KEY) == null) {
            IDBAccess idbAccess = getIdbAccess(null);
            ObjectHolder.INSTANCE.setObject(CACHE_KEY, idbAccess);
        }
        IDBAccess object = (IDBAccess) ObjectHolder.INSTANCE.getObject(CACHE_KEY);
        init(object);
        return object;
    }

    private static @NonNull IDBAccess getIdbAccess(DataSource dataSource) {
        return OrmFactory.getInternal(dataSource, e -> {
            e.setInTransaction(false);
            e.setPrintSqlIs(true);
            // 全部sql都打印
            e.setOnlyPrintSlowSql(false);
        });
    }

    public static void initDb(SqlFileEnums path) {
        INIT_DB_FILE_PATH.add(path);
        getNoTransactionOrm();
    }

    /**
     * flyway迁移前最后一次执行
     *
     * @param dataSource 传入数据源
     */
    public static void exeAll(DataSource dataSource) {
        List<SqlFileSpi> load = ServiceLoaderUtil.loadList(SqlFileSpi.class);
        log.info(LogUtil.compact("load sql file spi -> " + load.size() + " records"));
        for (SqlFileSpi sqlFileSpi : load) {
            List<SqlFileEnums> collect = sqlFileSpi.collect();
            if (ListTs.isNotEmpty(collect)) {
                for (SqlFileEnums sqlFileEnums : collect) {
                    log.info(LogUtil.compact("sql file is -> " + sqlFileEnums.getPath()));
                }
                INIT_DB_FILE_PATH.addAll(collect);
            }
        }
        // 这里比较特殊，不使用缓存的 orm实例
        IDBAccess dbAccess = getIdbAccess(dataSource);
        init(dbAccess);
    }

    /**
     * 初始化已登记的内置 SQL 脚本。同批次复用 JDBC 会话，已完成或没有对应方言脚本的项在本进程内跳过。
     * 真实执行失败时记录原始异常，释放当前会话，继续其他脚本，并允许之后的调用重试失败项。
     *
     * @param jdbcDbAccess 负责获取初始化连接的 ORM 实例，为空时跳过初始化
     */
    public static void init(IDBAccess jdbcDbAccess) {

        if (jdbcDbAccess == null) return;

        if (StrUtil.equals("true", AbstractEasy4jEnvironment.getInitParameterValue(SysConstant.DISABLED_DB_AUTO_DDL)))
            return;

        synchronized (INIT_DB_FILE_PATH) {
            Connection connection = null;
            String databaseType = null;
            try {
                for (SqlFileEnums script : INIT_DB_FILE_PATH) {
                    if (INITED_FILE_PATH.contains(script)) {
                        continue;
                    }
                    String path = script.getPath();
                    Class<?> autoDDLClass = script.getAutoDDLClass();
                    if (StrUtil.isBlank(path) && autoDDLClass != null) {
                        JdbcHelper.close(connection);
                        connection = null;
                        INITED_FILE_PATH.add(script);
                        log.info(LogUtil.compact("begin auto ddl class" + autoDDLClass.getName()));
                        autoDDL(autoDDLClass);
                        continue;
                    }
                    try {
                        /*
                         * 同批内置脚本使用同一数据库会话，避免为每个脚本重新连接和读取数据库类型。
                         */
                        if (connection == null) {
                            connection = jdbcDbAccess.getConnection();
                            databaseType = JdbcHelper.getDatabaseType(connection);
                        }
                        path += "/" + databaseType + ".sql";
                        if (!new File(path).isFile() && !new ClassPathResource(path).exists()) {
                            log.warn(LogUtil.prefix() + "skipped database initialization, SQL script not found: {}", path);
                            INITED_FILE_PATH.add(script);
                            continue;
                        }
                        DDlHelper.execDDL(connection, null, List.of(path), false);
                        INITED_FILE_PATH.add(script);
                        log.info(LogUtil.compact("the " + path + " db initialization succeeded"));
                    } catch (Exception e) {
                        /*
                         * 内置脚本可能在应用重启时遇到已有对象。仅将明确的对象重复错误视为已存在。
                         */
                        JdbcHelper.close(connection);
                        connection = null;
                        if (isExistingObject(databaseType, e)) {
                            INITED_FILE_PATH.add(script);
                            log.info(LogUtil.prefix() + "database object already exists for script {}", path);
                        } else {
                            log.error(LogUtil.prefix() + "database initialization failed for script {}", path, e);
                        }
                    }
                }
            } finally {
                JdbcHelper.close(connection);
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
        return switch (databaseType) {
            case "db2" -> sqlFailure.getErrorCode() == -601;
            case "h2", "mysql" -> "42S01".equals(sqlFailure.getSQLState());
            case "oracle" -> sqlFailure.getErrorCode() == 955;
            case "postgresql" -> "42P07".equals(sqlFailure.getSQLState());
            case "sqlserver" -> sqlFailure.getErrorCode() == 2714;
            default -> false;
        };
    }

    public static TempDataSource getTempDataSource() {
        String normalDbUrl = getNormalDbUrl();
        String url = getUrl(normalDbUrl);
        String username = getUsername(normalDbUrl);
        String password = getPassword(normalDbUrl);
        String driverClassNameByUrl = SqlType.getDriverClassNameByUrl(url);
        return new TempDataSource(driverClassNameByUrl, url, username, password);
    }

    /**
     * auto DDL
     *
     * @author bokun.li
     * @date 2025/9/18
     */
    public static void autoDDL(Class<?> aclass) {
        try {
            long begin = System.currentTimeMillis();
            DataSource tempDataSource = getTempDataSource();
            String s = null;
            try (DynamicDDL dynamicDDL = new DynamicDDL(tempDataSource, null, aclass)) {
                s = dynamicDDL.autoDDLByJavaClass(true);
            }
            long end = System.currentTimeMillis();
            log.info(LogUtil.prefix() + "autoDDL {} total cost {} ms,segment is {}", aclass.getName(), (end - begin), ListTs.splitToStr(s, SP.NEWLINE, SP.SPACE));
        } catch (Exception e) {
            log.error("autoDDL appear error" + e.getMessage());
        }
    }
}
