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
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.dbaccess.dll.DDLFieldInfo;
import io.github.lbkones.dbaccess.dll.DB2FieldType;
import io.github.lbkones.dbaccess.dll.FieldType;
import io.github.lbkones.dbaccess.dll.FieldTypeDefaults;
import io.github.lbkones.dbaccess.dll.op.OpConfig;
import io.github.lbkones.dbaccess.dll.op.OpContext;
import io.github.lbkones.dbaccess.dll.op.VersionChecker;

import java.util.Map;

/**
 * DB2 相关约束处理
 *
 * @author bokun.li
 * @date 2025/8/23
 */
public class DB2OpColumnConstraints extends AbstractOpColumnConstraints {

    @Override
    public boolean match(OpContext opContext) {
        String dbType = opContext.getDbType();
        return DbType.DB2.getDb().equals(dbType);
    }

    private static final String COLUMN_TEMPLATE = DDL.slots(DEFAULT, NOT_NULL, CHECK, UNIQUE,
            PRIMARY_KEY, AUTO_INCREMENT, REFERENCES, COMMENTS, BEFORE, AFTER);

    /**
     * Db2 将默认值排在非空约束之前，计算列使用与身份列相同的模板位置。
     *
     * @return 按 Db2 顺序排列的列约束模板
     */
    @Override
    public String getTemplate() {
        return COLUMN_TEMPLATE;
    }

    /**
     * 补充 Db2 对日期默认值、自增列及表级主键列的定义要求。
     *
     * @param ddlFieldInfo 含 Java 类型和约束选项的非空字段模型
     * @return 可用于填充 Db2 列约束模板的 SQL 片段映射
     */
    @Override
    public Map<String, String> getTemplateParams(DDLFieldInfo ddlFieldInfo) {
        OpConfig opConfig = this.getOpContext().getOpConfig();
        Map<String, String> templateParams = super.getTemplateParams(ddlFieldInfo);
        CheckUtils.notNull(ddlFieldInfo, "fieldClass");
        Class<?> fieldClass = ddlFieldInfo.getFieldClass();

        if (opConfig.isDateDefaultType(fieldClass)) {
            if (ddlFieldInfo.isDefTime()) {
                DB2FieldType db2FieldType = getDB2FieldType(ddlFieldInfo);
                String currentTimeFunc = getCurrentTimeFunc(db2FieldType);
                if (StrUtil.isNotBlank(currentTimeFunc)) {
                    templateParams.put(DEFAULT, "default " + currentTimeFunc);
                }
            } else {
                templateParams.remove(DEFAULT);
            }
        }

        /*
         * Db2 要求表级主键的普通列显式声明 NOT NULL，自增列由 IDENTITY 隐式保证。
         */
        if (ddlFieldInfo.isPrimary()) {
            templateParams.put(NOT_NULL, "not null");
        }
        db2AutoIncrement(ddlFieldInfo, templateParams, opConfig);

        // 主键不能为 CLOB 或 BLOB
        if (ddlFieldInfo.isPrimary() && ddlFieldInfo.isLob()) {
            templateParams.remove(PRIMARY_KEY);
        }

        return templateParams;
    }

    /**
     * 按 Db2 版本和主键类型区分身份列与计算列。由数据库保证非空的身份列不重复声明默认值。
     *
     * @param field 当前列的生成配置
     * @param params 当前模板中的可变片段，按方言要求移除冲突的约束
     * @param config 本次建表使用的类型判断规则
     */
    private static void db2AutoIncrement(DDLFieldInfo field, Map<String, String> params, OpConfig config) {
        if (field.isAutoIncrement() && field.isPrimary()) {
            if (VersionChecker.isGreaterOrEqual(field.getDbVersion(), "9.1")
                    && config.isNumberDefaultType(field.getFieldClass())) {
                params.remove(DEFAULT);
                params.remove(NOT_NULL);
                params.put(AUTO_INCREMENT, DDL.identity(field.getStartWith(), field.getIncrement(), true));
            }
        } else if (StrUtil.isNotBlank(field.getGeneratedAlwaysAs())) {
            params.put(AUTO_INCREMENT, DDL.generated(field.getGeneratedAlwaysAs(),
                    field.getGeneratedAlwaysAsModel(), false));
        }
    }

    /**
     * 获取 DB2 当前时间函数
     *
     * @param db2FieldType DB2 字段类型
     * @return 时间函数字符串
     */
    protected String getCurrentTimeFunc(DB2FieldType db2FieldType) {
        String currentTime = null;
        if (db2FieldType == DB2FieldType.TIMESTAMP) {
            // DB2 TIMESTAMP 包含日期和时间，精度到微秒
            currentTime = "CURRENT TIMESTAMP";
        } else if (db2FieldType == DB2FieldType.DATE) {
            currentTime = "CURRENT DATE";
        } else if (db2FieldType == DB2FieldType.TIME) {
            currentTime = "CURRENT TIME";
        }
        return currentTime;
    }

    @Override
    public String getDataType(DDLFieldInfo ddlFieldInfo) {
        return parseDataType(ddlFieldInfo);
    }

    /**
     * 解析数据类型
     *
     * @param ddlFieldInfo 字段信息
     * @return DB2 数据类型字符串
     */
    private String parseDataType(DDLFieldInfo ddlFieldInfo) {
        DB2FieldType db2FieldType = getDB2FieldType(ddlFieldInfo);
        if (null != db2FieldType) {
            return getDataTypeByDB2FieldType(db2FieldType, ddlFieldInfo);
        } else {
            throw new EasyException(ddlFieldInfo.getName() + "【" + ddlFieldInfo.getDataType() + "】" + " not select db2 datatype please check!");
        }
    }

    /**
     * 获取 DB2 字段类型
     *
     * @param ddlFieldInfo 字段信息
     * @return DB2 字段类型
     */
    private DB2FieldType getDB2FieldType(DDLFieldInfo ddlFieldInfo) {
        String fieldType = ddlFieldInfo.getDataType();
        DB2FieldType db2FieldType = DB2FieldType.getFromDataType(fieldType);

        if (null == db2FieldType) {
            if (ddlFieldInfo.isJson()) {
                db2FieldType = DB2FieldType.VARCHAR;
            } else if (ddlFieldInfo.isLob()) {
                // CLOB 用于大文本，BLOB 用于二进制数据
                if (ddlFieldInfo.getFieldClass() == byte[].class) {
                    db2FieldType = DB2FieldType.BLOB;
                } else {
                    db2FieldType = DB2FieldType.CLOB;
                }
            } else {
                Class<?> fieldClass = ddlFieldInfo.getFieldClass();
                if (null != fieldClass) {
                    db2FieldType = DB2FieldType.getByClass(fieldClass);
                }
            }
        }

        return db2FieldType;
    }

    /**
     * 根据 Db2 列参数规则处理特殊长度，其余参数交给统一渲染器。
     *
     * @param type 已根据字段声明或 Java 类型选定的列类型
     * @param field 实体字段或元数据定义，超长文本转换时回写实际类型
     * @return 包含必要长度或精度的 SQL 类型
     * @throws NumberFormatException 显式长度或小数位不是整数时抛出
     */
    public String getDataTypeByDB2FieldType(DB2FieldType type, DDLFieldInfo field) {
        int length = requestedLength(type, field);
        if (type == DB2FieldType.VARCHAR && length == Integer.MAX_VALUE) {
            field.setDataType(DB2FieldType.CLOB.getFieldType());
            return field.getDataType();
        }
        /*
         * 图形列的长度按双字节字符计，先补默认值再应用比普通列更小的上限。
         */
        /*
         * Db2 的固定长度字符、二进制和双字节字符列上限均小于通用缺省长度。
         * 先取缺省值再应用各类型上限，避免遗漏长度时生成越界声明。
         */
        if (length <= 0 && type.getParameters() == FieldType.Parameters.LENGTH
                && type != DB2FieldType.DECFLOAT) {
            length = getOpContext().getOpConfig().getStrDefaultLength();
        }
        length = switch (type) {
            case VARCHAR, VARBINARY -> Math.min(length, 32672);
            case CHAR, BINARY -> Math.min(length, 254);
            case GRAPHIC -> Math.min(length, 127);
            case VARGRAPHIC -> Math.min(length, 16336);
            case DECFLOAT -> length > 0 ? length : FieldTypeDefaults.DB2_DECFLOAT;
            default -> length;
        };
        return renderType(type, field, length);
    }
}
