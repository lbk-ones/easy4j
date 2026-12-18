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

import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.dbaccess.TempDataSource;
import io.github.lbkones.dbaccess.dialect.DialectFactory;
import io.github.lbkones.dbaccess.dialect.Dialect;
import io.github.lbkones.dbaccess.dll.DDLTableInfo;
import io.github.lbkones.dbaccess.dll.op.api.OpDdlAlter;
import io.github.lbkones.dbaccess.dll.op.api.OpDdlCreateTable;
import io.github.lbkones.dbaccess.dll.op.api.OpSqlCommands;
import io.github.lbkones.dbaccess.dll.op.impl.mp.DataSourceMetaInfoParse;
import io.github.lbkones.dbaccess.dll.op.impl.mp.JavaClassMetaInfoParse;
import io.github.lbkones.dbaccess.dll.op.impl.mp.ModelMetaInfoParse;
import io.github.lbkones.dbaccess.helper.JdbcHelper;
import io.github.lbkones.dbaccess.orm.AccessConfig;
import io.github.lbkones.dbaccess.orm.AccessUtils;
import lombok.EqualsAndHashCode;
import lombok.Getter;

import javax.sql.DataSource;

import jakarta.validation.constraints.NotNull;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * 动态 DDL 的入口，负责根据 Java 实体、表模型或数据库元数据建立操作上下文。
 * 实例持有独立的 JDBC 连接，可在同一次使用中多次查询和执行。使用结束后应调用 {@link #close()}，或通过带资源的 try 语句自动关闭。
 *
 * @author bokun.li
 */
@EqualsAndHashCode(callSuper = true)
@Getter
public class DynamicDDL extends AbstractCombinationOp {

    /**
     * 提供独立 JDBC 连接的数据源。业务事务仍使用其原有连接。
     */
    private final DataSource dataSource;

    /**
     * 目标模式。实体模式留空时采用连接默认值，显式模型也可以提供模式。
     */
    private String schema;

    /**
     * 用于解析期望结构的 Java 实体类型，按模型或 JDBC 创建时可以为空。
     */
    private Class<?> domainClass;

    /**
     * 从实体、显式模型或数据库元数据获得的表模型。
     */
    private DDLTableInfo ddlTableInfo;

    /**
     * 当前实例持有的操作上下文，包含该实例使用的 JDBC 连接。
     */
    private OpContext opContext;

    /**
     * 用于标识符命名、方言渲染和执行选项的配置。
     */
    private OpConfig opConfig;
    /**
     * 记录实例是否已关闭，防止关闭后再初始化连接。
     */
    private boolean closed;


    /**
     * 从 Java 实体解析表名、列、主键和索引，并读取目标表的当前元数据。
     *
     * @param dataSource 用于获取独立 DDL 连接的数据源
     * @param schema 目标模式，留空时使用连接的默认模式
     * @param domainClass 用于建立期望表结构的实体类
     */
    public DynamicDDL(@NotNull DataSource dataSource, String schema, @NotNull Class<?> domainClass) {
        CheckUtils.notNull(domainClass, "DynamicDDL domainClass");
        CheckUtils.notNull(dataSource, "DynamicDDL dataSource");
        this.dataSource = dataSource;
        this.schema = schema;
        this.domainClass = domainClass;
        initialize(() -> new JavaClassMetaInfoParse(getContext()).parse());
    }

    /**
     * 使用调用方提供的表模型，并按目标数据库方言补齐上下文。
     *
     * @param dataSource 用于获取独立 DDL 连接的数据源
     * @param schema 显式指定的目标模式，留空时依次采用模型模式和连接默认模式
     * @param ddlTableInfo 包含表名、字段和索引定义的期望表模型
     */
    public DynamicDDL(@NotNull DataSource dataSource, String schema, @NotNull DDLTableInfo ddlTableInfo) {
        CheckUtils.notNull(dataSource, "DynamicDDL dataSource");
        CheckUtils.notNull(ddlTableInfo, "DynamicDDL ddlTableInfo");
        this.dataSource = dataSource;
        this.schema = StrUtil.blankToDefault(schema, ddlTableInfo.getSchema());
        this.ddlTableInfo = ddlTableInfo;
        initialize(() -> new ModelMetaInfoParse(ddlTableInfo, getContext()).parse());
    }

    /**
     * 从数据库读取指定表的结构，用于生成该表的 DDL。
     *
     * @param dataSource 待读取的数据库数据源
     * @param tableName 当前模式中的表名
     */
    public DynamicDDL(@NotNull DataSource dataSource, String tableName) {
        CheckUtils.notNull(dataSource, "DynamicDDL dataSource");
        CheckUtils.notNull(tableName, "DynamicDDL tableName");
        this.dataSource = dataSource;
        initialize(() -> new DataSourceMetaInfoParse(dataSource, tableName, getContext()).parse());
    }

    /**
     * 只初始化连接和方言，供批量复制、直接执行 DDL 等无需预先指定表模型的操作使用。
     *
     * @param dataSource 用于获取独立连接的数据源
     */
    public DynamicDDL(@NotNull DataSource dataSource) {
        CheckUtils.notNull(dataSource, "DynamicDDL dataSource");
        this.dataSource = dataSource;
        this.ddlTableInfo = null;
        getContext();
    }

    /**
     * 根据 JDBC 连接参数创建临时数据源，并将表名写入操作上下文。
     *
     * @param driverClassName JDBC 驱动类的全限定名
     * @param url JDBC 连接地址
     * @param user 数据库用户名
     * @param password 数据库密码
     * @param tableName 后续操作使用的表名
     */
    public DynamicDDL(String driverClassName, String url, String user, String password, String tableName) {
        this.dataSource = new TempDataSource(driverClassName, url, user, password);
        this.ddlTableInfo = null;
        OpContext context = getContext();
        context.setTableName(tableName);
    }

    /**
     * 执行指定的表模型解析器，并保存解析得到的模型和有效表名。
     * 解析异常时关闭已建立的连接，再将原异常传给调用方。
     *
     * @param parser 按当前上下文加载表模型的函数
     */
    private void initialize(Supplier<DDLTableInfo> parser) {
        try {
            this.ddlTableInfo = parser.get();
            this.opContext.setDdlTableInfo(this.ddlTableInfo).setTableName(this.ddlTableInfo.getTableName());
        } catch (RuntimeException | Error e) {
            close();
            throw e;
        }
    }

    /**
     * 更新操作选项，同时同步到已经初始化的上下文。
     *
     * @param opConfig 新的操作选项，传入空值时使用默认配置
     */
    public void setOpConfig(OpConfig opConfig) {
        this.opConfig = opConfig == null ? new OpConfig() : opConfig;
        if (opContext != null) {
            opContext.setOpConfig(this.opConfig);
        }
    }

    /**
     * 从数据库重新读取目标表，将其与当前期望模型比较。
     * 方言渲染使用字段副本，预览不会执行 DDL，也不会改写调用方的字段定义。
     *
     * @return 包含期望结构、实际结构、差异类型、风险和可生成 SQL 的预览结果
     * @throws IllegalStateException 实例已关闭，或缺少包含字段的期望模型
     */
    public DdlPlan preview() {
        return DdlPlanner.preview(getContext());
    }

    /**
     * 根据当前上下文选择用于新增、删除或重命名字段的方言实现。
     *
     * @return 当前数据库的表结构变更操作对象
     */
    @Override
    public OpDdlAlter getOpDdlAlter() {
        return OpSelector.selectOpDdlAlter(this.getContext());
    }

    /**
     * 获取执行 DDL、自动建表补列和批量复制表结构的操作对象。
     *
     * @return 绑定了当前上下文的 SQL 命令对象
     */
    @Override
    public OpSqlCommands getOpSqlCommands() {
        return OpSelector.selectOpSqlCommands(getContext());
    }

    /**
     * 根据当前数据库方言选择建表语句生成器。
     *
     * @return 用于生成建表、注释和索引语句的操作对象
     */
    @Override
    public OpDdlCreateTable getOpDdlCreateTable() {
        return OpSelector.selectOpCreateTable(this.getContext());
    }


    /**
     * 取得实例持有的操作上下文，必要时初始化。
     *
     * @return 包含连接、方言、目标模式及表模型的上下文
     * @throws IllegalStateException 当前实例已经关闭
     */
    @Override
    public OpContext getContext() {
        if (closed) {
            throw new IllegalStateException("DynamicDDL is closed");
        }
        if (this.opContext == null) {
            this.opContext = initContext();
        }
        return this.opContext;
    }

    /**
     * 打开独立连接，读取连接目录和模式并确定方言，随后建立 DDL 操作上下文。
     * 初始化未完成时在退出前关闭打开的连接。
     *
     * @return 已准备好连接、方言和有效模式的新上下文
     */
    public OpContext initContext() {
        Connection connection = null;
        boolean initialized = false;
        try {
            OpContext opContext = new OpContext();
            connection = DdlConnections.open(dataSource);
            String catalog = StrUtil.trim(connection.getCatalog());
            String schema1 = StrUtil.trim(connection.getSchema());
            opContext.setConnectionCatalog(catalog);
            opContext.setConnectionSchema(schema1);
            Dialect dialect = DialectFactory.get(connection);
            String dbVersion = dialect.getProductVersion();
            String dbType = dialect.getDbType();
            OpConfig opConfig1 = opConfig == null ? new OpConfig() : opConfig;
            opConfig = opConfig1;

            AccessConfig accessConfig = new AccessConfig();
            accessConfig.setDataSource(dataSource);
            AccessUtils accessUtils = new AccessUtils(accessConfig);
            opContext.setDataSource(dataSource)
                    .setDdlTableInfo(this.ddlTableInfo)
                    .setConnection(connection)
                    .setOpConfig(opConfig1)
                    .setDbType(dbType)
                    .setDbVersion(dbVersion)
                    .setDialect(dialect)
                    .setAccessUtils(accessUtils)
                    .setDomainClass(this.domainClass);
            schema = DdlMetadata.schema(opContext, schema);
            opContext.setSchema(schema);
            if(this.domainClass!=null){
                opConfig1.setPgAutoLowerCase(true);
                opConfig1.setH2AutoUpperCase(true);
                opConfig1.setOracleAutoUpperCase(true);
                opConfig1.setDb2AutoUpperCase(true);
                if (DbType.POSTGRE_SQL.getDb().equals(opContext.getBaseDbType())) {
                    opConfig1.setToLowCase(true);
                }
                if(Objects.equals(dbType, DbType.H2.getDb())){
                    opConfig1.setToUpperCase(true);
                }
                if(Objects.equals(dbType, DbType.ORACLE.getDb())){
                    opConfig1.setToUpperCase(true);
                }
                if(Objects.equals(dbType, DbType.DB2.getDb())){
                    opConfig1.setToUpperCase(true);
                }
            }
            initialized = true;
            return opContext;
        } catch (SQLException sqlE) {
            throw JdbcHelper.translateSqlException("initialize DynamicDDL", null, sqlE, dataSource);
        } finally {
            if (!initialized) {
                JdbcHelper.close(connection);
            }
        }
    }

    /**
     * 关闭当前实例及其持有的连接。
     * 可以重复调用，关闭后无法通过该实例重新获取操作上下文。
     */
    @Override
    public void close() {
        if (!closed) {
            closed = true;
            if (opContext != null) {
                JdbcHelper.close(opContext.getConnection());
            }
        }
    }
}
