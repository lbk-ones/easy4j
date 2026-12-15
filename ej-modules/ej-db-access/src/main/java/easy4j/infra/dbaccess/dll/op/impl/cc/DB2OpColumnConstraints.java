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
package easy4j.infra.dbaccess.dll.op.impl.cc;

import io.github.lbkones.pure.text.StrUtil;
import easy4j.infra.common.enums.DbType;
import easy4j.infra.common.exception.EasyException;
import easy4j.infra.common.header.CheckUtils;
import io.github.lbkones.pure.text.SP;
import easy4j.infra.dbaccess.dll.DDLFieldInfo;
import easy4j.infra.dbaccess.dll.DB2FieldType;
import easy4j.infra.dbaccess.dll.FieldType;
import easy4j.infra.dbaccess.dll.FieldTypeDefaults;
import easy4j.infra.dbaccess.dll.op.OpConfig;
import easy4j.infra.dbaccess.dll.op.OpContext;
import easy4j.infra.dbaccess.dll.op.VersionChecker;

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

    /**
     * DB2 约束顺序：
     * DEFAULT 和 NOT NULL 可以同时存在
     * GENERATED ALWAYS AS IDENTITY 不需要 DEFAULT 和 NOT NULL
     * GENERATED ALWAYS AS (expr) 通常用于计算列
     *
     * @return String
     */
    @Override
    public String getTemplate() {
        return "[" + DEFAULT + "] [" + NOT_NULL + "] [" + CHECK + "] [" + UNIQUE + "] [" + PRIMARY_KEY + "] [" + AUTO_INCREMENT + "] [" + REFERENCES + "] [" + COMMENTS + "] [" + BEFORE + "] [" + AFTER + "]";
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
     * DB2 自增处理
     * GENERATED ALWAYS AS IDENTITY 从 DB2 9.1 开始支持
     * 使用 GENERATED ALWAYS AS IDENTITY 时，不需要 DEFAULT 和 NOT NULL
     */
    private static void db2AutoIncrement(DDLFieldInfo ddlFieldInfo, Map<String, String> templateParams, OpConfig opConfig) {
        if (ddlFieldInfo.isAutoIncrement() && ddlFieldInfo.isPrimary()) {
            if (VersionChecker.isGreaterOrEqual(ddlFieldInfo.getDbVersion(), "9.1")) {
                Class<?> fieldClass = ddlFieldInfo.getFieldClass();
                if (opConfig.isNumberDefaultType(fieldClass)) {
                    templateParams.remove(DEFAULT);
                    templateParams.remove(NOT_NULL);

                    String gaai = "GENERATED ALWAYS AS IDENTITY";
                    StringBuilder gaaiBuilder = new StringBuilder(gaai);
                    boolean hasOptions = false;

                    long startWith = ddlFieldInfo.getStartWith();
                    long increment = ddlFieldInfo.getIncrement();

                    // DB2 IDENTITY 选项: START WITH, INCREMENT BY, MINVALUE, MAXVALUE, CYCLE, CACHE, NO CACHE
                    if (startWith != 0 || increment != 1) {
                        gaaiBuilder.append(" (");
                        if (startWith != 0) {
                            gaaiBuilder.append("START WITH ").append(startWith);
                            hasOptions = true;
                        }
                        if (increment != 1) {
                            if (hasOptions) {
                                gaaiBuilder.append(", ");
                            }
                            gaaiBuilder.append("INCREMENT BY ").append(Math.max(increment, 1));
                        }
                        gaaiBuilder.append(")");
                    }

                    templateParams.put(AUTO_INCREMENT, gaaiBuilder.toString());
                }
            }
        } else {
            // GENERATED ALWAYS AS (expr) - 计算列
            String generatedAlwaysAs = ddlFieldInfo.getGeneratedAlwaysAs();
            if (StrUtil.isNotBlank(generatedAlwaysAs)) {
                String generatedAlwaysAsModel = StrUtil.blankToDefault(ddlFieldInfo.getGeneratedAlwaysAsModel(), "");
                generatedAlwaysAsModel = StrUtil.isNotBlank(generatedAlwaysAsModel) ? SP.SPACE + generatedAlwaysAsModel : generatedAlwaysAsModel;
                templateParams.put(AUTO_INCREMENT, "generated always as (" + generatedAlwaysAs + ")" + generatedAlwaysAsModel);
            }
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
