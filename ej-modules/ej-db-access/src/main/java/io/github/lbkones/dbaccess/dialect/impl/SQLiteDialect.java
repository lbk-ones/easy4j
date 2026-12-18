package io.github.lbkones.dbaccess.dialect.impl;

import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.dbaccess.dialect.PageDialect;
import io.github.lbkones.dbaccess.dialect.AbstractDialect;
import io.github.lbkones.dbaccess.dll.SQLiteFieldType;
import io.github.lbkones.dbaccess.dll.op.meta.CatalogMetadata;
import io.github.lbkones.dbaccess.dll.op.meta.DatabaseColumnMetadata;
import io.github.lbkones.dbaccess.dll.op.meta.SchemaMetadata;
import io.github.lbkones.dbaccess.dll.op.meta.TableMetadata;
import io.github.lbkones.pure.text.StrUtil;

import java.sql.Connection;
import java.util.List;

/**
 * SQLite 的分页、日期表达式与列元数据映射。实例只借用本次 ORM 或 DDL 操作的连接，
 * 由上层负责归还。主库的 JDBC 元数据没有独立的目录和模式层次。
 */
public class SQLiteDialect extends AbstractDialect {

    /**
     * 绑定当前操作的连接。
     *
     * @param connection JDBC 连接，仅离线解析列名或生成分页 SQL 时可为空
     */
    public SQLiteDialect(Connection connection) {
        super(connection);
    }

    /**
     * SQLite 以无界文本存储大字符串。
     *
     * @param typeName 可为空的列声明
     * @return 文本大对象及其别名返回真
     */
    @Override
    public boolean isLob(String typeName) {
        return SQLiteFieldType.getFromDataType(typeName) == SQLiteFieldType.TEXT;
    }

    /**
     * 识别手工建表时的 JSON 声明，普通文本无法推断其内容。
     *
     * @param typeName 可为空的数据库类型名
     * @return 显式声明为 JSON 时返回真
     */
    @Override
    public boolean isJson(String typeName) {
        return "JSON".equalsIgnoreCase(typeName);
    }

    /**
     * 复用字段类型索引读取 JDBC 类型。
     *
     * @param typeName 可带井号和列宽的类型名，允许为空
     * @return 首选 Java 类型，未识别时返回 null
     */
    @Override
    public Class<?> getJavaClassByTypeNameAndDbType(String typeName) {
        return resolveJavaType(typeName, SQLiteFieldType::getFromDataType);
    }

    /**
     * Xerial JDBC 将 DECIMAL(p,s) 的列宽报告为 p+s。恢复总位数供预览和复制共用，
     * 避免每次复制都额外增加一次小数位数。
     *
     * @param table 当前快照的表元数据
     * @param columns 本次新读取的列，原地修正定点数宽度
     */
    @Override
    public void completeTableMetadata(TableMetadata table, List<DatabaseColumnMetadata> columns) {
        for (DatabaseColumnMetadata column : columns) {
            Integer scale = column.getDecimalDigits();
            if (SQLiteFieldType.getFromDataType(column.getTypeName()) == SQLiteFieldType.DECIMAL
                    && scale != null && scale > 0 && column.getColumnSize() > scale) {
                column.setColumnSize(column.getColumnSize() - scale);
            }
        }
    }

    /**
     * 将从一开始的页码转换为行偏移量，使用长整型避免乘法溢出。
     *
     * @param sql 待分页的完整查询
     * @param page 已验证的页码与每页行数
     * @return 追加 LIMIT 和 OFFSET 的查询
     */
    @Override
    public String getPageSql(String sql, Page<?> page) {
        return PageDialect.LIMIT_OFFSET.getPageSql(sql, page);
    }

    /**
     * 将日期文本交给 SQLite 内置函数解析，保留空白输入。
     *
     * @param str 日期时间文本，可为空
     * @return 日期时间表达式或原空值
     */
    @Override
    public String strConvertToDate(String str) {
        return StrUtil.isBlank(str) ? str : "datetime('" + str.replace("'", "''") + "')";
    }

    /**
     * 提供数据库当前时间表达式。
     *
     * @return 可用于列默认值的关键字
     */
    @Override
    public String getDefaultDateTime() {
        return "current_timestamp";
    }

    /**
     * 采用 SQLite JDBC 的无目录模型，避免发送其他产品的目录查询。
     *
     * @return 空目录列表
     */
    @Override
    public List<CatalogMetadata> getCataLogs() {
        return List.of();
    }

    /**
     * SQLite JDBC 在默认连接下直接按表名枚举对象。
     *
     * @param catLog 兼容通用接口的目录参数，允许为空
     * @return 空模式列表
     */
    @Override
    public List<SchemaMetadata> getSchemas(String catLog) {
        return List.of();
    }
}
