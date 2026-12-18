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
package io.github.lbkones.dbaccess.dll.op.impl.sc;

import io.github.lbkones.dbaccess.dialect.DatabaseVariants;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.core.LogUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.dbaccess.dialect.DialectFactory;
import io.github.lbkones.dbaccess.dialect.Dialect;
import io.github.lbkones.dbaccess.dll.DDLFieldInfo;
import io.github.lbkones.dbaccess.dll.DDLTableInfo;
import io.github.lbkones.dbaccess.dll.idx.DDLIndexInfo;
import io.github.lbkones.dbaccess.dll.op.DdlConnections;
import io.github.lbkones.dbaccess.dll.op.DdlMetadata;
import io.github.lbkones.dbaccess.dll.op.DdlPlanner;
import io.github.lbkones.dbaccess.dll.op.TableIdentity;
import io.github.lbkones.dbaccess.dll.op.OpContext;
import io.github.lbkones.dbaccess.dll.op.OpSelector;
import io.github.lbkones.dbaccess.dll.op.api.OpSqlCommands;
import io.github.lbkones.dbaccess.dll.op.impl.mp.DataSourceMetaInfoParse;
import io.github.lbkones.dbaccess.dll.op.meta.DatabaseColumnMetadata;
import io.github.lbkones.dbaccess.dll.op.meta.TableMetadata;

import io.github.lbkones.dbaccess.helper.DDlHelper;
import io.github.lbkones.dbaccess.helper.JdbcHelper;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

import javax.sql.DataSource;

import java.io.IOException;
import java.sql.*;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 提供各数据库共用的 DDL 执行、自动建表补列、跨数据源结构复制和列存在性检查。
 */
@Getter
@Slf4j
public abstract class AbstractOpSqlCommands implements OpSqlCommands {

    /**
     * 匹配 DDL 渲染器使用的字面量、标识符和 SQL 注释。引号成对转义时会匹配为相邻片段。
     * 最后一项捕获这些片段以外的连续空白。
     */
    private static final Pattern DDL_LOG_TOKENS = Pattern.compile(
            "'[^']*+'|\"[^\"]*+\"|`[^`]*+`|\\[[^\\]]*+\\]"
                    + "|/\\*[\\s\\S]*?\\*/|--[^\\r\\n]*+\\R?|(\\s++)");

    /**
     * 记录当前命令所使用的数据库连接和表模型。批量复制会创建独立上下文。
     */
    OpContext opContext;

    /**
     * 声明这组通用命令可以用于任意已有方言上下文。
     *
     * @param opContext 候选数据库的操作上下文
     * @return 始终返回 {@code true}
     */
    @Override
    public boolean match(OpContext opContext) {
        return true;
    }

    /**
     * 绑定后续命令使用的资源和表结构。
     *
     * @param opContext 包含连接、方言和表信息的操作上下文
     */
    @Override
    public void setOpContext(OpContext opContext) {
        this.opContext = opContext;
    }

    /**
     * 在当前实例持有的独立连接上执行 DDL。连接在实例关闭时统一释放。
     *
     * @param segment 待执行的 DDL 文本，空白时直接返回
     */
    @Override
    public void exeDDLStr(String segment) {
        execute(opContext.getConnection(), opContext.getDataSource(), segment, false, true);
    }

    /**
     * 检查上下文中存在可读写的普通表和已读取的列信息。
     *
     * @param dict 保留的动态数据参数，本方法仅检查表及列元数据
     * @return 上下文中的实际列元数据
     */
    public List<DatabaseColumnMetadata> checkDynamic(Map<String, Object> dict) {
        OpContext opContext1 = this.getOpContext();
        /*
         * 缺少表元数据时无法继续检查列定义。
         */
        TableMetadata tableMetadata = opContext1.getTableMetadata();
        if (null == tableMetadata) {
            throw EasyException.wrap(BusCode.A00060, opContext1.getTableName());
        }
        /*
         * 动态读写入口要求实际对象为普通表。
         */
        String tableType = tableMetadata.getTableType();
        if (!DdlMetadata.isTable(tableMetadata)) {
            throw EasyException.wrap(BusCode.A00047, tableType);
        }
        List<DatabaseColumnMetadata> dbColumns = opContext1.getDbColumns();
        CheckUtils.notNull(dbColumns, "dbColumns");

        String tableName = opContext1.getTableName();
        CheckUtils.notNull(tableName, "tableName");

        return dbColumns;
    }

    /**
     * 使用调用方提供的连接执行 DDL，并在通过事务检查后按参数决定是否关闭该连接。
     *
     * @param newConnection     候选 DDL 连接，传入空值时跳过执行，处于业务事务时拒绝使用
     * @param segment           待执行的 DDL 文本
     * @param isCloseConnection 执行辅助工具是否负责释放传入连接
     */
    @Override
    public void exeDDLStr(Connection newConnection, String segment, boolean isCloseConnection) {
        execute(newConnection, opContext.getDataSource(), segment, isCloseConnection,
                newConnection == opContext.getConnection());
    }

    /**
     * 在调用会启用自动提交的 DDL 辅助工具前，检查连接是否由 Spring 事务绑定或由调用方控制事务。
     * 空连接和空白语句直接跳过。
     *
     * @param connection 候选 JDBC 连接
     * @param dataSource 用于检查 Spring 事务绑定及转换 SQL 异常的数据源
     * @param segment    待执行的 DDL 脚本
     * @param close      是否由 DDL 执行辅助工具关闭连接
     * @param owned      该连接是否由 DDL 路径独立获取
     * @throws IllegalStateException 连接绑定到 Spring 事务，或外部连接关闭了自动提交
     */
    private void execute(Connection connection, DataSource dataSource, String segment, boolean close, boolean owned) {
        if (connection == null || StrUtil.isBlank(segment)) return;
        try {
            if (DdlConnections.isTransactionBound(connection, dataSource) || (!owned && !connection.getAutoCommit())) {
                throw new IllegalStateException("DDL requires a connection outside the caller's transaction");
            }
            DDlHelper.execDDL(connection, StrUtil.addSuffixIfNot(segment.trim(), SP.SEMICOLON), null, close);
        } catch (SQLException e) {
            throw JdbcHelper.translateSqlException("execute DDL", segment, e, dataSource);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * 按实际存在的数据库列整理参数值、列名和 SQL 占位符。
     *
     * @param dict         按输入字段名组织的参数值映射
     * @param dbColumnNmes 当前数据库已存在的列名列表
     * @param objects      要追加参数值的结果列表
     * @param fieldNames   要追加匹配字段名的结果列表
     * @param zwf          要追加占位符的结果列表
     */
    private static void prepare(Map<String, Object> dict, List<String> dbColumnNmes, List<Object> objects, List<String> fieldNames, List<String> zwf) {
        Set<String> keys = dict.keySet();
        for (String key : keys) {
            String key2 = StrUtil.toUnderlineCase(key);
            if (!dbColumnNmes.contains(key2)) {
                if (!dbColumnNmes.contains(key2.toUpperCase())) {
                    if (!dbColumnNmes.contains(key2.toLowerCase())) {
                        continue;
                    }
                }
            }
            Object o = dict.get(key);
            if (o == null) {
                o = dict.get(key2);
                if (o == null) {
                    o = dict.get(key2.toUpperCase());
                    if (o == null) {
                        o = dict.get(key2.toLowerCase());
                    }
                }
            }

            objects.add(o);
            fieldNames.add(key2);
            zwf.add(SP.QUESTION_MARK);
        }
    }

    /**
     * 根据上下文中的实体或表模型生成自动建表、补列脚本。实际执行前记录库类型、表名和单行 SQL。
     *
     * @param isExe 为 {@code true} 时执行生成的脚本
     * @return 生成的脚本，字段为空时返回空字符串，没有结构变化时为 {@code null}
     */
    @Override
    public String autoDDLByJavaClass(boolean isExe) {
        OpContext context = getOpContext();
        DDLTableInfo table = context.getDdlTableInfo();
        CheckUtils.notNull(table, "ddlTableInfo");
        if (ListTs.isEmpty(table.getFieldInfoList())) return "";
        String sql = DdlPlanner.automaticSql(context);
        if (isExe && StrUtil.isNotBlank(sql)) {
            if (log.isInfoEnabled()) {
                log.info(LogUtil.prefix() + "execute dynamic DDL，db type is {}，table name is {}，DDL is {}",
                        context.getDbType(), table.getTableName(), compactDdlForLog(sql));
            }
            exeDDLStr(sql);
        }
        return sql;
    }

    /**
     * 将 DDL 的排版空白压缩为单个空格，保留字面量和标识符中的内容，并转义片段内的换行。
     *
     * @param sql 自动 DDL 生成的非空脚本
     * @return 保留语句分隔符的单行日志文本
     */
    private static String compactDdlForLog(String sql) {
        return DDL_LOG_TOKENS.matcher(sql).replaceAll(token -> {
            if (token.group(1) != null) {
                return SP.SPACE;
            }
            return Matcher.quoteReplacement(token.group().replace("\r", "\\r").replace("\n", "\\n"));
        }).trim();
    }

    /**
     * 返回历史逻辑用于描述表名大小写处理的方言标记。
     *
     * @param dbType 需要查询的数据库类型
     * @return 对应的大小写标记，未识别时返回空字符串
     */
    public String getTableNameUpperOrLower(String dbType) {
        dbType = DatabaseVariants.baseType(dbType);
        String caseStr = "";
        if (StrUtil.equals(dbType, DbType.ORACLE.getDb())) {
            caseStr = "upper";
        } else if (StrUtil.equals(dbType, DbType.MYSQL.getDb())) {
            caseStr = "unknown";
        } else if (StrUtil.equals(dbType, DbType.H2.getDb())) {
            caseStr = "upper";
        } else if (StrUtil.equals(dbType, DbType.DB2.getDb())) {
            caseStr = "upper";
        } else if (StrUtil.equals(dbType, DbType.POSTGRE_SQL.getDb())) {
            caseStr = "lower";
        } else if (StrUtil.equals(dbType, DbType.SQL_SERVER.getDb())) {
            /*
             * SQL Server 返回历史调用方识别的专用大小写标记。
             */
            caseStr = "unknown2";
        }
        return caseStr;
    }

    /**
     * 按表名模式读取源表结构，并依据目标方言生成脚本。
     * 指定目标数据源时单独打开目标连接，脚本生成完成后再按配置执行并关闭连接。
     *
     * @param tablePrefix  用于筛选源表的 JDBC 名称匹配模式数组，留空时枚举全部匹配类型的表
     * @param tableType    需要复制的对象类型，留空时选择普通表
     * @param copyDbConfig 目标数据源、模式、命名和执行选项，为空时只从源上下文生成 SQL
     * @return 逐表生成的 DDL 脚本列表
     */
    @Override
    public List<String> copyDataSourceDDL(String[] tablePrefix, String[] tableType, CopyDbConfig copyDbConfig) {
        String[] types = ListTs.isEmpty(tableType) ? new String[]{"TABLE", "BASE TABLE"} : tableType;
        List<TableMetadata> sourceTables = new ArrayList<>();
        for (String pattern : ListTs.isEmpty(tablePrefix) ? new String[]{null} : tablePrefix) {
            sourceTables.addAll(DdlMetadata.tables(opContext, pattern, types));
        }
        if (copyDbConfig == null) {
            return renderCopy(sourceTables, copyContext(opContext.getDataSource(), opContext.getConnection(),
                    opContext.getSchema()), null);
        }
        DataSource target = copyDbConfig.getDataSource();
        CheckUtils.notNull(target, "copy dataSource");
        try (Connection connection = DdlConnections.open(target)) {
            OpContext targetContext = copyContext(target, connection, copyDbConfig.getSchema());
            List<String> scripts = renderCopy(sourceTables, targetContext, copyDbConfig);
            if (copyDbConfig.isExe() && !scripts.isEmpty()) {
                execute(connection, target, String.join("\n", scripts), false, true);
            }
            return scripts;
        } catch (SQLException e) {
            throw JdbcHelper.translateSqlException("copyDataSourceDDL", null, e, target);
        }
    }

    /**
     * 在指定连接上建立复制专用上下文，独立解析该连接的方言、版本和有效模式。
     *
     * @param dataSource 连接所属的数据源
     * @param connection 该复制上下文使用的源或目标连接
     * @param schema     指定模式，留空时使用连接默认模式
     * @return 与当前实例上下文独立的复制上下文
     */
    private OpContext copyContext(DataSource dataSource, Connection connection, String schema) {
        Dialect dialect = DialectFactory.get(connection);
        try {
            OpContext context = new OpContext().setConnection(connection).setDataSource(dataSource)
                    .setConnectionCatalog(connection.getCatalog()).setConnectionSchema(connection.getSchema())
                    .setDialect(dialect).setDbType(dialect.getDbType()).setDbVersion(dialect.getProductVersion())
                    .setOpConfig(opContext.getOpConfig());
            return context.setSchema(DdlMetadata.schema(context, schema));
        } catch (SQLException e) {
            throw JdbcHelper.translateSqlException("initialize DDL copy", null, e, dataSource);
        }
    }

    /**
     * 去重源表，按前后缀计算目标名称，并对最终目标标识做冲突和存在性检查。
     * 源表结构按源方言读取，输出按目标方言生成；复制期间使用独立上下文。
     *
     * @param sourceTables 由筛选条件得到的源数据库对象
     * @param target       用于目标查重及生成 SQL 的复制上下文
     * @param config       复制命名和转义选项，为空时按源方言导出
     * @return 需要生成的各表脚本
     * @throws IllegalArgumentException 多个源表映射到同一个目标标识
     */
    private List<String> renderCopy(List<TableMetadata> sourceTables, OpContext target, CopyDbConfig config) {
        List<String> scripts = new ArrayList<>();
        Set<TableIdentity> visited = new HashSet<>();
        Set<TableIdentity> destinations = new HashSet<>();
        for (TableMetadata sourceTable : sourceTables) {
            String sourceName = sourceTable.getTableName();
            TableIdentity sourceIdentity = new TableIdentity(sourceTable.getTableCat(), sourceTable.getTableSchem(), sourceName);
            if (!visited.add(sourceIdentity)) continue;
            String name = config == null ? sourceName : StrUtil.nullToEmpty(config.getTablePrefix()) + sourceName
                                                        + StrUtil.nullToEmpty(config.getTableSuffix());
            boolean forceEscape = config != null && config.isEscapeTableName();
            String targetName = target.getOpConfig().escapeCn(name, target.getConnection(), forceEscape);
            if (!destinations.add(DdlMetadata.identity(target, targetName))) {
                throw new IllegalArgumentException("Multiple source tables map to " + targetName);
            }
            if (config != null && DdlMetadata.findTable(target, targetName) != null) {
                continue;
            }

            OpContext source = copyContext(opContext.getDataSource(), opContext.getConnection(), opContext.getSchema());
            source.setConnectionCatalog(sourceTable.getTableCat());
            String sourceSchema = DbType.MYSQL.getDb().equals(source.getBaseDbType())
                    ? sourceTable.getTableCat() : sourceTable.getTableSchem();
            source.setSchema(source.getOpConfig().escapeCn(sourceSchema, source.getConnection(), true));
            DataSourceMetaInfoParse parser = new DataSourceMetaInfoParse(opContext.getDataSource(), sourceName, source);
            parser.setCopyTargetDbType(target.getDbType());
            DDLTableInfo table = parser.parse();
            if (ListTs.isEmpty(table.getFieldInfoList())) continue;

            table.setTableName(targetName).setSchema(target.getSchema()).setIfNotExists(true)
                    .setEscapeTableName(forceEscape).setDbType(target.getDbType()).setDbVersion(target.getDbVersion());
            for (DDLFieldInfo field : table.getFieldInfoList()) {
                field.setSource("1");
                field.setTableName(targetName);
                field.setSchema(target.getSchema());
                field.setDbType(target.getDbType());
                field.setDbVersion(target.getDbVersion());
            }
            for (DDLIndexInfo index : table.getDdlIndexInfoList()) {
                index.setSchema(target.getSchema()).setTableName(targetName);
                if (config != null && (!name.equals(sourceName) || !Objects.equals(source.getDbType(), target.getDbType()))) {
                    index.setName(null);
                }
            }
            target.setTableName(targetName).setDdlTableInfo(table);
            scripts.add(DdlPlanner.script(DdlPlanner.createStatements(OpSelector.selectOpCreateTable(target))));
        }
        return scripts;
    }

    /**
     * 查询当前表最新的列元数据，按方言和列名配置匹配指定字段。
     *
     * @param ddlFieldInfo 提供要查找的列名的字段定义
     * @return 当前表存在该列时返回 {@code true}
     */
    @Override
    public boolean theColumnIsExists(DDLFieldInfo ddlFieldInfo) {
        OpContext context = getOpContext();
        CheckUtils.notNull(context.getTableName(), "tableName");
        DdlMetadata.Snapshot snapshot = DdlMetadata.read(context, context.getTableName(), false);
        DdlMetadata.updateContext(context, snapshot);
        String name = DdlMetadata.columnName(context, ddlFieldInfo.getName());
        return snapshot.columns().stream().anyMatch(column -> column.getColumnName().equals(name));
    }
}
