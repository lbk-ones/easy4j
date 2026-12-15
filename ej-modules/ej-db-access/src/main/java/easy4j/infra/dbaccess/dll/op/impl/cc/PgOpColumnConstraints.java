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
import easy4j.infra.dbaccess.dll.FieldTypeDefaults;
import easy4j.infra.dbaccess.dll.PgSQLFieldType;
import easy4j.infra.dbaccess.dll.op.OpConfig;
import easy4j.infra.dbaccess.dll.op.OpContext;
import easy4j.infra.dbaccess.dll.op.VersionChecker;

import java.util.Map;

/**
 * PostgreSQL 及兼容产品的列类型、默认值和生成表达式。绑定上下文后使用本次连接的版本信息。
 *
 * @author bokun.li
 * @date 2025/8/23
 */
public class PgOpColumnConstraints extends AbstractOpColumnConstraints {

    /**
     * 产品未覆盖列约束时，依据基础方言匹配。
     *
     * @param opContext 提供真实产品和基础类型的操作上下文
     * @return 采用 PostgreSQL 列约束规则时返回真
     */
    @Override
    public boolean match(OpContext opContext) {
        String dbType = opContext.getBaseDbType();
        return DbType.POSTGRE_SQL.getDb().equals(dbType);
    }

    /**
     * 在通用参数中补充当前时间、生成表达式和 PostgreSQL 特有的唯一性规则。
     *
     * @param ddlFieldInfo 提供 Java 类型及列约束的字段
     * @return 可直接交给列模板的本次参数
     */
    @Override
    public Map<String, String> getTemplateParams(DDLFieldInfo ddlFieldInfo) {
        Map<String, String> templateParams = super.getTemplateParams(ddlFieldInfo);
        if (ddlFieldInfo.isUniqueNotNullDistinct()) {
            templateParams.put(UNIQUE, "unique nulls not distinct");
        }
        OpConfig opConfig = this.getOpContext().getOpConfig();
        Class<?> fieldClass = ddlFieldInfo.getFieldClass();
        CheckUtils.notNull(fieldClass, "fieldClass");
        if (opConfig.isDateDefaultType(fieldClass)) {
            if (ddlFieldInfo.isDefTime()) {
                PgSQLFieldType oracleFieldType = getPgSQLFieldType(ddlFieldInfo);
                String currentTimeFunc = getCurrentTimeFunc(oracleFieldType);
                templateParams.put(DEFAULT, "default " + currentTimeFunc);
            } else {
                templateParams.remove(DEFAULT);
            }
        }
        applyGeneratedColumns(ddlFieldInfo, templateParams, opConfig);
        return templateParams;
    }

    /**
     * 判断是否启用 PostgreSQL 的生成列和自定义 IDENTITY 规则。
     * 兼容协议的产品可独立选择是否支持，避免将握手版本当作产品能力。
     *
     * @return 当前方言和版本启用生成规则时返回真
     */
    protected boolean supportsGeneratedColumns() {
        return VersionChecker.isGreaterOrEqual(getOpContext().getDbVersion(), "9.5");
    }

    /**
     * 根据字段声明设置自增主键或计算列子句，普通序列类型由列类型选择阶段处理。
     *
     * @param ddlFieldInfo 当前列定义
     * @param templateParams 本次渲染的可变模板参数
     * @param opConfig 当前操作的类型映射配置
     */
    private void applyGeneratedColumns(DDLFieldInfo ddlFieldInfo, Map<String, String> templateParams, OpConfig opConfig) {

        if (!supportsGeneratedColumns()) {
            return;
        }
        if (ddlFieldInfo.isAutoIncrement() && ddlFieldInfo.isPrimary()) {
            Class<?> fieldClass = ddlFieldInfo.getFieldClass();
            int startWith = ddlFieldInfo.getStartWith();
            int increment = ddlFieldInfo.getIncrement();
            if (opConfig.isNumberDefaultType(fieldClass) && !(startWith == 0 && increment == 1)) {
                templateParams.remove(DEFAULT);
                templateParams.remove(NOT_NULL);
                String gaai = "GENERATED ALWAYS AS IDENTITY";
                String gaaiTemp = "(START WITH {startWith} INCREMENT BY {increment})";
                boolean hasStart = false;
                if (ddlFieldInfo.getStartWith() != 0) {
                    hasStart = true;
                    gaaiTemp = gaaiTemp.replace("{startWith}", "" + ddlFieldInfo.getStartWith());
                } else {
                    gaaiTemp = gaaiTemp.replace("{startWith}", "0");
                }
                if (ddlFieldInfo.getIncrement() != 1) {
                    hasStart = true;
                    gaaiTemp = gaaiTemp.replace("{increment}", "" + Math.max(ddlFieldInfo.getIncrement(), 1));
                } else {
                    gaaiTemp = gaaiTemp.replace("{increment}", "1");
                }
                if (hasStart) gaai += gaaiTemp;
                templateParams.put(GENERATED_ALWAYS_AS, gaai);
            }
        } else {
            /*
             * 非自增主键按模型声明输出计算表达式和存储方式。
             */
            String generatedAlwaysAs = ddlFieldInfo.getGeneratedAlwaysAs();
            if (StrUtil.isNotBlank(generatedAlwaysAs)) {
                String generatedAlwaysAsModel = StrUtil.blankToDefault(ddlFieldInfo.getGeneratedAlwaysAsModel(), "stored");
                generatedAlwaysAsModel = StrUtil.isNotBlank(generatedAlwaysAsModel) ? SP.SPACE + generatedAlwaysAsModel : generatedAlwaysAsModel;
                if (ddlFieldInfo.isGeneratedAlwaysAsNotNull()) {
                    generatedAlwaysAsModel += " not null";
                }
                templateParams.put(GENERATED_ALWAYS_AS, "generated always as (" + generatedAlwaysAs + ")" + generatedAlwaysAsModel);
            }
        }
    }

    protected String getCurrentTimeFunc(PgSQLFieldType pgSQLFieldType) {
        String currentTime = null;
        if (pgSQLFieldType == PgSQLFieldType.TIMESTAMP || pgSQLFieldType == PgSQLFieldType.TIMESTAMPTZ) {
            currentTime = "current_timestamp";
        } else if (pgSQLFieldType == PgSQLFieldType.DATE) {
            currentTime = "current_date";
        } else if (pgSQLFieldType == PgSQLFieldType.TIME || pgSQLFieldType == PgSQLFieldType.TIMETZ) {
            currentTime = "current_time";
        }
        return currentTime;
    }


    @Override
    public String getDataType(DDLFieldInfo ddlFieldInfo) {
        return parseDataType(ddlFieldInfo);
    }

    private String parseDataType(DDLFieldInfo ddlFieldInfo) {
        PgSQLFieldType fromDataType = getPgSQLFieldType(ddlFieldInfo);
        if (null != fromDataType) {
            return getDataTypeByPGFieldType(fromDataType, ddlFieldInfo);
        } else {
            throw new EasyException(ddlFieldInfo.getName() + "【" + ddlFieldInfo.getDataType() + "】" + " not select pgsql datatype please check!");
        }

    }

    /**
     * 优先使用显式列类型，其次根据字段语义及当前方言的序列能力推断类型。
     *
     * @param ddlFieldInfo 提供 Java 类型、列类型及自增选项的字段
     * @return 对应的列类型，无法判断时返回空值
     */
    private PgSQLFieldType getPgSQLFieldType(DDLFieldInfo ddlFieldInfo) {
        String fieldType = ddlFieldInfo.getDataType();
        PgSQLFieldType fromDataType = PgSQLFieldType.getFromDataType(fieldType);
        if (null == fromDataType) {
            if (ddlFieldInfo.isJson()) {
                fromDataType = PgSQLFieldType.JSONB;
            } else if (ddlFieldInfo.isLob()) {
                fromDataType = PgSQLFieldType.TEXT;
            } else {
                Class<?> fieldClass = ddlFieldInfo.getFieldClass();
                if (null != fieldClass) {
                    fromDataType = PgSQLFieldType.getByClass(fieldClass);
                    int startWith = ddlFieldInfo.getStartWith();
                    int increment = ddlFieldInfo.getIncrement();
                    /*
                     * 不支持 IDENTITY 选项的兼容库始终通过序列类型生成自增值。
                     */
                    if (ddlFieldInfo.isAutoIncrement() && (!supportsGeneratedColumns() || (startWith == 0 && increment == 1))) {
                        if (fieldClass == int.class || fieldClass == Integer.class) {
                            fromDataType = PgSQLFieldType.SERIAL;
                        } else if (fieldClass == long.class || fieldClass == Long.class) {
                            fromDataType = PgSQLFieldType.BIGSERIAL;
                        } else if (fieldClass == short.class || fieldClass == Short.class) {
                            fromDataType = PgSQLFieldType.SMALLSERIAL;
                        }
                    }
                }
            }
        }
        return fromDataType;
    }

    /**
     * 根据 PostgreSQL 列参数规则处理特殊长度，其余参数交给统一渲染器。
     *
     * @param type 已根据字段声明或 Java 类型选定的列类型
     * @param field 实体字段或元数据定义，超长文本转换时回写实际类型
     * @return 包含必要长度或精度的 SQL 类型
     * @throws NumberFormatException 显式长度或小数位不是整数时抛出
     */
    public String getDataTypeByPGFieldType(PgSQLFieldType type, DDLFieldInfo field) {
        int length = requestedLength(type, field);
        switch (type) {
            case BIT, BIT_VARYING, VARBIT -> length = length > 0 ? length : FieldTypeDefaults.BIT_LENGTH;
            case VARCHAR, CHAR, BPCHAR -> {
                if (length >= 10_485_760) {
                    field.setDataType(PgSQLFieldType.TEXT.getFieldType());
                    return field.getDataType();
                }
            }
        }
        return renderType(type, field, length);
    }
}
