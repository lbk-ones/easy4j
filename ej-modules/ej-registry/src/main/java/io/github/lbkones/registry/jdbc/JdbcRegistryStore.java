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
package io.github.lbkones.registry.jdbc;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.dbaccess.dialect.DialectFactory;
import io.github.lbkones.dbaccess.dll.op.DynamicDDL;
import io.github.lbkones.dbaccess.orm.AccessConfig;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.dbaccess.orm.conditions.IWhereBuild;
import io.github.lbkones.dbaccess.orm.conditions.LogicOperator;
import io.github.lbkones.dbaccess.orm.conditions.UpdateBuild;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import io.github.lbkones.pure.core.Assert;
import io.github.lbkones.pure.math.RandomUtil;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.time.SystemClock;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static io.github.lbkones.registry.jdbc.SysE4jJdbcRegData.DATA_KEY;
import static io.github.lbkones.registry.jdbc.SysE4jJdbcRegData.DATA_TYPE;
import static io.github.lbkones.registry.jdbc.SysE4jJdbcRegData.DATA_VALUE;
import static io.github.lbkones.registry.jdbc.SysE4jJdbcRegData.EPHEMERAL;
import static io.github.lbkones.registry.jdbc.SysE4jJdbcRegData.ID;
import static io.github.lbkones.registry.jdbc.SysE4jJdbcRegData.LAST_UPDATE_DATE;
import static io.github.lbkones.registry.jdbc.SysE4jJdbcRegData.PERSISTENT;

/**
 * 从 RPC 提取的共享 JDBC 注册存储，负责建表、路径读写、批量快照和临时记录回收。
 * 每个注册客户端独占一个存储实例，写入与关闭串行，读请求可并行。
 * 数据源由调用方管理，存储仅释放借出的连接。服务协议、轮询、租期和路由由上层决定。
 */
@Slf4j
public final class JdbcRegistryStore implements AutoCloseable {

    private static final Class<SysE4jJdbcRegData> ROW = SysE4jJdbcRegData.class;

    /**
     * 控制每轮快照的参数数量。MySQL 的 utf8mb4 唯一索引按每字符最多四字节预留空间。
     */
    private static final int SNAPSHOT_BATCH_SIZE = 32;
    private static final int MYSQL_INDEXED_KEY_LENGTH = 768;
    private static final int ORACLE_IDENTITY_MAJOR_VERSION = 12;

    /**
     * ORM 的普通前缀匹配没有 ESCAPE 子句，必须显式指定转义符才能精确匹配含通配符的路径。
     */
    private static final String LIKE_ESCAPE = SP.EXCLAMATION_MARK;
    private static final String DESCENDANT_MATCH = DATA_KEY + " like ? escape '" + LIKE_ESCAPE + "'";

    private final RegistryConnections source;
    private final Map<String, Date> ephemeral = new LinkedHashMap<>();
    private volatile IDBAccess orm;
    private Boolean legacyOracle;

    /**
     * 延迟解析注册数据源，确保关闭 JDBC 自动建表时不会提前访问应用容器。
     *
     * @param source 同一生命周期内返回固定注册数据源的非空供应方
     */
    public JdbcRegistryStore(RegistryConnections source) {
        this.source = Objects.requireNonNull(source, "source");
    }

    /**
     * 初始化 ORM，固定使用注册数据源，避免业务租户切换将注册写入路由到其他库。
     *
     * @return 当前存储独享的 ORM 实例
     */
    private IDBAccess orm() {
        IDBAccess current = orm;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (orm == null) {
                DataSource registrySource = Objects.requireNonNull(source.getDataSource(), "dataSource");
                AccessConfig config = new AccessConfig() {
                    /**
                     * 忽略当前业务线程的租户上下文。
                     *
                     * @return 调用方提供的注册数据源
                     */
                    @Override
                    public DataSource getDataSource() {
                        return registrySource;
                    }
                };
                orm = OrmFactory.get(config, null, false);
            }
            return orm;
        }
    }

    /**
     * 探测共享注册表，缺表时通过实体元数据生成并执行建表语句。允许多个进程同时首次启动。
     *
     * @return 注册表可用返回真，全局关闭自动建表时直接返回假
     * @throws IllegalStateException 无法建表且复查仍不可用
     */
    public synchronized boolean initialize() {
        if (Easy4j.isDbAutoDdlDisabled(null)) {
            return false;
        }
        if (isConnected()) {
            return true;
        }
        /*
         * 使用独立连接执行 DDL。释放连接后才复查，避免容量为一的连接池自锁。
         * 其他进程可能在探测和创建表之间已完成建表。
         */
        try {
            initializeSchema();
        } catch (Exception e) {
            if (!isConnected()) {
                throw new IllegalStateException("无法初始化 JDBC 注册表", e);
            }
            return true;
        }
        checkTable();
        return true;
    }

    /**
     * 从集成层借用一条专用连接，交给动态建表工具解析当前方言和实体约束。
     * 单连接代理屏蔽工具内部的关闭请求，使自定义连接管理器仍能接管最终归还。
     *
     * @throws SQLException 借用或归还建表连接失败
     */
    private void initializeSchema() throws SQLException {
        Connection connection = source.getConnection();
        try (DynamicDDL ddl = new DynamicDDL(new SingleConnectionDataSource(connection, true), null, ROW)) {
            /*
             * 保留原 MySQL 表的索引键宽度，其他方言继续支持长路径。
             * 只修改当前建表实例的字段模型，不影响并行启动的其他注册库。
             */
            var context = ddl.getContext();
            String dialect = context.getBaseDbType();
            if (DbType.MYSQL.getDb().equals(dialect) || DbType.MARIADB.getDb().equals(dialect)) {
                context.getDdlTableInfo().getFieldInfoList().stream()
                        .filter(field -> DATA_KEY.equalsIgnoreCase(field.getName()))
                        .forEach(field -> field.setDataLength(MYSQL_INDEXED_KEY_LENGTH));
            }
            ddl.autoDDLByJavaClass(true);
        } finally {
            source.releaseConnection(connection);
        }
    }

    /**
     * 在不读取注册内容的前提下探测表是否可访问。
     *
     * @return 连接或表不可用时返回假
     */
    public boolean isConnected() {
        try {
            checkTable();
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * 通过主键不可能为空的条件探测表，避免读取业务数据。建表后复查时保留实际数据库异常。
     */
    private void checkTable() {
        orm().exists(WhereBuild.get().isNull(ID), ROW);
    }

    /**
     * 读取单条注册数据。
     *
     * @param key 完整路径，非空
     * @return 注册值，路径不存在时返回 null
     */
    public String get(String key) {
        SysE4jJdbcRegData row = orm().queryOne(key(key), ROW);
        return row == null ? null : registeredValue(row);
    }

    /**
     * 注册接口拒绝写入 null，但允许空字符串。Oracle 可能将空字符串存为 NULL，
     * 对已存在的行统一恢复为空串，使查询、快照和临时记录清理采用相同的值语义。
     *
     * @param row 已从注册表查到的非空记录
     * @return 对外发布的非空注册值，允许长度为零
     */
    private static String registeredValue(SysE4jJdbcRegData row) {
        return StrUtil.nullToEmpty(row.getDataValue());
    }

    /**
     * 检查指定路径本身是否存在，忽略子路径。
     *
     * @param key 完整路径，非空
     * @return 存在时返回真
     */
    public boolean exists(String key) {
        return orm().exists(key(key), ROW);
    }

    /**
     * 按路径写入注册记录。先更新，未命中再插入，首次并发插入发生唯一键冲突后补一次更新。
     *
     * @param key 完整路径，非空
     * @param value 模块自行编码的非空注册值
     * @param temporary 为真时登记到当前实例的关闭清单，持久数据从清单移除
     */
    public synchronized void put(String key, String value, boolean temporary) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(key, "key");
        String type = temporary ? EPHEMERAL : PERSISTENT;
        Date now = new Date(SystemClock.now());
        /*
         * 显式指定更新列，允许将已有值更新为空字符串，保留首次创建时间和自增编号。
         * 多客户端同时首写时，以路径唯一约束决定哪一方插入，其余调用只更新同一路径。
         */
        var change = UpdateBuild.get()
                .set(true, DATA_VALUE, value)
                .set(true, DATA_TYPE, type)
                .set(true, LAST_UPDATE_DATE, now)
                .eq(DATA_KEY, key);
        if (orm().update(change, ROW) == 0) {
            SysE4jJdbcRegData row = new SysE4jJdbcRegData();
            if (requiresExplicitId()) {
                /*
                 * 旧版 Oracle 没有身份列，应用分配负数主键，与旧表序列使用的正数空间分离。
                 * 原触发器仅在编号为空时分配序列值，仍可与旧客户端共同使用一张表。
                 */
                row.setId(RandomUtil.randomLong() | Long.MIN_VALUE);
            }
            row.setDataKey(key);
            row.setDataValue(value);
            row.setDataType(type);
            row.setCreateDate(now);
            row.setLastUpdateDate(now);
            try {
                orm().save(row, ROW);
            } catch (DuplicateKeyException conflict) {
                if (orm().update(change, ROW) == 0 && !exists(key)) {
                    throw conflict;
                }
            }
        }
        if (temporary) {
            /*
             * 各方言的时间精度可能低于毫秒，清理时应使用数据库实际保存的时间。
             */
            SysE4jJdbcRegData stored = orm().queryOne(key(key), ROW);
            if (stored != null && EPHEMERAL.equals(stored.getDataType()) && value.equals(registeredValue(stored))) {
                ephemeral.put(key, stored.getLastUpdateDate());
            }
        } else {
            ephemeral.remove(key);
        }
    }

    /**
     * 在首次插入时识别不支持身份列的 Oracle 版本。注册库终生固定，
     * 仅在串行写入路径缓存结果，后续续租无需重复获取元数据连接。
     *
     * @return Oracle 12c 以前的数据库返回真
     * @throws IllegalStateException 读取数据库版本后无法归还连接
     */
    private boolean requiresExplicitId() {
        if (legacyOracle == null) {
            try (Connection connection = orm().getConnection()) {
                var dialect = DialectFactory.get(connection);
                legacyOracle = DbType.ORACLE.getDb().equals(dialect.getDbType())
                        && dialect.getMajorVersion() < ORACLE_IDENTITY_MAJOR_VERSION;
            } catch (SQLException failure) {
                throw new IllegalStateException("无法归还注册库版本探测连接", failure);
            }
        }
        return legacyOracle;
    }

    /**
     * 移除指定路径及它在当前实例的关闭登记，子路径不受影响。
     *
     * @param key 完整路径，非空
     */
    public synchronized void delete(String key) {
        orm().delete(key(key), ROW);
        ephemeral.remove(key);
    }

    /**
     * 回收节点异常退出遗留的临时记录，更新条件和删除在同一条语句中判断，避免误删刚续租的节点。
     *
     * @param path 指定业务独占的非空父路径
     * @param beforeMillis 小于此毫秒时间戳的记录才会被删除
     */
    void deleteExpired(String path, long beforeMillis) {
        Assert.notBlank(path, "path 不能为空");
        orm().delete(WhereBuild.get()
                .eq(DATA_TYPE, EPHEMERAL)
                .lt(LAST_UPDATE_DATE, new Date(beforeMillis))
                .sql(DESCENDANT_MATCH, descendantPattern(path + SP.SLASH)), ROW);
    }

    /**
     * 将订阅路径按每批最多 32 条合并查询，控制单次 SQL 长度和参数数量。
     *
     * @param paths 已规范化的父路径集合，非空，允许零条
     * @return 各路径自身及后代的完整键值，保留路径顺序，允许客户端就地筛选
     */
    public Map<String, Map<String, String>> snapshots(Collection<String> paths) {
        Map<String, Map<String, String>> result = new LinkedHashMap<>();
        List<String> ordered = new ArrayList<>(paths);
        for (int from = 0; from < ordered.size(); from += SNAPSHOT_BATCH_SIZE) {
            readBatch(ordered.subList(from, Math.min(from + SNAPSHOT_BATCH_SIZE, ordered.size())), result);
        }
        return result;
    }

    /**
     * 用参数化路径条件读取一批快照。数据库可能忽略大小写，内存中按原始路径再次校验边界。
     *
     * @param paths 本批次路径，至少一条
     * @param result 累积快照，按传入的父路径分组
     */
    private void readBatch(List<String> paths, Map<String, Map<String, String>> result) {
        IWhereBuild where = WhereBuild.get().select(DATA_KEY, DATA_VALUE).withLogicOperator(LogicOperator.OR);
        Map<String, String> prefixes = new LinkedHashMap<>();
        for (String path : paths) {
            String prefix = path.endsWith(SP.SLASH) ? path : path + SP.SLASH;
            prefixes.put(path, prefix);
            result.put(path, new LinkedHashMap<>());
            where.or(branch -> branch.eq(DATA_KEY, path)
                    .sql(DESCENDANT_MATCH, descendantPattern(prefix)));
        }
        for (SysE4jJdbcRegData row : orm().query(where, ROW)) {
            String key = row.getDataKey();
            prefixes.forEach((path, prefix) -> {
                if (key.equals(path) || key.startsWith(prefix)) {
                    result.get(path).put(key, registeredValue(row));
                }
            });
        }
    }

    /**
     * 转义 SQL LIKE 元字符，保留末尾唯一的后代通配符。
     *
     * @param prefix 以斜杠结束的路径前缀
     * @return 供 ESCAPE 子句绑定的查询参数
     */
    private static String descendantPattern(String prefix) {
        return prefix.replace(LIKE_ESCAPE, LIKE_ESCAPE + LIKE_ESCAPE)
                .replace(SP.PERCENT, LIKE_ESCAPE + SP.PERCENT)
                .replace(SP.UNDERSCORE, LIKE_ESCAPE + SP.UNDERSCORE)
                .replace(SP.LEFT_SQ_BRACKET, LIKE_ESCAPE + SP.LEFT_SQ_BRACKET) + SP.PERCENT;
    }

    /**
     * 生成完整注册路径的等值条件。
     *
     * @param key 非空完整路径
     * @return 新建的条件对象，可附加关闭清理条件
     */
    private static IWhereBuild key(String key) {
        return WhereBuild.get().eq(DATA_KEY, Objects.requireNonNull(key, "key"));
    }

    /**
     * 仅清理本客户端最后写入过且版本仍匹配的临时记录。
     * 单条清理失败时继续处理其他记录，不负责关闭调用方提供的数据源。
     */
    @Override
    public synchronized void close() {
        ephemeral.forEach((key, timestamp) -> {
            try {
                orm().delete(key(key).eq(DATA_TYPE, EPHEMERAL).eq(LAST_UPDATE_DATE, timestamp), ROW);
            } catch (RuntimeException e) {
                log.warn("清理 JDBC 临时注册记录失败，路径 {}", key, e);
            }
        });
        ephemeral.clear();
    }
}
