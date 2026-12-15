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
import easy4j.infra.common.header.CheckUtils;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.SP;
import easy4j.infra.dbaccess.dll.DDLFieldInfo;
import easy4j.infra.dbaccess.dll.FieldTypeDefaults;
import easy4j.infra.dbaccess.dll.MySQLFieldType;
import easy4j.infra.dbaccess.dll.op.OpConfig;
import easy4j.infra.dbaccess.dll.op.OpContext;

import java.util.Map;

/**
 * 在通用列规则上支持 MySQL 的字段类型、自增、列内注释和生成列。
 *
 * @author bokun.li
 */
public class MysqlOpColumnConstraints extends AbstractOpColumnConstraints {

    /**
     * 判断当前上下文是否使用 MySQL。
     *
     * @param opContext 包含数据库类型的操作上下文
     * @return 基础方言为 MySQL 时返回 {@code true}
     */
    @Override
    public boolean match(OpContext opContext) {
        String dbType = opContext.getBaseDbType();
        return DbType.MYSQL.getDb().equals(dbType);
    }

    /**
     * 在公共参数上填入 MySQL 自增、列注释、时间默认值和生成列属性。
     * 列注释用单引号字面量保存，内容中的单引号按 SQL 规则转义。
     *
     * @param ddlFieldInfo 需要生成 MySQL 列属性的字段定义
     * @return 结合通用规则和 MySQL 规则的模板参数
     */
    @Override
    public Map<String, String> getTemplateParams(DDLFieldInfo ddlFieldInfo) {
        OpConfig opConfig = this.getOpContext().getOpConfig();
        Map<String, String> templateParams = super.getTemplateParams(ddlFieldInfo);
        Class<?> fieldClass = ddlFieldInfo.getFieldClass();
        CheckUtils.notNull(fieldClass, "fieldClass");

        if (ddlFieldInfo.isAutoIncrement() && opConfig.isNumberDefaultType(fieldClass) && ddlFieldInfo.isPrimary()) {
            templateParams.put(AUTO_INCREMENT, "auto_increment");
        }

        String comment = ddlFieldInfo.getComment();
        if (StrUtil.isNotBlank(comment)) {
            templateParams.put(COMMENTS, "comment " + getOpContext().getOpConfig().wrapSingleQuote(comment));
        }

        /*
         * 沿用当前生成规则，移除这些大对象或 JSON 列以及主键列的默认值。
         */
        MySQLFieldType oracleFieldType = getMysqlFieldType(fieldClass, ddlFieldInfo);
        if (ListTs.asList(MySQLFieldType.BLOB, MySQLFieldType.TEXT, MySQLFieldType.LONGTEXT, MySQLFieldType.JSON).contains(oracleFieldType) || ddlFieldInfo.isPrimary()) {
            templateParams.remove(DEFAULT);
        } else if (opConfig.isDateDefaultType(fieldClass)) {
            if (ddlFieldInfo.isDefTime()) {
                String currentTimeFunc = getCurrentTimeFunctionName(oracleFieldType);
                templateParams.put(DEFAULT, "default " + currentTimeFunc);
            } else {
                templateParams.remove(DEFAULT);
            }
        }

        /*
         * 将生成表达式置于字段属性之前，并拼接显式指定的列存储方式。
         */
        /*
         * 未指定列存储方式时交由 MySQL 按其默认规则处理。
         */
        String generatedAlwaysAs = ddlFieldInfo.getGeneratedAlwaysAs();
        if (StrUtil.isNotBlank(generatedAlwaysAs)) {
            String generatedAlwaysAsModel = StrUtil.blankToDefault(ddlFieldInfo.getGeneratedAlwaysAsModel(), "");
            generatedAlwaysAsModel = StrUtil.isNotBlank(generatedAlwaysAsModel) ? SP.SPACE + generatedAlwaysAsModel : generatedAlwaysAsModel;
            if (ddlFieldInfo.isGeneratedAlwaysAsNotNull()) {
                generatedAlwaysAsModel += " not null";
            }
            templateParams.put(BEFORE, "generated always as (" + generatedAlwaysAs + ")" + generatedAlwaysAsModel);
        }


        return templateParams;
    }

    /**
     * 根据 MySQL 日期或时间列类型选取当前值表达式。
     *
     * @param mysqlFieldType 数据库日期、时间或时间戳类型
     * @return 对应的当前日期或时间表达式，不支持时为 {@code null}
     */
    public String getCurrentTimeFunctionName(MySQLFieldType mysqlFieldType) {
        MySQLFieldType datetime = MySQLFieldType.DATETIME;
        MySQLFieldType timestamp = MySQLFieldType.TIMESTAMP;
        if (datetime == mysqlFieldType || timestamp == mysqlFieldType) return "current_timestamp";
        MySQLFieldType date = MySQLFieldType.DATE;
        if (date == mysqlFieldType) return "current_date";
        MySQLFieldType time = MySQLFieldType.TIME;
        if (time == mysqlFieldType) return "current_time";
        return null;
    }


    /**
     * 根据字段实际配置选取 MySQL 类型并生成其定义。
     *
     * @param ddlFieldInfo 包含类型、长度、精度和可选属性的字段定义
     * @return 可用于 SQL 的 MySQL 类型文本
     */
    @Override
    public String getDataType(DDLFieldInfo ddlFieldInfo) {
        Class<?> fieldClass = ddlFieldInfo.getFieldClass();
        MySQLFieldType mysqlFieldType = getMysqlFieldType(fieldClass, ddlFieldInfo);
        CheckUtils.notNullMsg(mysqlFieldType, fieldClass.getName() + "【" + ddlFieldInfo.getDataType() + "】" + ":can not select db field type!");
        return getDataTypeByMySQLFieldType(mysqlFieldType, ddlFieldInfo);
    }

    /**
     * 根据 MySQL 列参数规则处理特殊长度，其余参数交给统一渲染器。
     *
     * @param type 已根据字段声明或 Java 类型选定的列类型
     * @param field 实体字段或元数据定义，超长文本转换时回写实际类型
     * @return 包含必要长度或精度的 SQL 类型
     * @throws NumberFormatException 显式长度或小数位不是整数时抛出
     * @throws easy4j.infra.common.exception.EasyException 枚举或集合未指定成员时抛出
     */
    public String getDataTypeByMySQLFieldType(MySQLFieldType type, DDLFieldInfo field) {
        int length = requestedLength(type, field);
        switch (type) {
            case BIT -> length = length > 0 ? length : FieldTypeDefaults.BIT_LENGTH;
            case VARCHAR, CHAR -> {
                if (length >= 65535) {
                    field.setDataType(MySQLFieldType.LONGTEXT.getFieldType());
                    return field.getDataType();
                }
            }
        }
        return renderType(type, field, length);
    }


    /**
     * 优先识别 JSON 和大对象标记，再根据显式数据库类型或 Java 类型选择 MySQL 类型。
     *
     * @param fieldClass 字段的 Java 类型
     * @param ddlFieldInfo 包括显式数据库类型及相关标记的字段定义
     * @return 匹配的 MySQL 类型，无法识别时为空
     */
    public MySQLFieldType getMysqlFieldType(Class<?> fieldClass, DDLFieldInfo ddlFieldInfo) {
        String dataType = ddlFieldInfo.getDataType();
        if (ddlFieldInfo.isJson()) {
            return MySQLFieldType.JSON;
        }
        if (ddlFieldInfo.isLob()) {
            return MySQLFieldType.LONGTEXT;
        }
        MySQLFieldType mySQLFieldType;
        if (dataType != null) {
            mySQLFieldType = MySQLFieldType.getFromDataType(dataType);
            if (null == mySQLFieldType) {
                mySQLFieldType = MySQLFieldType.getByClass(fieldClass);
            }
        } else {
            mySQLFieldType = MySQLFieldType.getByClass(fieldClass);
        }
        return mySQLFieldType;
    }
}
