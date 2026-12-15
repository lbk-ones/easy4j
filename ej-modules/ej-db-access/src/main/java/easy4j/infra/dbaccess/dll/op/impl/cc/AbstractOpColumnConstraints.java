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
import io.github.lbkones.pure.collection.MapUtil;
import easy4j.infra.common.enums.DbType;
import easy4j.infra.common.header.CheckUtils;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.SP;
import easy4j.infra.common.utils.json.JacksonUtil;
import easy4j.infra.dbaccess.dll.DDLFieldInfo;
import easy4j.infra.dbaccess.dll.FieldType;
import easy4j.infra.dbaccess.dll.FieldTypeDefaults;
import io.github.lbkones.pure.collection.ArrayUtil;
import easy4j.infra.dbaccess.dll.op.OpConfig;
import easy4j.infra.dbaccess.dll.op.OpContext;
import easy4j.infra.dbaccess.dll.op.api.OpColumnConstraints;
import lombok.Getter;
import org.checkerframework.checker.nullness.qual.Nullable;

import java.util.Map;
import java.util.stream.Collectors;

/**
 * 提供字段 SQL 的通用生成逻辑，并允许不同数据库扩展列模板和属性。
 *
 * @author bokun.li
 */
@Getter
public abstract class AbstractOpColumnConstraints implements OpColumnConstraints {

    /*
     * 列渲染器使用的操作上下文，包含连接、方言和命名配置。
     */
    private OpContext opContext;
    /*
     * 登记当前模板支持的占位符名称。
     */
    private static final Map<String, String> FIELD_MAP = MapUtil.newHashMap();
    /*
     * 保存方言额外提供的模板值，同名值优先于从模型提取的值。
     */
    private final Map<String, String> extParamMap = MapUtil.newHashMap();
    /*
     * 声明生成列定义的模板参数。
     */
    public static final String GENERATED_ALWAYS_AS = "GENERATED_ALWAYS_AS";
    /*
     * 声明列禁止为空的模板参数。
     */
    public static final String NOT_NULL = "NOT_NULL";
    /*
     * 声明字段默认值的模板参数。
     */
    public static final String DEFAULT = "DEFAULT";
    /*
     * 声明检查约束的模板参数。
     */
    public static final String CHECK = "CHECK";
    /*
     * 声明列级唯一约束的模板参数。
     */
    public static final String UNIQUE = "UNIQUE";
    /*
     * 声明列级主键约束的模板参数。
     */
    public static final String PRIMARY_KEY = "PRIMARY_KEY";
    /*
     * 声明列内注释的模板参数，支持情况由方言决定。
     */
    public static final String COMMENTS = "COMMENTS";
    /*
     * 声明引用约束的模板参数。
     */
    public static final String REFERENCES = "REFERENCES";
    /*
     * 声明自增属性的模板参数，由支持的方言填充。
     */
    public static final String AUTO_INCREMENT = "AUTO_INCREMENT";
    /*
     * 保留在默认列属性之后插入方言片段的位置。
     */
    public static final String AFTER = "AFTER";
    /*
     * 保留在默认列属性之前插入方言片段的位置。
     */
    public static final String BEFORE = "BEFORE";

    static {
        FIELD_MAP.put(GENERATED_ALWAYS_AS, GENERATED_ALWAYS_AS);
        FIELD_MAP.put(NOT_NULL, NOT_NULL);
        FIELD_MAP.put(DEFAULT, DEFAULT);
        FIELD_MAP.put(CHECK, CHECK);
        FIELD_MAP.put(UNIQUE, UNIQUE);
        FIELD_MAP.put(PRIMARY_KEY, PRIMARY_KEY);
        FIELD_MAP.put(COMMENTS, COMMENTS);
        FIELD_MAP.put(REFERENCES, REFERENCES);
        FIELD_MAP.put(AUTO_INCREMENT, AUTO_INCREMENT);
        FIELD_MAP.put(AFTER, AFTER);
        FIELD_MAP.put(BEFORE, BEFORE);
    }

    /**
     * 登记模板占位符及其附加值，供不同方言扩展公共列定义。
     *
     * @param field 模板占位符名称
     * @param value 用于填充占位符的 SQL 片段
     * @author bokun.li
     */
    public void put(String field, String value) {
        FIELD_MAP.putIfAbsent(field, field);
        extParamMap.putIfAbsent(field, value);
    }

    /**
     * 提供标准字段属性的排列顺序。
     *
     * @return 包含检查、默认值、注释等占位符的列约束模板
     */
    public String getTemplate() {
        return "[" + BEFORE + "] [" + NOT_NULL + "] [" + DEFAULT + "] [" + CHECK + "] [" + UNIQUE + "] [" + PRIMARY_KEY + "] [" + AUTO_INCREMENT + "] [" + REFERENCES + "] [" + GENERATED_ALWAYS_AS + "] [" + COMMENTS + "] [" + AFTER + "]";
    }

    /**
     * 根据字段属性为模板提供非空、默认值和需要在列级输出的约束。
     * 方言实现可进一步调整时间默认值、自增、生成列或注释。
     *
     * @param ddlFieldInfo 提供 Java 类型、默认值和约束声明的字段定义
     * @return 可由方言继续补充的模板参数映射
     * @author bokun.li
     */
    public Map<String, String> getTemplateParams(DDLFieldInfo ddlFieldInfo) {
        Class<?> fieldClass = ddlFieldInfo.getFieldClass();
        OpConfig opConfig = this.getOpContext().getOpConfig();
        CheckUtils.notNull(fieldClass, "fieldClass");
        Map<@Nullable String, @Nullable String> pm = MapUtil.newHashMap();
        if (ddlFieldInfo.isNotNull()) {
            pm.put(NOT_NULL, "not null");
        }
        String def = ddlFieldInfo.getDef();
        /*
         * 移除驱动返回的默认值表达式外围空白，兼容 H2 的返回格式。
         */
        def = StrUtil.trim(def);
        int defNum = ddlFieldInfo.getDefNum();
        if (!ddlFieldInfo.isPrimary()) {
            /*
             * 通用规则处理普通默认值，时间类型的当前值表达式由方言指定。
             */
            if (StrUtil.isNotBlank(def)) {
                if (opConfig.isNumberDefaultType(fieldClass)) {
                    boolean isNum = true;
                    try {
                        Integer.parseInt(def);
                    } catch (Exception e) {
                        isNum = false;
                    }
                    if (isNum) pm.put(DEFAULT, "default " + def);
                } else {
                    String source = ddlFieldInfo.getSource();
                    if (!StrUtil.equals("1", source)) {
                        pm.put(DEFAULT, "default " + opConfig.wrapSingleQuote(def));
                    } else {
                        String dbType = this.opContext.getDbType();
                        /*
                         * PostgreSQL 的默认值表达式可能附带类型转换，按通用复制规则提取转换符前的值。
                         */
                        if (StrUtil.isNotBlank(def) && !def.endsWith("'")) {
                            String[] split = ListTs.split(def, "::");
                            def = ListTs.get(split, 0);
                        }
                        /*
                         * 按 Oracle 和 SQL Server 列定义规则将布尔默认值转换为数字。
                         */
                        if (DbType.ORACLE.getDb().equalsIgnoreCase(dbType) || DbType.SQL_SERVER.getDb().equalsIgnoreCase(dbType)){
                            if(ListTs.equalIgnoreCase(ListTs.asList("false","true"),def)){
                                if("false".equalsIgnoreCase(def)){
                                    def = "0";
                                }else if("true".equalsIgnoreCase(def)){
                                    def = "1";
                                }
                            }
                        }
                        /*
                         * 布尔类型使用表达式本身，无需转为字符串字面量。
                         */
                        boolean isBool = fieldClass == boolean.class || fieldClass == Boolean.class;
                        /*
                         * 由数据库元数据还原字符串默认值时，保留已有单引号。
                         */
                        if(!isBool && StrUtil.isNotBlank(def) && !StrUtil.isWrap(def,"'","'")){
                            def = StrUtil.wrap(def,"'","'");
                        }
                        pm.put(DEFAULT, "default " + def);

                    }
                }
            } else if (defNum != -1) {
                pm.put(DEFAULT, "default " + defNum);
            }
            /*
             * 只有通过 JSON 校验的文本可以作为 JSON 列的默认值。
             */
            if (ddlFieldInfo.isJson() && StrUtil.isNotBlank(def)) {
                if (!JacksonUtil.isValidJson(def)) {
                    pm.remove(DEFAULT);
                }
            }
        }
        if (ddlFieldInfo.isGenConstraint()) {
            String check = ddlFieldInfo.getCheck();
            if (StrUtil.isNotBlank(check)) {
                pm.put(CHECK, "check (" + check + ")");
            }
            if (ddlFieldInfo.isUnique()) {
                pm.put(UNIQUE, "unique");
            }
            if (ddlFieldInfo.isPrimary()) {
                pm.put(PRIMARY_KEY, "primary key");
            }
        }
        return pm;
    }

    /**
     * 绑定列定义生成所使用的上下文。
     *
     * @param opContext 提供方言、连接和类型配置的操作上下文
     */
    @Override
    public void setOpContext(OpContext opContext) {
        this.opContext = opContext;
    }

    /**
     * 使用通用模板和方言补充的参数生成列约束片段。
     *
     * @param ddlFieldInfo 要生成约束的字段定义
     * @return 已完成填值的约束 SQL
     */
    @Override
    public String getColumnConstraints(DDLFieldInfo ddlFieldInfo) {
        CheckUtils.notNull(ddlFieldInfo, "ddlFieldInfo");
        CheckUtils.notNull(this.opContext, "opContext");
        CheckUtils.checkByPath(ddlFieldInfo, "fieldClass");
        CheckUtils.checkByPath(this.opContext, "opConfig");
        OpConfig opConfig = this.opContext.getOpConfig();
        return opConfig.patchStrWithTemplate(ddlFieldInfo, getTemplate(), FIELD_MAP, extParamMap, this::getTemplateParams);
    }

    /**
     * 按全局列名规则和方言转义方式输出字段名称。
     *
     * @param ddlFieldInfo 提供原始列名的字段定义
     * @return 可直接用于 SQL 的列名
     */
    @Override
    public String getFieldName(DDLFieldInfo ddlFieldInfo) {
        String name = ddlFieldInfo.getName();
        CheckUtils.notNull(name, "name");
        return this.getOpContext().getOpConfig().getColumnNameAndEscape(name, this.getOpContext().getConnection(), false);
    }

    /**
     * 读取调用方要求的长度或总位数，供各方言先处理超长列和特殊精度。
     * 固定类型与成员列表没有数字长度，忽略来源列携带的显示宽度。
     *
     * @param type 已解析的目标产品类型
     * @param field 非空字段定义，首个显式参数优先于 dataLength
     * @return 请求的长度或精度，未填写时返回零
     * @throws NumberFormatException 显式长度不是整数时抛出
     */
    protected int requestedLength(FieldType type, DDLFieldInfo field) {
        if (type.getParameters() == FieldType.Parameters.NONE || type.getParameters() == FieldType.Parameters.MEMBERS) {
            return 0;
        }
        String[] attributes = field.getDataTypeAttr();
        if (ArrayUtil.isNotEmpty(attributes) && StrUtil.isNotBlank(attributes[0])) {
            return Integer.parseInt(attributes[0].trim());
        }
        return field.getDataLength();
    }

    /**
     * 用产品枚举声明的参数形式拼出完整列类型，所有数值按十进制原样写入 SQL。
     * 直接声明的零小数位应予保留，注解中未赋值的 dataDecimal 则按配置补齐。
     *
     * @param type 已选定的数据库类型
     * @param field 待建列的字段定义，显式第二参数指定小数位
     * @param length 经过方言边界处理的长度或精度，非正值使用统一默认值
     * @return 不含约束的 SQL 类型表达式
     * @throws NumberFormatException 显式小数位不是整数时抛出
     */
    protected String renderType(FieldType type, DDLFieldInfo field, int length) {
        OpConfig config = getOpContext().getOpConfig();
        String[] attributes = field.getDataTypeAttr();
        switch (type.getParameters()) {
            case NONE:
                return type.getFieldType();
            case MEMBERS:
                CheckUtils.checkTrue(ArrayUtil.isEmpty(attributes), type.getFieldType() + " 必须指定 dataTypeAttr");
                String members = ListTs.asList(attributes).stream()
                        .map(config::wrapSingleQuote)
                        .collect(Collectors.joining(SP.COMMA));
                return type.sqlTemplate().replace("{0}", members);
            case LENGTH:
                int size = length > 0 ? length : config.getStrDefaultLength();
                return type.sqlTemplate().replace("{0}", String.valueOf(size));
            case OPTIONAL_PRECISION_SCALE:
            case PRECISION_SCALE:
                boolean optional = type.getParameters() == FieldType.Parameters.OPTIONAL_PRECISION_SCALE;
                int precision = length > 0 ? length : config.getNumLengthDefaultLength();
                int scale = field.getDataDecimal();
                if (attributes != null && attributes.length > 1 && StrUtil.isNotBlank(attributes[1])) {
                    scale = Integer.parseInt(attributes[1].trim());
                } else if (scale <= 0 && !"1".equals(field.getSource())) {
                    /*
                     * JDBC 反向读取的零小数位属于实际表定义，仅为未配置的实体补默认小数位。
                     * 未指定浮点精度时保留数据库原生范围，避免套用定点数默认值缩小范围。
                     */
                    if (optional && length <= 0) {
                        return type.getFieldType();
                    }
                    scale = optional ? FieldTypeDefaults.FLOAT_SCALE : config.getNumDecimalDefaultLength();
                }
                /*
                 * 沿用小精度列的兼容规则，避免生成小数位大于总位数的声明。
                 */
                return type.sqlTemplate()
                        .replace("{0}", String.valueOf(precision))
                        .replace("{1}", String.valueOf(scale > precision ? 0 : scale));
            default:
                throw new IllegalArgumentException("无法解析列参数 " + type.getParameters());
        }
    }

    /**
     * 提供供具体数据库重写的类型生成入口。
     *
     * @param ddlFieldInfo 待生成数据库类型的字段定义
     * @return 当前通用实现返回 {@code null}
     */
    @Override
    public String getDataType(DDLFieldInfo ddlFieldInfo) {
        return null;
    }

    /**
     * 提供供具体数据库补充类型属性的入口。
     *
     * @param ddlFieldInfo 待补充数据类型属性的字段定义
     * @return 当前通用实现返回 {@code null}
     */
    @Override
    public String getDataTypeExtra(DDLFieldInfo ddlFieldInfo) {
        return null;
    }

    /**
     * 复用方言填充后的默认值模板参数，去掉默认值关键字以便比较实际结构。
     *
     * @param field 需要提取默认表达式的字段定义
     * @return 不含默认值关键字的表达式，未生成默认值时为 {@code null}
     */
    @Override
    public String getDefaultExpression(DDLFieldInfo field) {
        String clause = getTemplateParams(field).get(DEFAULT);
        return clause == null ? null : clause.substring("default ".length()).trim();
    }

    /**
     * 合并转义列名、数据库类型、额外类型属性和列约束，省略未生成的片段。
     *
     * @param ddlFieldInfo 要转换成 SQL 的字段定义
     * @return 可嵌入建表或加列语句的完整列定义
     */
    @Override
    public String getCreateColumnSql(DDLFieldInfo ddlFieldInfo) {
        String fieldName = getFieldName(ddlFieldInfo);
        String dataType = getDataType(ddlFieldInfo);
        String dataTypeExtra = getDataTypeExtra(ddlFieldInfo);
        String columnConstraints = getColumnConstraints(ddlFieldInfo);
        return ListTs.asList(fieldName, dataType, dataTypeExtra, columnConstraints).stream().filter(StrUtil::isNotBlank).collect(Collectors.joining(SP.SPACE));
    }
}
