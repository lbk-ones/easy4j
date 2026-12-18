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
package io.github.lbkones.dbaccess.dll.op;

import io.github.lbkones.pure.bean.BeanUtil;
import io.github.lbkones.pure.bean.BeanUtil.CopyOptions;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.dbaccess.dll.op.meta.DatabaseColumnMetadata;
import io.github.lbkones.dbaccess.dll.op.meta.IndexInfoMetaInfo;
import io.github.lbkones.dbaccess.dll.op.meta.PrimaryKeyMetadata;
import io.github.lbkones.dbaccess.dll.op.meta.TableMetadata;
import io.github.lbkones.dbaccess.helper.JdbcHelper;
import io.github.lbkones.pure.jdbc.JdbcResultUtil;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * 按目录、模式和表名从 JDBC 读取当前元数据。
 * 精确查找会对模式和表名中的通配符转义，并复核驱动返回的对象标识。
 */
public final class DdlMetadata {
    /**
     * 限制该工具类被实例化。
     */
    private DdlMetadata() {
    }

    /**
     * 生成 JDBC 查找使用的对象标识，同时去掉 SQL 标识符外层引号。
     * MySQL 使用连接目录表示数据库，其他方言分别记录连接目录和目标模式。
     *
     * @param context 包含目标模式、目录和方言的操作上下文
     * @param tableName 原始表名，在构造模式范围时允许为空
     * @return 不含外层 SQL 引号的表标识
     */
    public static TableIdentity identity(OpContext context, String tableName) {
        String schema = context.getDialect().unescape(context.getSchema());
        String name = context.getDialect().unescape(tableName);
        if (DbType.MYSQL.getDb().equals(context.getBaseDbType())) {
            return new TableIdentity(StrUtil.blankToDefault(schema, context.getConnectionCatalog()), null, name);
        }
        /*
         * SQLite JDBC 的默认库将目录和模式都报告为 null。连接初始化时的空字符串
         * 不能用作精确筛选条件，否则第二次建表会漏掉已存在的表。
         */
        if (DbType.SQLITE.getDb().equals(context.getDbType()) && StrUtil.isBlank(schema)) {
            return new TableIdentity(null, null, name);
        }
        return new TableIdentity(context.getConnectionCatalog(), schema, name);
    }

    /**
     * 根据字段命名规则生成方言标识符，再去掉外层引号以便与 JDBC 列名比对。
     *
     * @param context 提供字段命名规则和方言的上下文
     * @param name 模型中声明的字段名
     * @return 用于对比实际结构的列名
     */
    public static String columnName(OpContext context, String name) {
        String rendered = context.getOpConfig().getColumnNameAndEscape(name, context.getDialect(), false);
        return context.getDialect().unescape(rendered);
    }

    /**
     * 求出建表、改表和元数据查询共用的有效模式。
     * 显式引用的标识符保留原有大小写，其他名称按 JDBC 驱动的标识符存储规则处理。
     *
     * @param context 包含连接及默认目录、模式的操作上下文
     * @param requested 显式配置的模式名，留空时使用连接默认值
     * @return 用于后续 DDL 的有效模式
     * @throws SQLException 无法读取 JDBC 驱动的标识符存储规则
     */
    public static String schema(OpContext context, String requested) throws SQLException {
        /*
         * SQLite 主库的 JDBC 元数据不返回模式名。显式 main 和省略模式必须定位同一张表，
         * 创建索引时也应避免在 ON 后拼接主库前缀。
         */
        if (DbType.SQLITE.getDb().equals(context.getDbType())
                && (StrUtil.isBlank(requested) || "main".equalsIgnoreCase(context.getDialect().unescape(requested)))) {
            return null;
        }
        if (StrUtil.isBlank(requested)) {
            return DbType.MYSQL.getDb().equals(context.getBaseDbType())
                    ? context.getConnectionCatalog() : context.getConnectionSchema();
        }
        String name = context.getDialect().unescape(requested);
        if (!name.equals(requested)) {
            return requested;
        }
        DatabaseMetaData metadata = context.getConnection().getMetaData();
        if (metadata.storesUpperCaseIdentifiers()) {
            return name.toUpperCase(Locale.ROOT);
        }
        return metadata.storesLowerCaseIdentifiers() ? name.toLowerCase(Locale.ROOT) : name;
    }

    /**
     * 读取目标表的新快照，按需加载索引。实际对象为视图等类型时只读取表和列信息。
     *
     * @param context 提供连接和查找范围的操作上下文
     * @param tableName 要精确匹配的表名
     * @param includeIndexes 是否额外查询索引元数据
     * @return 包含实际对象、列、主键和按需加载的索引的快照，表缺失时返回空结构
     */
    public static Snapshot read(OpContext context, String tableName, boolean includeIndexes) {
        TableIdentity requested = identity(context, tableName);
        try {
            DatabaseMetaData metadata = context.getConnection().getMetaData();
            TableMetadata table = findTable(metadata, requested);
            if (table == null) {
                return new Snapshot(requested, null, List.of(), List.of(), List.of());
            }
            TableIdentity actual = new TableIdentity(table.getTableCat(), table.getTableSchem(), table.getTableName());
            List<DatabaseColumnMetadata> columns = rows(metadata.getColumns(actual.catalog(),
                    literalPattern(metadata, actual.schema()), literalPattern(metadata, actual.name()), null),
                    DatabaseColumnMetadata.class).stream()
                    .filter(column -> matches(actual, actual.catalog(), column.getTableSchem(), column.getTableName()))
                    .toList();
            boolean isTable = isTable(table);
            List<PrimaryKeyMetadata> primaryKey = isTable
                    ? context.getDialect().getPrimaryKeysNoCache(actual.catalog(), actual.schema(), actual.name())
                    : List.of();
            List<IndexInfoMetaInfo> indexes = List.of();
            if (isTable && includeIndexes) {
                /*
                 * 仅完整快照需要读取专有注释、生成列和索引，自动补列只按已有列名判断。
                 */
                context.getDialect().completeTableMetadata(table, columns);
                indexes = context.getDialect().getIndexInfosNoCache(actual.catalog(), actual.schema(), actual.name());
            }
            return new Snapshot(actual, table, columns, primaryKey, indexes);
        } catch (SQLException e) {
            throw JdbcHelper.translateSqlException("read DDL metadata for " + requested, null, e, context.getDataSource());
        }
    }

    /**
     * 只查询目标表对象，供查重、删表前检查等无需加载列和键的场景使用。
     *
     * @param context 提供连接和查找范围的操作上下文
     * @param tableName 需要精确查找的表名
     * @return 找到的表或视图元数据，未找到时返回 {@code null}
     */
    public static TableMetadata findTable(OpContext context, String tableName) {
        TableIdentity requested = identity(context, tableName);
        try {
            return findTable(context.getConnection().getMetaData(), requested);
        } catch (SQLException e) {
            throw JdbcHelper.translateSqlException("find table " + requested, null, e, context.getDataSource());
        }
    }

    /**
     * 将目录、模式和表名传入 JDBC 目录查询，并逐一复核驱动返回的对象标识。
     *
     * @param metadata 提供表目录查询和通配符转义规则的 JDBC 元数据对象
     * @param requested 待匹配的表标识
     * @return 唯一匹配的对象，未找到时返回 {@code null}
     * @throws SQLException 读取表目录失败
     * @throws IllegalStateException 同一标识对应多条匹配记录
     */
    private static TableMetadata findTable(DatabaseMetaData metadata, TableIdentity requested) throws SQLException {
        List<TableMetadata> matches = rows(metadata.getTables(requested.catalog(), literalPattern(metadata, requested.schema()),
                literalPattern(metadata, requested.name()), null), TableMetadata.class).stream()
                .filter(table -> matches(requested, table.getTableCat(), table.getTableSchem(), table.getTableName()))
                .toList();
        if (matches.size() > 1) throw new IllegalStateException("Ambiguous table identity: " + requested);
        return matches.isEmpty() ? null : matches.get(0);
    }

    /**
     * 在指定目录和模式内枚举数据库对象，保留调用方提供的表名通配模式。
     *
     * @param context 提供数据库连接、目录和模式的操作上下文
     * @param pattern JDBC 表名匹配模式，为空时不限制表名
     * @param types 需要列出的数据库对象类型数组
     * @return 符合目录、模式、名称和对象类型条件的元数据列表
     */
    public static List<TableMetadata> tables(OpContext context, String pattern, String[] types) {
        TableIdentity scope = identity(context, null);
        try {
            DatabaseMetaData metadata = context.getConnection().getMetaData();
            return rows(metadata.getTables(scope.catalog(), literalPattern(metadata, scope.schema()), pattern, types),
                    TableMetadata.class).stream().filter(table -> inScope(scope, table.getTableCat(), table.getTableSchem())).toList();
        } catch (SQLException e) {
            throw JdbcHelper.translateSqlException("list tables for DDL copy", null, e, context.getDataSource());
        }
    }

    /**
     * 将本次查询得到的表、列和主键替换到原上下文，避免后续操作使用过期数据。
     *
     * @param context 需要更新的操作上下文
     * @param snapshot 本次查表得到的元数据快照
     */
    public static void updateContext(OpContext context, Snapshot snapshot) {
        context.setTableMetadata(snapshot.table()).setDbColumns(snapshot.columns()).setPrimaryKes(snapshot.primaryKey());
    }

    /**
     * 转换 JDBC 目录查询中的模式参数，使百分号和下划线按普通字符匹配。
     *
     * @param metadata 提供当前驱动搜索转义符的 JDBC 元数据对象
     * @param value 需要按原样匹配的名称
     * @return 转义后的 JDBC 匹配模式
     * @throws SQLException 驱动无法提供搜索转义信息
     */
    public static String literalPattern(DatabaseMetaData metadata, String value) throws SQLException {
        String escape = metadata.getSearchStringEscape();
        if (value == null || StrUtil.isEmpty(escape)) {
            return value;
        }
        return value.replace(escape, escape + escape).replace("_", escape + "_").replace("%", escape + "%");
    }

    /**
     * 复核 JDBC 返回的对象是否同时匹配名称和模式范围。
     *
     * @param identity 请求查找的对象标识
     * @param catalog 驱动返回的对象目录
     * @param schema 驱动返回的对象模式
     * @param table 驱动返回的对象名称
     * @return 名称相等且目录与模式符合查询范围时返回 {@code true}
     */
    private static boolean matches(TableIdentity identity, String catalog, String schema, String table) {
        return Objects.equals(identity.name(), table)
                && inScope(identity, catalog, schema);
    }

    /**
     * 判断对象是否属于查询的目录与模式，兼容驱动未返回目录的情况。
     *
     * @param identity 提供查询目录和模式的对象标识
     * @param catalog 驱动返回的对象目录
     * @param schema 驱动返回的对象模式
     * @return 对象属于查询范围时返回 {@code true}
     */
    private static boolean inScope(TableIdentity identity, String catalog, String schema) {
        return (identity.catalog() == null || catalog == null || identity.catalog().equals(catalog))
                && (identity.schema() == null || identity.schema().equals(schema));
    }

    /**
     * 判断 JDBC 对象类型是否表示普通表，兼容驱动的两种表类型名称。
     *
     * @param table 待检查的对象元数据，允许为空
     * @return 存在对象且其类型为普通表时返回 {@code true}
     */
    public static boolean isTable(TableMetadata table) {
        return table != null && ("TABLE".equalsIgnoreCase(table.getTableType())
                || "BASE TABLE".equalsIgnoreCase(table.getTableType()));
    }

    /**
     * 将结果集中的列名映射为元数据对象属性，并在转换完成或失败后关闭结果集。
     *
     * @param <T> 元数据对象类型
     * @param result 待读取且由本方法负责关闭的 JDBC 结果集
     * @param type 元数据对象的运行时类型
     * @return 转换得到的元数据对象列表
     * @throws SQLException 读取或关闭结果集失败
     */
    private static <T> List<T> rows(ResultSet result, Class<T> type) throws SQLException {
        try (result) {
            CopyOptions options = new CopyOptions(true, true, Set.of(), true, false);
            return JdbcResultUtil.readMaps(result).stream().map(row -> BeanUtil.mapToBean(row, type, options))
                    .toList();
        }
    }

    /**
     * 同一次元数据读取返回的目标标识和结构。表缺失时保留请求标识，其余结构为空。
     *
     * @param identity 请求查找或驱动确认的实际对象标识
     * @param table 实际表或视图的元数据，未找到时为 {@code null}
     * @param columns 实际列元数据
     * @param primaryKey 实际主键列元数据
     * @param indexes 实际索引元数据，未请求加载索引时为空列表
     */
    public record Snapshot(TableIdentity identity, TableMetadata table, List<DatabaseColumnMetadata> columns,
                           List<PrimaryKeyMetadata> primaryKey, List<IndexInfoMetaInfo> indexes) {
        /**
         * 判断快照中的目标对象能否按普通表处理。
         *
         * @return 快照对应普通表时返回 {@code true}
         */
        public boolean isTable() {
            return DdlMetadata.isTable(table);
        }
    }
}
