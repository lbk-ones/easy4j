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
import io.github.lbkones.dbaccess.dll.OracleFieldType;
import io.github.lbkones.dbaccess.dll.op.OpConfig;
import io.github.lbkones.dbaccess.dll.op.OpContext;
import io.github.lbkones.dbaccess.dll.op.VersionChecker;

import java.util.Map;

/**
 * 重写 oracle 相关约束
 *
 * @author bokun.li
 * @date 2025/8/23
 */
public class OracleOpColumnConstraints extends AbstractOpColumnConstraints {

    private static final String COLUMN_TEMPLATE = DDL.slots(GENERATED_ALWAYS_AS, BEFORE)
            + "  [DEFAULT]  " + DDL.slots(NOT_NULL, CHECK, UNIQUE, PRIMARY_KEY,
            AUTO_INCREMENT, REFERENCES, COMMENTS, AFTER);

    @Override
    public boolean match(OpContext opContext) {
        String dbType = opContext.getDbType();
        return DbType.ORACLE.getDb().equals(dbType);
    }

    /**
     * Oracle 的生成列紧随字段类型，默认值必须位于非空约束之前。
     *
     * @return 按 Oracle 顺序排列的列约束模板
     */
    @Override
    public String getTemplate() {
        return COLUMN_TEMPLATE;
    }

    /**
     * 在公共约束中应用 Oracle 的当前时间、自增及大对象主键规则。
     *
     * @param ddlFieldInfo 当前列定义
     * @return 可供方言继续补充的约束片段
     */
    @Override
    public Map<String, String> getTemplateParams(DDLFieldInfo ddlFieldInfo) {
        OpConfig opConfig = this.getOpContext().getOpConfig();
        Map<String, String> templateParams = super.getTemplateParams(ddlFieldInfo);
        CheckUtils.notNull(ddlFieldInfo, "fieldClass");
        Class<?> fieldClass = ddlFieldInfo.getFieldClass();
        if (opConfig.isDateDefaultType(fieldClass)) {
            if (ddlFieldInfo.isDefTime()) {
                OracleFieldType oracleFieldType = getOracleFieldType(ddlFieldInfo);
                String currentTimeFunc = getCurrentTimeFunc(oracleFieldType);
                templateParams.put(DEFAULT, "default " + currentTimeFunc);
            } else {
                templateParams.remove(DEFAULT);
            }
        }
        oracleAutoIncrement(ddlFieldInfo, templateParams, opConfig);

        /*
         * 大对象列不生成列级主键约束。
         */
        if (ddlFieldInfo.isPrimary() && ddlFieldInfo.isLob()) {
            templateParams.remove(PRIMARY_KEY);
        }
        return templateParams;
    }

    /**
     * 按 Oracle 版本和主键类型区分身份列与计算列。由数据库保证非空的身份列不重复声明默认值。
     *
     * @param field 当前列的生成配置
     * @param params 当前模板中的可变片段，按方言要求移除冲突的约束
     * @param config 本次建表使用的类型判断规则
     */
    private static void oracleAutoIncrement(DDLFieldInfo field, Map<String, String> params, OpConfig config) {
        if (field.isAutoIncrement() && field.isPrimary()) {
            if (VersionChecker.isGreaterOrEqual(field.getDbVersion(), "12")
                    && config.isNumberDefaultType(field.getFieldClass())) {
                params.remove(DEFAULT);
                params.remove(NOT_NULL);
                params.put(GENERATED_ALWAYS_AS, DDL.identity(field.getStartWith(), field.getIncrement(), false));
            }
        } else if (StrUtil.isNotBlank(field.getGeneratedAlwaysAs())) {
            params.put(GENERATED_ALWAYS_AS, DDL.generated(field.getGeneratedAlwaysAs(),
                    field.getGeneratedAlwaysAsModel(), field.isGeneratedAlwaysAsNotNull()));
        }
    }

    protected String getCurrentTimeFunc(OracleFieldType oracleFieldType) {
        String currentTime = null;
        if (oracleFieldType == OracleFieldType.TIMESTAMP || oracleFieldType == OracleFieldType.TIMESTAMP_TZ || oracleFieldType == OracleFieldType.TIMESTAMP_LTZ) {
            currentTime = "current_timestamp";
        } else if (oracleFieldType == OracleFieldType.DATE) {
            currentTime = "current_date";
        }
        return currentTime;
    }

    @Override
    public String getDataType(DDLFieldInfo ddlFieldInfo) {
        return parseDataType(ddlFieldInfo);
    }

    private String parseDataType(DDLFieldInfo ddlFieldInfo) {
        OracleFieldType fromDataType = getOracleFieldType(ddlFieldInfo);
        if (null != fromDataType) {
            return getDataTypeByPGFieldType(fromDataType, ddlFieldInfo);
        } else {
            throw new EasyException(ddlFieldInfo.getName() + "【" + ddlFieldInfo.getDataType() + "】" + " not select pgsql datatype please check!");
        }

    }

    private OracleFieldType getOracleFieldType(DDLFieldInfo ddlFieldInfo) {
        String fieldType = ddlFieldInfo.getDataType();
        OracleFieldType fromDataType = OracleFieldType.getFromDataType(fieldType);
        if (null == fromDataType) {
            if (ddlFieldInfo.isJson()) {
                fromDataType = OracleFieldType.CLOB;
            } else if (ddlFieldInfo.isLob()) {
                fromDataType = OracleFieldType.CLOB;
            } else {
                Class<?> fieldClass = ddlFieldInfo.getFieldClass();
                if (null != fieldClass) {
                    fromDataType = OracleFieldType.getByClass(fieldClass);
                }
            }
        }
        return fromDataType;
    }

    /**
     * 根据 Oracle 列参数规则处理特殊长度，其余参数交给统一渲染器。
     *
     * @param type 已根据字段声明或 Java 类型选定的列类型
     * @param field 实体字段或元数据定义，超长文本转换时回写实际类型
     * @return 包含必要长度或精度的 SQL 类型
     * @throws NumberFormatException 显式长度或小数位不是整数时抛出
     */
    public String getDataTypeByPGFieldType(OracleFieldType type, DDLFieldInfo field) {
        int length = requestedLength(type, field);
        if (type == OracleFieldType.VARCHAR2) {
            if (length == Integer.MAX_VALUE) {
                field.setDataType(OracleFieldType.CLOB.getFieldType());
                return field.getDataType();
            }
            length = Math.min(length, 4000);
        }
        return renderType(type, field, length);
    }

}
