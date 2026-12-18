package io.github.lbkones.dbaccess.dialect.impl;

import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.dbaccess.dialect.PageDialect;
import io.github.lbkones.dbaccess.dll.FieldType;
import io.github.lbkones.dbaccess.jdbc.SQL;
import io.github.lbkones.dbaccess.dll.op.meta.DatabaseColumnMetadata;
import io.github.lbkones.dbaccess.dll.op.meta.IndexInfoMetaInfo;
import io.github.lbkones.dbaccess.dll.op.meta.PrimaryKeyMetadata;
import io.github.lbkones.dbaccess.dll.op.meta.TableMetadata;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.StrUtil;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * 提供 MySQL 协议下分布式表共享的分页及 JDBC 元数据补全。
 * 具体方言提供自己的字段类型。实例仅用于本次借用的连接，由调用方负责归还。
 */
abstract class AbstractDistributedMysqlDialect extends MysqlDialect {

    /*
     * 驱动没有暴露分布式自增标记。只匹配服务端规范化后的 BIGINT 列声明，排除注释中的同名文本。
     */
    private static final Pattern AUTO_COLUMN = Pattern.compile(
            "(?im)^[ \\t]*`((?:``|[^`])*)` +bigint(?:\\(\\d+\\))? +not null +auto_increment\\b");

    private static final Set<String> KEYWORDS = Set.of("aggregate", "bitmap", "buckets", "distributed",
            "distribution", "duplicate", "engine", "hash", "olap", "properties", "rank", "replace", "string");

    /*
     * 信息模式的结构固定，仅目录与表名随调用变化，提前构造模板并在每次查询时绑定这两个值。
     */
    private static final String MODEL_KEYS = new SQL().SELECT("COLUMN_NAME")
            .FROM("information_schema.columns")
            .WHERE("TABLE_SCHEMA = ?", "TABLE_NAME = ?", "COLUMN_KEY IN ('PRI', 'UNI')")
            .ORDER_BY("ORDINAL_POSITION").toString();
    private static final String TABLE_COMMENT = new SQL().SELECT("TABLE_COMMENT")
            .FROM("information_schema.tables")
            .WHERE("TABLE_SCHEMA = ?", "TABLE_NAME = ?").toString();

    private final Function<String, ? extends FieldType> fieldType;

    /**
     * 复用 MySQL 的连接和标识符规则，并保留产品对列类型的解释。
     *
     * @param connection 当前 JDBC 连接
     * @param fieldType 按产品类型名或驱动别名查询枚举项
     */
    protected AbstractDistributedMysqlDialect(Connection connection,
                                             Function<String, ? extends FieldType> fieldType) {
        super(connection);
        this.fieldType = fieldType;
    }

    /**
     * 分布式自增值不保证连续，不能使用 MySQL 驱动推算出的生成键回填实体。
     *
     * @return 始终返回假
     */
    @Override
    public boolean supportsGeneratedKeys() {
        return false;
    }

    /**
     * 对分析库的表模型、分桶等专用关键字补充反引号。
     *
     * @param name 已按 ORM 或 DDL 策略转换的名称，可为空
     * @return 可放入 SQL 的标识符
     */
    @Override
    public String escape(String name) {
        if (name != null && KEYWORDS.contains(name.toLowerCase(Locale.ROOT))) return forceEscape(name);
        return super.escape(name);
    }

    /**
     * 使用两种产品共同支持的 LIMIT 和 OFFSET，使用长整数计算深分页偏移。
     *
     * @param sql 尚未分页的查询
     * @param page 从第一页起算的分页请求
     * @return 保留原查询条件和排序的分页 SQL
     */
    @Override
    public String getPageSql(String sql, Page<?> page) {
        return PageDialect.LIMIT_OFFSET.getPageSql(sql, page);
    }

    /**
     * 按列顺序恢复唯一键模型和主键模型，排除仅用于排序的 DUP 键。
     *
     * @param catalog MySQL 协议中的数据库名，未指定时使用连接默认库
     * @param schema 显式指定的数据库名，优先于连接目录
     * @param tableName 去除反引号的表名
     * @return 实际唯一键列，明细表返回空列表
     * @throws SQLException 元数据不可读取
     */
    @Override
    public List<PrimaryKeyMetadata> getPrimaryKeysNoCache(String catalog, String schema, String tableName)
            throws SQLException {
        String database = StrUtil.blankToDefault(schema, catalog);
        if (StrUtil.isBlank(database)) database = connection.getCatalog();
        List<PrimaryKeyMetadata> keys = ListTs.newList();
        try (var statement = connection.prepareStatement(MODEL_KEYS)) {
            statement.setString(1, database);
            statement.setString(2, tableName);
            try (var result = statement.executeQuery()) {
                while (result.next()) {
                    PrimaryKeyMetadata key = new PrimaryKeyMetadata();
                    key.setTableCat(database);
                    key.setTableName(tableName);
                    key.setColumnName(result.getString(1));
                    key.setPkName("PRIMARY");
                    key.setKeySeq((short) (keys.size() + 1));
                    keys.add(key);
                }
            }
        }
        return keys;
    }

    /**
     * 两种分析库的 SHOW INDEX 不提供可转换为整数的键序，部分驱动甚至返回空索引。
     * 直接按名称读取单列二级索引，避免驱动将空字符串转为数字或误报唯一约束。
     *
     * @param catalog 数据库目录，允许为空
     * @param schema 显式指定的数据库名，优先于目录
     * @param tableName 实际表名
     * @return 不含模型键的普通索引
     * @throws SQLException 当前连接无法读取索引
     */
    @Override
    public List<IndexInfoMetaInfo> getIndexInfosNoCache(String catalog, String schema, String tableName)
            throws SQLException {
        String database = StrUtil.blankToDefault(schema, catalog);
        String table = StrUtil.isBlank(database)
                ? forceEscape(tableName) : forceEscape(database) + "." + forceEscape(tableName);
        List<IndexInfoMetaInfo> indexes = ListTs.newList();
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery(SQL.of("SHOW INDEX FROM").LAST(table).toString())) {
            while (rows.next()) {
                IndexInfoMetaInfo index = new IndexInfoMetaInfo();
                index.setTableCat(database);
                index.setTableName(tableName);
                index.setIndexName(rows.getString("Key_name"));
                index.setColumnName(rows.getString("Column_name"));
                index.setNonUnique(true);
                index.setType(DatabaseMetaData.tableIndexOther);
                index.setOrdinalPosition((short) 1);
                indexes.add(index);
            }
        }
        return indexes;
    }

    /**
     * 补齐 MySQL 驱动遗漏的表注释、自增标志和布尔列类型。只有完整快照需要这些额外查询。
     *
     * @param table 当前快照中已按目录和表名确认的表
     * @param columns 当前表的 JDBC 列定义
     * @throws SQLException 元数据查询失败
     */
    @Override
    public void completeTableMetadata(TableMetadata table, List<DatabaseColumnMetadata> columns) throws SQLException {
        String database = StrUtil.blankToDefault(table.getTableCat(), connection.getCatalog());
        if (StrUtil.isBlank(table.getRemarks())) {
            try (var statement = connection.prepareStatement(TABLE_COMMENT)) {
                statement.setString(1, database);
                statement.setString(2, table.getTableName());
                try (var rows = statement.executeQuery()) {
                    if (rows.next()) table.setRemarks(rows.getString(1));
                }
            }
        }
        for (DatabaseColumnMetadata column : columns) {
            if ("BIT".equalsIgnoreCase(column.getTypeName()) && column.getColumnSize() == 1) {
                column.setTypeName(fieldType.apply("BOOLEAN").getFieldType());
            }
            if ("TEXT".equalsIgnoreCase(column.getTypeName())) {
                column.setTypeName(fieldType.apply(column.getTypeName()).getFieldType());
            }
        }
        if (columns.stream().noneMatch(column -> "BIGINT".equalsIgnoreCase(column.getTypeName()))) return;
        String sql = SQL.of("SHOW CREATE TABLE")
                .LAST(forceEscape(database) + "." + forceEscape(table.getTableName())).toString();
        try (var statement = connection.createStatement(); var rows = statement.executeQuery(sql)) {
            if (rows.next()) {
                var autoColumn = AUTO_COLUMN.matcher(rows.getString(2));
                if (autoColumn.find()) {
                    String name = autoColumn.group(1).replace("``", "`");
                    columns.stream().filter(column -> name.equals(column.getColumnName()))
                            .forEach(column -> column.setIsAutoincrement("YES"));
                }
            }
        }
    }

    /**
     * 兼容驱动对长文本和布尔类型的不同报告方式。
     *
     * @param typeName JDBC 类型名，可附带井号分隔的列宽
     * @return 复制表结构时使用的 Java 类型，未知类型返回空值
     */
    @Override
    public Class<?> getJavaClassByTypeNameAndDbType(String typeName) {
        String name = ListTs.get(StrUtil.splitFields(typeName, "#"), 0);
        /*
         * 只有单比特列可按布尔值反向映射，其他 BIT 元数据沿用基础协议的二进制类型。
         */
        if ("BIT".equalsIgnoreCase(name) && !"BIT#1".equalsIgnoreCase(typeName)) {
            return super.getJavaClassByTypeNameAndDbType(typeName);
        }
        FieldType type = fieldType.apply(name);
        return type == null ? super.getJavaClassByTypeNameAndDbType(typeName) : type.preferredJavaType();
    }

    /**
     * 根据产品枚举识别需要作为长文本复制的 JDBC 类型。
     *
     * @param typeName JDBC 列类型名
     * @return 是否按长文本复制
     */
    @Override
    public boolean isLob(String typeName) {
        return fieldType.apply(typeName) == fieldType.apply("STRING");
    }

    /**
     * 根据产品枚举识别 JSON 列。
     *
     * @param typeName JDBC 列类型名，可为空
     * @return 类型属于当前产品的 JSON 时返回真
     */
    @Override
    public boolean isJson(String typeName) {
        return fieldType.apply(typeName) == fieldType.apply("JSON");
    }
}
