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
package io.github.lbkones.dbaccess.dll.op.impl.mp;

import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.dbaccess.dialect.Dialect;
import io.github.lbkones.dbaccess.dll.*;
import io.github.lbkones.dbaccess.dll.op.meta.DatabaseColumnMetadata;
import io.github.lbkones.dbaccess.dll.op.meta.IndexInfoMetaInfo;
import io.github.lbkones.dbaccess.dll.op.meta.PrimaryKeyMetadata;

import io.github.lbkones.dbaccess.dll.idx.IndexType;

import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.dbaccess.dll.idx.DDLIndexInfo;
import io.github.lbkones.dbaccess.dll.op.DdlKeys;
import io.github.lbkones.dbaccess.dll.op.DdlMetadata;
import io.github.lbkones.dbaccess.dll.op.OpConfig;
import io.github.lbkones.dbaccess.dll.op.OpContext;
import io.github.lbkones.dbaccess.dll.op.api.MetaInfoParse;
import io.github.lbkones.dbaccess.dll.op.impl.sc.AbstractOpSqlCommands;
import io.github.lbkones.dbaccess.dll.op.impl.sc.CopyDbConfig;

import lombok.Getter;
import lombok.Setter;

import javax.sql.DataSource;

import jakarta.validation.constraints.NotNull;

import java.util.*;

/**
 * 从 JDBC 实际元数据反向生成表模型，用于还原结构或将结构复制到其他数据库。
 *
 * @author bokun.li
 */
public class DataSourceMetaInfoParse implements MetaInfoParse {

    /**
     * 从构造函数传入的上下文
     */
    @Getter
    OpContext opContext;

    /**
     * 从构造函数传入的数据源
     */
    @Setter
    DataSource dataSource;

    /**
     * 从构造函数传入的表名
     */
    @Setter
    String tableName;


    /**
     * 跨数据源复制时使用的目标数据库类型，用于按目标数据库限制处理字段。
     *
     * @see AbstractOpSqlCommands#copyDataSourceDDL(String[], String[], CopyDbConfig)
     */
    @Setter
    String copyTargetDbType;

    /**
     * 是否转义表名
     */
    @Setter
    boolean escapeTableName;

    /**
     * 构建元数据解析器，供后续设置上下文、数据源及表名。
     */
    public DataSourceMetaInfoParse() {
    }

    /**
     * 指定读取实际表结构所需的数据源、表名和上下文。
     *
     * @param dataSource 读取源表结构使用的数据源
     * @param tableName 需要反向解析的源表名
     * @param opContext 包含源连接、目录、模式和方言的操作上下文
     */
    public DataSourceMetaInfoParse(@NotNull DataSource dataSource, @NotNull String tableName, @NotNull OpContext opContext) {
        CheckUtils.notNull(dataSource, "dataSource");
        CheckUtils.notNull(tableName, "tableName");
        this.opContext = opContext;
        this.dataSource = dataSource;
        this.tableName = tableName;
    }

    /**
     * 使用已有上下文和指定表名构建解析器。
     *
     * @param tableName 需要查找的源表名
     * @param opContext 已经配置数据源及连接参数的操作上下文
     */
    public DataSourceMetaInfoParse(@NotNull String tableName, @NotNull OpContext opContext) {
        CheckUtils.notNull(tableName, "tableName");
        CheckUtils.checkByPath(opContext, "dataSource");
        this.opContext = opContext;
        this.tableName = tableName;
    }

    /**
     * 替换反向读取表结构使用的上下文。
     *
     * @param opContext 提供源连接、方言和目标范围的操作上下文
     */
    @Override
    public void setOpContext(OpContext opContext) {
        this.opContext = opContext;
    }

    /**
     * 读取源表的新快照并转换为字段和索引模型，保留主键列次序。
     * 排除承载主键的索引以及缺少可复现键或带过滤条件的索引，避免重复或错误重建。
     *
     * @return 从实际元数据转换出的表结构模型
     */
    @Override
    public DDLTableInfo parse() {
        CheckUtils.notNull(this.tableName);
        DdlMetadata.Snapshot snapshot = DdlMetadata.read(opContext, tableName, true);
        DdlMetadata.updateContext(opContext, snapshot);
        Map<String, PrimaryKeyMetadata> primaryKeys = ListTs.toMap(snapshot.primaryKey(), PrimaryKeyMetadata::getColumnName);
        OpConfig opConfig = opContext.getOpConfig();
        String dbType = opContext.getDbType();
        String dbVersion = opContext.getDbVersion();
        List<DDLFieldInfo> map = ListTs.map(snapshot.columns(), column -> getDdlFieldInfoFromColumnMeta(
                column, dbType, dbVersion, opConfig, primaryKeys));
        List<String> primaryColumns = snapshot.primaryKey().stream()
                .sorted(Comparator.comparingInt(PrimaryKeyMetadata::getKeySeq))
                .map(PrimaryKeyMetadata::getColumnName).toList();
        String primaryName = snapshot.primaryKey().isEmpty() ? null : snapshot.primaryKey().get(0).getPkName();
        List<DDLIndexInfo> indexInfos = new ArrayList<>();
        Map<String, List<IndexInfoMetaInfo>> indexes = new LinkedHashMap<>();
        for (IndexInfoMetaInfo row : snapshot.indexes()) {
            if (StrUtil.isNotBlank(row.getIndexName())) {
                indexes.computeIfAbsent(row.getIndexName(), key -> new ArrayList<>()).add(row);
            }
        }
        indexes.forEach((name, rows) -> {
            rows.sort(Comparator.comparingInt(IndexInfoMetaInfo::getOrdinalPosition));
            List<String> keys = rows.stream().map(IndexInfoMetaInfo::getColumnName).toList();
            boolean unique = !rows.get(0).isNonUnique();
            if ((unique && keys.equals(primaryColumns) && DdlKeys.isPrimaryIndex(name, primaryName, dbType))
                    || rows.stream().anyMatch(row -> StrUtil.isBlank(row.getColumnName())
                    || StrUtil.isNotBlank(row.getFilterCondition()))) return;
            indexInfos.add(new DDLIndexInfo().setSchema(opContext.getSchema()).setTableName(tableName)
                    .setName(name).setType(unique ? IndexType.UNIQUE : IndexType.BTREE)
                    .setKeys(keys.toArray(String[]::new)));
        });
        DDLTableInfo ddlTableInfo = new DDLTableInfo();
        ddlTableInfo.setEscapeTableName(this.escapeTableName);
        ddlTableInfo.setDbType(dbType);
        ddlTableInfo.setDbVersion(this.opContext.getDbVersion());
        ddlTableInfo.setTableName(tableName);
        ddlTableInfo.setDdlIndexInfoList(indexInfos);
        ddlTableInfo.setSchema(this.opContext.getSchema());
        map.forEach(e -> {
            e.setTableName(ddlTableInfo.getTableName());
            e.setSchema(ddlTableInfo.getSchema());
        });
        ddlTableInfo.setFieldInfoList(map);
        ddlTableInfo.setOpConfig(this.opContext.getOpConfig());
        ddlTableInfo.setTableMetadata(snapshot.table());
        if (snapshot.table() != null) ddlTableInfo.setComment(snapshot.table().getRemarks());
        return ddlTableInfo;
    }
    /**
     * 从 JDBC 列及主键元数据恢复字段模型。复制到指定方言时按目标数据库限制转换大对象主键类型。
     *
     * @param e 待转换的 JDBC 列元数据
     * @param dbType 用于解释源列类型的数据库类型
     * @param dbVersion 源数据库版本
     * @param opConfig 用于匹配列名和主键信息的操作配置
     * @param primaryKeyMetadataMap 按列名组织的源表主键信息
     * @return 包含列类型、默认值、空值限制、注释和键内序号的字段模型
     */
    private DDLFieldInfo getDdlFieldInfoFromColumnMeta(DatabaseColumnMetadata e, String dbType, String dbVersion, OpConfig opConfig, Map<String, PrimaryKeyMetadata> primaryKeyMetadataMap) {
        String typeName = e.getTypeName();
        String columnName = e.getColumnName();
        int columnSize = e.getColumnSize();
        String columnDef = e.getColumnDef();
        Integer decimalDigits = e.getDecimalDigits();
        DDLFieldInfo ddlFieldInfo = new DDLFieldInfo();
        ddlFieldInfo.setDbType(dbType);
        ddlFieldInfo.setDbVersion(dbVersion);
        Dialect dialect = this.opContext.getDialect();
        ddlFieldInfo.setFieldClass(dialect.getJavaClassByTypeNameAndDbType(typeName+"#"+columnSize));
        ddlFieldInfo.setName(columnName);
        ddlFieldInfo.setPrimary(opConfig.isMatchMapIgnoreCase(primaryKeyMetadataMap, columnName));
        ddlFieldInfo.setAutoIncrement("YES".equals(e.getIsAutoincrement()));
        ddlFieldInfo.setDataType(typeName);
        ddlFieldInfo.setDataLength(columnSize);
        if (null != decimalDigits) {
            ddlFieldInfo.setDataDecimal(decimalDigits);
        }
        ddlFieldInfo.setDataTypeAttr(new String[0]);
        if (StrUtil.isNotBlank(columnDef)) {
            if (StrUtil.containsIgnoreCase(columnDef, "nextval")) {
                columnDef = "";
            }
        }

        ddlFieldInfo.setDef(columnDef);
        ddlFieldInfo.setDefNum(-1);
        ddlFieldInfo.setDefTime(false);
        ddlFieldInfo.setNotNull(e.getNullable() == 0 || "NO".equals(e.getIsNullable()));
        ddlFieldInfo.setCheck(null);
        ddlFieldInfo.setConstraint(new String[0]);
        ddlFieldInfo.setComment(e.getRemarks());
        boolean lob = dialect.isLob(typeName);
        /*
         * 复制大对象主键时，按目标库可索引的文本类型生成字段。例如 Oracle 目标使用普通可变长度字符列。
         */
        if (lob && DbType.ORACLE.getDb().equals(this.copyTargetDbType) && ddlFieldInfo.isPrimary()) {
            ddlFieldInfo.setLob(false);
            ddlFieldInfo.setFieldClass(String.class);
            ddlFieldInfo.setDataType(OracleFieldType.VARCHAR2.getFieldType());
            ddlFieldInfo.setDataLength(opConfig.getStrDefaultLength());
        } else if (lob && DbType.SQL_SERVER.getDb().equals(this.copyTargetDbType) && ddlFieldInfo.isPrimary()) {
            ddlFieldInfo.setLob(false);
            ddlFieldInfo.setFieldClass(String.class);
            ddlFieldInfo.setDataType(SqlServerFieldType.NVARCHAR.getFieldType());
            ddlFieldInfo.setDataLength(opConfig.getStrDefaultLength());
        } else if (lob && DbType.H2.getDb().equals(this.copyTargetDbType) && ddlFieldInfo.isPrimary()) {
            ddlFieldInfo.setLob(false);
            ddlFieldInfo.setFieldClass(String.class);
            ddlFieldInfo.setDataType(H2SqlFieldType.VARCHAR.getFieldType());
            ddlFieldInfo.setDataLength(opConfig.getStrDefaultLength());
        } else {
            ddlFieldInfo.setLob(lob);
        }
        ddlFieldInfo.setJson(dialect.isJson(typeName));
        ddlFieldInfo.setGenConstraint(false);
        PrimaryKeyMetadata primary = primaryKeyMetadataMap.get(columnName);
        if (primary != null) ddlFieldInfo.setIndexSort(primary.getKeySeq());
        ddlFieldInfo.setSource("1");
        return ddlFieldInfo;
    }
}
