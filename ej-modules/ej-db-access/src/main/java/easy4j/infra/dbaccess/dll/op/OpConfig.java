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
package easy4j.infra.dbaccess.dll.op;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.crypto.digest.DigestUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.db.sql.Wrapper;
import com.google.common.collect.Maps;
import easy4j.infra.common.enums.DbType;
import easy4j.infra.common.utils.ListTs;
import easy4j.infra.common.utils.RegexEscapeUtils;
import easy4j.infra.common.utils.SP;
import easy4j.infra.dbaccess.dialect.DialectFactory;
import easy4j.infra.dbaccess.dialect.Dialect;
import easy4j.infra.dbaccess.dll.*;

import easy4j.infra.dbaccess.dll.idx.DDLIndexInfo;
import lombok.Data;
import lombok.experimental.Accessors;

import java.sql.Connection;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 保存 DDL 的命名和执行选项，提供标识符转义、模板填充、类型识别及名称生成方法。
 *
 * @author bokun.li
 */
@Data
@Accessors(chain = true)
public class OpConfig {
    /**
     * 识别方括号占位符，不解析填充完成后的值。
     */
    private static final Pattern TEMPLATE_PARAMETER = Pattern.compile("\\[([A-Za-z][A-Za-z_0-9]*)]");
    /**
     * 是否将列名转换为下划线形式。
     */
    private boolean toUnderLine = true;

    /**
     * 是否将标识符统一转换为小写。
     */
    private boolean toLowCase;

    /**
     * 是否将标识符统一转换为大写。
     */
    private boolean toUpperCase;


    /*
     * 是否在组合操作入口自动执行生成的 DDL。默认只返回语句。
     */
    private boolean autoExeDDL;

    /*
     * 从 Oracle 实体生成字段时，是否自动转换为大写。
     */
    private boolean oracleAutoUpperCase = false;

    /*
     * 从 DB2 实体生成字段时，是否自动转换为大写。
     */
    private boolean db2AutoUpperCase = false;

    /*
     * 从 PostgreSQL 实体生成字段时，是否自动转换为小写。
     */
    private boolean pgAutoLowerCase = false;

    /*
     * 从 H2 实体生成字段时，是否自动转换为大写。
     */
    private boolean h2AutoUpperCase = false;


    /**
     * 维护各数据库方言使用的标识符前后引用符。
     */
    public static Map<String, Wrapper> dbVsWrapper = Maps.newHashMap();

    static {
        dbVsWrapper.put(DbType.MYSQL.getDb(), new Wrapper('`', '`'));
        dbVsWrapper.put(DbType.ORACLE.getDb(), new Wrapper('"', '"'));
        dbVsWrapper.put(DbType.H2.getDb(), new Wrapper('"', '"'));
        dbVsWrapper.put(DbType.POSTGRE_SQL.getDb(), new Wrapper('"', '"'));
        dbVsWrapper.put(DbType.SQL_SERVER.getDb(), new Wrapper('[', ']'));
        dbVsWrapper.put(DbType.DB2.getDb(), new Wrapper('"', '"'));
        dbVsWrapper = Collections.unmodifiableMap(dbVsWrapper);
    }

    /**
     * 根据配置将列名转换为下划线形式，并按启用的选项统一大小写。
     *
     * @param columnName 原始列名
     * @return 转换后的列名
     */
    public String getColumnName(String columnName) {
        if (toUnderLine) {
            columnName = StrUtil.toUnderlineCase(columnName);
        }
        if (toLowCase || toUpperCase) {
            columnName = toLowCase ? columnName.toLowerCase(Locale.ROOT) : columnName.toUpperCase(Locale.ROOT);
        }

        return columnName;
    }

    /**
     * 根据连接确定数据库方言，再规范化并转义列名。
     *
     * @param columnName 原始列名
     * @param connection 用于确定数据库方言的 JDBC 连接
     * @param forceEscape 是否强制给未引用的列名加方言引号
     * @return 可拼入 SQL 的列名
     */
    public String getColumnNameAndEscape(String columnName, Connection connection, boolean forceEscape) {
        return getColumnNameAndEscape(columnName, DialectFactory.get(connection), forceEscape);
    }

    /**
     * 按指定方言转义列名。已显式引用的名称直接保留，以免改写带大小写语义的标识符。
     *
     * @param columnName 原始或已引用的列名
     * @param dialect 提供引用和转义规则的数据库方言
     * @param forceEscape 是否强制给未引用的列名加方言引号
     * @return 可拼入 SQL 的列名
     */
    public String getColumnNameAndEscape(String columnName, Dialect dialect, boolean forceEscape) {
        if (!Objects.equals(columnName, dialect.unescape(columnName))) return columnName;
        return escapeCn(getColumnName(columnName), dialect, forceEscape);
    }

    /**
     * 根据选项转换名称的大小写，并按调用方要求选择是否启用下划线转换。
     *
     * @param name_ 需要转换的原始名称
     * @param isToUnderline 是否允许应用当前配置的下划线命名规则
     * @return 规范化后的名称，空白输入返回空字符串
     */
    public String autoCase(String name_, boolean isToUnderline){
        if(StrUtil.isBlank(name_))return "";

        String name = name_;
        if(isToUnderline){
            if (toUnderLine) {
                name = StrUtil.toUnderlineCase(name);
            }
        }
        if (toLowCase || toUpperCase) {
            name = toLowCase ? name.toLowerCase(Locale.ROOT) : name.toUpperCase(Locale.ROOT);
        }
        return name;
    }

    /**
     * 通过连接确定方言并转义单个 SQL 标识符。
     *
     * @param name 等待转义的标识符，可以已带引号
     * @param connection 用于确定方言的 JDBC 连接
     * @param forceEscape 是否按方言强制引用未加引号的名称
     * @return 转义后的 SQL 标识符
     * @author bokun.li
     */
    public String escapeCn(String name, Connection connection, boolean forceEscape) {
        return escapeCn(name, DialectFactory.get(connection), forceEscape);
    }

    /**
     * 按方言转义单个标识符并保留已有引用，避免对同一个名称重复加引号。
     *
     * @param name 原始或已引用的标识符
     * @param dialect 提供标识符引用规则的方言
     * @param forceEscape 是否对未引用名称强制加引号
     * @return 转义后的 SQL 标识符
     */
    private String escapeCn(String name, Dialect dialect, boolean forceEscape) {
        if (!Objects.equals(name, dialect.unescape(name))) {
            return name;
        }
        if (forceEscape) {
            return dialect.forceEscape(name);
        } else {
            return dialect.escape(name);
        }
    }

    /**
     * 按指定分隔符拆分名称，对各部分分别转换大小写并转义。
     *
     * @param str 由一个或多个标识符组成的字符串
     * @param comma 分隔相邻标识符的原始分隔符
     * @param connection 用于确定方言的 JDBC 连接
     * @param forceEscape 是否强制引用各名称
     * @return 转义后按原分隔符拼接的字符串
     * @author bokun.li
     */
    public String splitStrAndEscape(String str, String comma, Connection connection, boolean forceEscape) {
        if (StrUtil.isBlank(str) || StrUtil.isBlank(comma)) return str;
        String s = RegexEscapeUtils.escapeRegex(comma);
        String[] split = str.split(s);
        List<String> list = ListTs.asList(split);
        return list.stream().map(e -> escapeCn(autoCase(e, false), connection, forceEscape)).collect(Collectors.joining(comma));
    }

    /**
     * 根据全局大小写选项转换文本。
     *
     * @param txt 待转换的文本
     * @return 按当前配置处理后的文本
     */
    public String getTxt(String txt) {
        if (toLowCase || toUpperCase) {
            txt = toLowCase ? txt.toLowerCase() : txt.toUpperCase();
        }
        return txt;
    }


    /**
     * 在文本两侧各包裹两个单引号。
     *
     * @param txt 要包裹的原始文本
     * @return 包裹后的文本
     */
    public String wrapQuote(String txt) {
        return StrUtil.wrap(txt, SP.SINGLE_QUOTE + SP.SINGLE_QUOTE, SP.SINGLE_QUOTE + SP.SINGLE_QUOTE);
    }

    /**
     * 将原始文本渲染为 SQL 字符串字面量。内容中的单引号通过重复一次转义。
     *
     * @param txt 注释或默认值等要拼入 SQL 的原始文本
     * @return 已加单引号并完成转义的字面量，输入为空时返回 {@code null}
     */
    public String wrapSingleQuote(String txt) {
        return txt == null ? null : "'" + txt.replace("'", "''") + "'";
    }


    /**
     * 通过对应方言的类型映射获得数据库类型对应的首选 Java 类型。
     *
     * @param typeName 数据库返回的类型名
     * @param dbType 用于选择类型映射的数据库类型
     * @return 首选 Java 类型，未找到映射时为 {@code null}
     */
    @Deprecated
    public Class<?> getJavaClassByTypeNameAndDbType(String typeName, String dbType) {
        if (StrUtil.equalsIgnoreCase(DbType.MYSQL.getDb(), dbType)) {
            return Optional.ofNullable(MySQLFieldType.getFromDataType(typeName)).map(MySQLFieldType::getJavaTypes).map(e -> e.length > 0 ? e[0] : null).orElse(null);
        } else if (StrUtil.equalsIgnoreCase(DbType.POSTGRE_SQL.getDb(), dbType)) {
            return Optional.ofNullable(PgSQLFieldType.getFromDataType(typeName)).map(PgSQLFieldType::getJavaTypes).map(e -> e.length > 0 ? e[0] : null).orElse(null);
        } else if (StrUtil.equalsIgnoreCase(DbType.ORACLE.getDb(), dbType)) {
            return Optional.ofNullable(OracleFieldType.getFromDataType(typeName)).map(OracleFieldType::getJavaTypes).map(e -> e.length > 0 ? e[0] : null).orElse(null);
        } else if (StrUtil.equalsIgnoreCase(DbType.H2.getDb(), dbType)) {
            return Optional.ofNullable(H2SqlFieldType.getFromDataType(typeName)).map(H2SqlFieldType::getJavaTypes).map(e -> e.length > 0 ? e[0] : null).orElse(null);
        } else if (StrUtil.equalsIgnoreCase(DbType.SQL_SERVER.getDb(), dbType)) {
            return Optional.ofNullable(SqlServerFieldType.getFromDataType(typeName)).map(SqlServerFieldType::getJavaTypes).map(e -> e.length > 0 ? e[0] : null).orElse(null);
        }
        return null;
    }


    /**
     * 检查映射内能否按原始键、大小写变化或下划线形式找到对应值。
     *
     * @param <R> 映射的值类型
     * @param map 包含名称和值的映射
     * @param key 要匹配的名称
     * @return 查找到非空值时返回 {@code true}
     */
    public <R> boolean isMatchMapIgnoreCase(Map<String, R> map, String key) {
        R matchMapIgnoreCase = getMatchMapIgnoreCase(map, key);
        return matchMapIgnoreCase != null;
    }

    /**
     * 先查原始键，再尝试大小写和下划线形式，以兼容不同命名约定。
     *
     * @param <R> 映射的值类型
     * @param map 包含名称和值的映射
     * @param key 要匹配的名称
     * @return 匹配的值，没有匹配时为 {@code null}
     */
    public <R> R getMatchMapIgnoreCase(Map<String, R> map, String key) {
        if (ObjectUtil.isNotEmpty(map) && ObjectUtil.isNotEmpty(key)) {
            R res = null;
            R r = map.get(key);
            if (r == null) {
                R r2 = map.get(key.toLowerCase());
                if (r2 == null) {
                    R r3 = map.get(key.toUpperCase());
                    if (r3 != null) {
                        res = r3;
                    }
                } else {
                    res = r2;
                }
            } else {
                res = r;
            }
            return res;
        }
        return null;
    }

    /**
     * 判断数据库类型名是否属于对应方言识别的 JSON 类型。
     *
     * @param typeName 数据库字段类型名
     * @param dbType 用于解释类型名的数据库类型
     * @return 该方言将此类型识别为 JSON 时返回 {@code true}
     */
    @Deprecated
    public boolean isJson(String typeName, String dbType) {
        if (StrUtil.equalsIgnoreCase(DbType.MYSQL.getDb(), dbType)) {
            return MySQLFieldType.getFromDataType(typeName) == MySQLFieldType.JSON;
        } else if (StrUtil.equalsIgnoreCase(DbType.POSTGRE_SQL.getDb(), dbType)) {
            PgSQLFieldType fromDataType = PgSQLFieldType.getFromDataType(typeName);
            return fromDataType == PgSQLFieldType.JSON || fromDataType == PgSQLFieldType.JSONB;
        } else if (StrUtil.equalsIgnoreCase(DbType.H2.getDb(), dbType)) {
            H2SqlFieldType fromDataType = H2SqlFieldType.getFromDataType(typeName);
            return fromDataType == H2SqlFieldType.JSON;
        }
        return false;
    }

    /**
     * 判断数据库类型名是否属于对应方言识别的大对象或长文本类型。
     *
     * @param typeName 数据库字段类型名
     * @param dbType 用于解释类型名的数据库类型
     * @return 识别为大对象或长文本类型时返回 {@code true}
     */
    @Deprecated
    public boolean isLob(String typeName, String dbType) {
        if (StrUtil.equalsIgnoreCase(DbType.MYSQL.getDb(), dbType)) {
            return MySQLFieldType.getFromDataType(typeName) == MySQLFieldType.LONGTEXT;

        } else if (StrUtil.equalsIgnoreCase(DbType.POSTGRE_SQL.getDb(), dbType)) {
            PgSQLFieldType fromDataType = PgSQLFieldType.getFromDataType(typeName);
            return fromDataType == PgSQLFieldType.TEXT;
        } else if (StrUtil.equalsIgnoreCase(DbType.ORACLE.getDb(), dbType)) {
            OracleFieldType fromDataType1 = OracleFieldType.getFromDataType(typeName);
            return fromDataType1 == OracleFieldType.CLOB;
        } else if (StrUtil.equalsIgnoreCase(DbType.H2.getDb(), dbType)) {
            H2SqlFieldType fromDataType1 = H2SqlFieldType.getFromDataType(typeName);
            return fromDataType1 == H2SqlFieldType.CLOB || fromDataType1 == H2SqlFieldType.TEXT;
        } else if (StrUtil.equalsIgnoreCase(DbType.SQL_SERVER.getDb(), dbType)) {
            SqlServerFieldType fromDataType1 = SqlServerFieldType.getFromDataType(typeName);
            return fromDataType1 == SqlServerFieldType.VARCHAR_MAX || fromDataType1 == SqlServerFieldType.NVARCHAR_MAX || fromDataType1 == SqlServerFieldType.TEXT || fromDataType1 == SqlServerFieldType.NTEXT;
        }
        return false;
    }


    /**
     * 返回字符串字段未指定长度时采用的默认长度。
     *
     * @return 默认字符串列长度
     */
    public int getStrDefaultLength() {
        return 255;
    }

    /**
     * 返回定点数列未指定总位数时采用的默认精度。
     *
     * @return 默认总位数
     */
    public int getNumLengthDefaultLength() {
        return 6;
    }

    /**
     * 返回定点数列未指定小数位数时采用的默认值。
     *
     * @return 默认小数位数
     */
    public int getNumDecimalDefaultLength() {
        return 4;
    }

    /**
     * 识别本类支持按数字处理默认值的 Java 基本类型及对应包装类型。
     *
     * @param fieldClass 字段的 Java 类型
     * @return 属于数字默认值支持的类型时返回 {@code true}
     * @author bokun.li
     */
    public boolean isNumberDefaultType(Class<?> fieldClass) {
        return fieldClass == byte.class ||
                fieldClass == Byte.class ||
                fieldClass == int.class ||
                fieldClass == Integer.class ||
                fieldClass == long.class ||
                fieldClass == Long.class ||
                fieldClass == float.class ||
                fieldClass == Float.class ||
                fieldClass == double.class ||
                fieldClass == Double.class ||
                fieldClass == short.class ||
                fieldClass == Short.class;
    }

    /**
     * 识别本类支持按日期或时间处理默认值的 Java 类型。
     *
     * @param fieldClass 字段的 Java 类型
     * @return 属于日期或时间默认值支持的类型时返回 {@code true}
     */
    public boolean isDateDefaultType(Class<?> fieldClass) {

        return fieldClass == Date.class ||
                fieldClass == java.sql.Date.class ||
                fieldClass == java.sql.Timestamp.class ||
                fieldClass == java.sql.Time.class ||
                fieldClass == LocalTime.class ||
                fieldClass == LocalDate.class ||
                fieldClass == LocalDateTime.class;
    }

    /**
     * 把表模型中的模式和表名拼接为原始限定名。
     *
     * @param ddlTableInfo 提供表名和可选模式的表模型
     * @return 未经方言转义的表名或模式限定表名
     */
    public String getTableName(DDLTableInfo ddlTableInfo) {
        String tableName = ddlTableInfo.getTableName();
        String tableInfoSchema = ddlTableInfo.getSchema();
        return StrUtil.isNotBlank(tableInfoSchema) ? tableInfoSchema + SP.DOT + tableName : tableName;
    }

    /**
     * 分别转义模式和表名，再拼接为 SQL 限定名。各标识符中的点保留为名称内容。
     *
     * @param schema 目标模式名，留空时只返回表名
     * @param tableName 目标表名，可已带方言引号
     * @param connection 用于确定标识符转义方言的 JDBC 连接
     * @param forceEscape 是否强制引用未加引号的表名
     * @return 可用于建表或改表 SQL 的限定表名
     */
    public String qualifiedTableName(String schema, String tableName, Connection connection, boolean forceEscape) {
        String table = escapeCn(tableName, connection, forceEscape);
        return StrUtil.isBlank(schema) ? table : escapeCn(schema, connection, false) + SP.DOT + table;
    }


    /**
     * 读取模型和额外参数，删除未赋值的已知占位符，再填入其余参数。
     * 在填充值之前整理模板空格，使默认值和注释中的空格、引号及占位符字样原样保留。
     *
     * @param <T> 模板参数所对应的模型类型
     * @param ddlTableInfo 用于提取模板参数的数据对象
     * @param tempStr 包含方括号占位符的 SQL 模板
     * @param FIELD_MAP 本模板可识别的占位符名称映射
     * @param extParamMap 覆盖模型中同名值的额外参数
     * @param function 从输入对象生成模板参数映射的函数
     * @return 已完成填值的 SQL 文本
     * @author bokun.li
     */
    public <T> String patchStrWithTemplate(T ddlTableInfo, String tempStr, Map<String, String> FIELD_MAP, Map<String, String> extParamMap, Function<T, Map<String, String>> function) {
        Map<String, String> templateParams = function.apply(ddlTableInfo);
        if (CollUtil.isNotEmpty(extParamMap)) {
            templateParams.putAll(extParamMap);
        }
        String template = TEMPLATE_PARAMETER.matcher(tempStr).replaceAll(match ->
                FIELD_MAP.containsKey(match.group(1)) && !templateParams.containsKey(match.group(1))
                        ? "" : Matcher.quoteReplacement(match.group()));
        template = template.replaceAll(" +", " ").trim();
        return TEMPLATE_PARAMETER.matcher(template).replaceAll(match ->
                Matcher.quoteReplacement(templateParams.getOrDefault(match.group(1), match.group())));
    }

    /**
     * 移除模板中列出的占位符，并整理连续空格及首尾空白。
     *
     * @param FIELD_MAP 需要从模板中清除的占位符名称映射
     * @param template 待清理的模板文本
     * @return 清理后的模板文本
     * @author bokun.li
     */
    public String clearTemplate(Map<String, String> FIELD_MAP, String template) {
        /*
         * 按已登记的参数名清除留在模板中的占位符。
         */
        for (String s : FIELD_MAP.keySet()) {
            String wrap = StrUtil.wrap(s, SP.LEFT_SQ_BRACKET, SP.RIGHT_SQ_BRACKET);
            template = template.replace(wrap, "");
        }
        template = template.replaceAll(" +", " ");
        template = StrUtil.trim(template);
        if (template.endsWith("\n")) {
            template = StrUtil.replaceLast(template, "\n", "");
        }
        return StrUtil.trim(template);
    }


    /**
     * 将名称中不允许的字符替换成下划线，并合并连续下划线。
     *
     * @param wt 需要整理的名称
     * @return 清理后的名称，空白输入返回空字符串
     */
    public String replaceSpecialSymbol(String wt) {
        if (StrUtil.isBlank(wt)) return "";
        return wt.replaceAll("[^a-zA-Z0-9_\u4e00-\u9fa5]", "_").replaceAll("_+", "_");
    }

    /**
     * 为非空白文本添加可选前缀。
     *
     * @param prefix 要添加的前缀，空白时按空字符串处理
     * @param text 要添加前缀的文本
     * @return 拼接结果，原文本为空白时原样返回
     */
    public String concatPrefix(String prefix, String text) {
        if (StrUtil.isNotBlank(text)) {
            return StrUtil.blankToDefault(prefix, "") + text;
        }
        return text;
    }

    /**
     * 为非空白文本添加可选后缀。
     *
     * @param suffix 要添加的后缀，空白时按空字符串处理
     * @param text 要添加后缀的文本
     * @return 拼接结果，原文本为空白时原样返回
     */
    public String concatSuffix(String suffix, String text) {
        if (StrUtil.isNotBlank(text)) {
            return text + StrUtil.blankToDefault(suffix, "");
        }
        return text;
    }

    /**
     * 保留不超过 63 个字符的名称。更长的名称使用固定长度前缀加原名称摘要，保证重复生成时结果稳定。
     *
     * @param underLineName 需要限制长度的约束名或索引名
     * @return 原名称或缩短后的稳定名称
     */
    public String get63UnderLineName(String underLineName) {

        if (StrUtil.isBlank(underLineName)) return underLineName;
        if (underLineName.length() <= 63) return underLineName;
        return underLineName.substring(0, 50) + "_" + DigestUtil.sha256Hex(underLineName).substring(0, 12);
    }


    /**
     * 优先采用显式索引名。未指定时用索引类型或前缀、目标表名及索引键顺序生成名称。
     *
     * @param ddlIndexInfo 提供目标表名和可选索引前缀的索引定义
     * @param keys 按定义顺序提供的索引键
     * @param indexTypeName 可作为名称前缀的索引类型，例如唯一索引
     * @param opConfig 用于清理生成名称中特殊字符的配置
     * @param name 用户显式指定的索引名称
     * @return 显式名称或根据表和键生成的名称
     */
    public String compatibleGetIdxName(DDLIndexInfo ddlIndexInfo, String[] keys, String indexTypeName, OpConfig opConfig, String name) {
        if (StrUtil.isBlank(name) && keys != null && keys.length > 0) {
            String lowerCase = StrUtil.blankToDefault(StrUtil.blankToDefault(indexTypeName, "").toLowerCase(Locale.ROOT), ddlIndexInfo.getIndexNamePrefix());
            String collect = ListTs.asList(keys)
                    .stream()
                    .map(StrUtil::toUnderlineCase)
                    .collect(Collectors.joining("_"));

            collect = opConfig.replaceSpecialSymbol(collect);
            name = (StrUtil.isBlank(lowerCase) ? "" : (lowerCase + "_")) + "idx_" + ddlIndexInfo.getTableName().toLowerCase(Locale.ROOT) + "_" + collect;
            name = opConfig.replaceSpecialSymbol(name);
        }
        return name;
    }


}
