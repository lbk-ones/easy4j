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
package io.github.lbkones.dbaccess.dll.op.impl.cc;

import io.github.lbkones.dbaccess.jdbc.DDL;
import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.dbaccess.dll.DDLFieldInfo;
import io.github.lbkones.dbaccess.dll.FieldTypeDefaults;
import io.github.lbkones.dbaccess.dll.SqlServerFieldType;
import io.github.lbkones.dbaccess.dll.op.OpConfig;
import io.github.lbkones.dbaccess.dll.op.OpContext;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * SqlServerOpColumnConstraints
 *
 * @author bokun.li
 * @date 2025/8/23
 */
public class SqlServerOpColumnConstraints extends AbstractOpColumnConstraints {

    @Override
    public boolean match(OpContext opContext) {
        String dbType = opContext.getDbType();
        return DbType.SQL_SERVER.getDb().equals(dbType);
    }

    /**
     * 重载 模板参数 赋值
     *
     * @param ddlFieldInfo
     * @return
     */
    @Override
    public Map<String, String> getTemplateParams(DDLFieldInfo ddlFieldInfo) {
        OpConfig opConfig = this.getOpContext().getOpConfig();
        Map<String, String> templateParams = super.getTemplateParams(ddlFieldInfo);
        Class<?> fieldClass = ddlFieldInfo.getFieldClass();
        CheckUtils.notNull(fieldClass, "fieldClass");

        if (ddlFieldInfo.isAutoIncrement() && opConfig.isNumberDefaultType(fieldClass) && ddlFieldInfo.isPrimary()) {
            templateParams.put(AUTO_INCREMENT, "IDENTITY");
        }
        //  BLOB, TEXT, GEOMETRY or JSON  can't have a default value
        //  POINT、LINESTRING、POLYGON
        //  PRIMARY KEY always can't have a default value
        SqlServerFieldType oracleFieldType = getMsSqlFieldType(fieldClass, ddlFieldInfo);
        if (ListTs.asList(SqlServerFieldType.ROWVERSION, SqlServerFieldType.TIMESTAMP, SqlServerFieldType.GEOGRAPHY, SqlServerFieldType.GEOMETRY).contains(oracleFieldType) || ddlFieldInfo.isPrimary()) {
            templateParams.remove(DEFAULT);
        } else if (opConfig.isDateDefaultType(fieldClass)) {
            if (ddlFieldInfo.isDefTime()) {
                String currentTimeFunc = getCurrentTimeFunctionName(oracleFieldType);
                templateParams.put(DEFAULT, "default " + currentTimeFunc);
            } else {
                templateParams.remove(DEFAULT);
            }
        }

        return templateParams;
    }

    public String getCurrentTimeFunctionName(SqlServerFieldType sqlServerFieldType) {

        // 初始化映射关系，根据枚举类型匹配最佳默认函数
        Map<SqlServerFieldType, String> DEFAULT_SQL_MAP = new HashMap<>();
        DEFAULT_SQL_MAP.put(SqlServerFieldType.DATETIME, "GETDATE()");
        DEFAULT_SQL_MAP.put(SqlServerFieldType.DATETIME2, "SYSDATETIME()");
        DEFAULT_SQL_MAP.put(SqlServerFieldType.SMALLDATETIME, "GETDATE()");
        DEFAULT_SQL_MAP.put(SqlServerFieldType.DATE, "CAST(SYSDATETIME() AS DATE)");
        DEFAULT_SQL_MAP.put(SqlServerFieldType.TIME, "CAST(SYSDATETIME() AS TIME)");
        DEFAULT_SQL_MAP.put(SqlServerFieldType.DATETIMEOFFSET, "SYSDATETIMEOFFSET()");
        List<SqlServerFieldType> dateTimeList = ListTs.asList(
                SqlServerFieldType.DATETIME,
                SqlServerFieldType.DATETIME2,
                SqlServerFieldType.SMALLDATETIME,
                SqlServerFieldType.DATE,
                SqlServerFieldType.TIME,
                SqlServerFieldType.DATETIMEOFFSET
        );
        if (dateTimeList.contains(sqlServerFieldType)) {
            return DEFAULT_SQL_MAP.get(sqlServerFieldType);
        }
        return null;
    }


    @Override
    public String getDataType(DDLFieldInfo ddlFieldInfo) {
        Class<?> fieldClass = ddlFieldInfo.getFieldClass();
        if (null == fieldClass) {
            String s = ddlFieldInfo.getSchema() + SP.DOT + ddlFieldInfo.getTableName() + SP.DOT + ddlFieldInfo.getName() + SP.DOT + ddlFieldInfo.getDataType();
            throw new IllegalArgumentException(s);
        }
        SqlServerFieldType sqlServerFieldType = getMsSqlFieldType(fieldClass, ddlFieldInfo);
        CheckUtils.notNullMsg(sqlServerFieldType, fieldClass.getName() + "【" + ddlFieldInfo.getDataType() + "】" + ":can not select db field type!");
        return getDataTypeBySqlServerFieldType(sqlServerFieldType, ddlFieldInfo);
    }

    /**
     * 根据 SQL Server 列参数规则处理特殊长度，其余参数交给统一渲染器。
     *
     * @param type 已根据字段声明或 Java 类型选定的列类型
     * @param field 实体字段或元数据定义，超长文本转换时回写实际类型
     * @return 包含必要长度或精度的 SQL 类型
     * @throws NumberFormatException 显式长度或小数位不是整数时抛出
     */
    public String getDataTypeBySqlServerFieldType(SqlServerFieldType type, DDLFieldInfo field) {
        int length = requestedLength(type, field);
        /*
         * 最大值表示长文本，必须在普通列长截断前识别。时间列的零位小数是有效声明。
         */
        switch (type) {
            case VARCHAR, NVARCHAR, CHAR, NCHAR -> {
                if (length == Integer.MAX_VALUE) {
                    field.setDataType(SqlServerFieldType.NVARCHAR_MAX.getFieldType());
                    return field.getDataType();
                }
                boolean unicode = type == SqlServerFieldType.NVARCHAR || type == SqlServerFieldType.NCHAR;
                length = Math.min(length, unicode ? 4000 : 8000);
            }
            case BINARY, VARBINARY -> {
                if (length > 8000) {
                    return renderType(SqlServerFieldType.VARBINARY, field, 8000);
                }
            }
            case FLOAT -> length = length > 0
                    ? Math.min(length, FieldTypeDefaults.SQL_SERVER_FLOAT) : FieldTypeDefaults.SQL_SERVER_FLOAT;
            case DATETIME2, DATETIMEOFFSET -> {
                if (length <= 0 || length > 7) {
                    length = FieldTypeDefaults.SQL_SERVER_DATETIME;
                }
            }
            case TIME -> {
                int scale = length >= 0 && length <= 7 ? length : FieldTypeDefaults.SQL_SERVER_TIME;
                return DDL.type(type.sqlTemplate(), String.valueOf(scale), null);
            }
        }
        return renderType(type, field, length);
    }


    public SqlServerFieldType getMsSqlFieldType(Class<?> fieldClass, DDLFieldInfo ddlFieldInfo) {
        String dataType = ddlFieldInfo.getDataType();
        if (ddlFieldInfo.isJson()) {
            return SqlServerFieldType.NVARCHAR_MAX;
        }
        if (ddlFieldInfo.isLob()) {
            return SqlServerFieldType.NVARCHAR_MAX;
        }
        SqlServerFieldType sqlServerFieldType;
        if (dataType != null) {
            sqlServerFieldType = SqlServerFieldType.getFromDataType(dataType);
            if (null == sqlServerFieldType) {
                sqlServerFieldType = SqlServerFieldType.getByClass(fieldClass);
            }
        } else {
            sqlServerFieldType = SqlServerFieldType.getByClass(fieldClass);
        }
        return sqlServerFieldType;
    }
}
