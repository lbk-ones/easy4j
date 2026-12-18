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
package io.github.lbkones.dbaccess.dll;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Getter;

import java.math.BigDecimal;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Date;
import java.util.List;

/**
 * H2 数据库字段类型枚举，包含版本支持、简介及对应Java类型
 * 枚举的顺序很重要，第一个类型代表同类默认值
 *
 * @author bokun.li
 * @date 2025/9/10
 */
@Getter
@JsonFormat(shape = JsonFormat.Shape.OBJECT)
public enum H2SqlFieldType implements FieldType {
    /*
     * 整数类型
     */
    INT("INT", Parameters.NONE, "",
            "4字节有符号整数，范围-2147483648~2147483647（同 PostgreSQL INT4/MySQL INT）",
            int.class, Integer.class),
    INTEGER("INTEGER", Parameters.NONE, "", "INT 的别名，4字节有符号整数", int.class, Integer.class),
    SMALLINT("SMALLINT", Parameters.NONE, "", "2字节有符号整数，范围-32768~32767", short.class, Short.class),
    TINYINT("TINYINT", Parameters.NONE, "", "1字节有符号整数，范围-128~127", byte.class, Byte.class),
    BIGINT("BIGINT", Parameters.NONE, "",
            "8字节有符号整数，范围-9223372036854775808~9223372036854775807",
            long.class, Long.class),

    /*
     * 小数类型
     */
    DECIMAL("DECIMAL", Parameters.PRECISION_SCALE, "",
            "高精度定点数，{0}=总位数(1~38)，{1}=小数位数(0~{0})，适合财务数据",
            BigDecimal.class),
    NUMERIC("NUMERIC", Parameters.PRECISION_SCALE, "", "DECIMAL 的别名，高精度定点数", BigDecimal.class),
    FLOAT("FLOAT", Parameters.NONE, "", "单精度浮点数，精度约6~7位有效数字（4字节）", float.class, Float.class),
    DOUBLE("DOUBLE", Parameters.NONE, "", "双精度浮点数，精度约15~17位有效数字（8字节）", double.class, Double.class),
    REAL("REAL", Parameters.NONE, "",
            "DOUBLE 的别名（H2 中 REAL 等价于 DOUBLE，与 PostgreSQL 不同）",
            double.class, Double.class),

    /*
     * 字符串类型
     */
    VARCHAR("VARCHAR", Parameters.LENGTH, "", "可变长度字符串，{0}=最大长度(1~65535，默认255)，无空格填充", String.class),
    CHARACTER_VARYING("CHARACTER VARYING", Parameters.LENGTH, "", "无限长度文本（无长度限制），存储大文本数据", String.class),
    CHAR("CHAR", Parameters.LENGTH, "", "固定长度字符串，{0}=长度(1~255，默认1)，不足补空格", char.class, Character.class),
    CHARACTER("CHARACTER", Parameters.LENGTH, "", "和CHAR一样", char.class, Character.class),
    TEXT("TEXT", Parameters.NONE, "", "无限长度文本（无长度限制），存储大文本数据", String.class),
    CLOB("CLOB", Parameters.NONE, "", "字符大对象，等价于 TEXT，适合超大型文本", String.class),
    CHARACTER_LARGE_OBJECT("CHARACTER LARGE OBJECT", Parameters.NONE, "",
            "字符大对象，等价于 TEXT，适合超大型文本",
            String.class),

    /*
     * 二进制类型
     */
    BINARY("BINARY", Parameters.LENGTH, "", "固定长度二进制数据，{0}=长度(1~65535)", byte[].class),
    VARBINARY("VARBINARY", Parameters.LENGTH, "", "可变长度二进制数据，{0}=最大长度(1~65535)", byte[].class),
    BLOB("BLOB", Parameters.NONE, "", "二进制大对象，无长度限制，存储图片、文件等二进制数据", byte[].class),

    /*
     * 日期时间类型
     */
    TIMESTAMP("TIMESTAMP", Parameters.NONE, "",
            "日期时间类型，格式'YYYY-MM-DD HH:MM:SS'，支持毫秒",
            Date.class, java.sql.Date.class, Timestamp.class, Timestamp.class, LocalDateTime.class),
    DATETIME("DATETIME", Parameters.NONE, "",
            "TIMESTAMP 的别名，日期时间类型",
            Date.class, LocalDateTime.class, Timestamp.class),
    TIMESTAMP_WITH_TIME_ZONE("TIMESTAMP WITH TIME ZONE", Parameters.NONE, "",
            "日期时间类型，格式'YYYY-MM-DD HH:MM:SS'，支持毫秒",
            Date.class, Timestamp.class, LocalDateTime.class),
    DATE("DATE", Parameters.NONE, "",
            "日期类型，格式'YYYY-MM-DD'，范围0001-01-01~9999-12-31",
            Date.class, LocalDate.class),
    TIME("TIME", Parameters.NONE, "", "时间类型，格式'HH:MM:SS'，支持毫秒（如'12:34:56.789'）", Time.class, LocalTime.class),

    /*
     * 布尔类型
     */
    BOOLEAN("BOOLEAN", Parameters.NONE, "",
            "布尔类型，取值 TRUE/FALSE/NULL（原生支持，无需模拟）",
            boolean.class, Boolean.class),
    BOOL("BOOL", Parameters.NONE, "", "BOOLEAN 的别名", boolean.class, Boolean.class),
    BIT("BIT", Parameters.NONE, "", "", boolean.class, Boolean.class),

    /*
     * 特殊类型
     */
    JSON("JSON", Parameters.NONE, "1.4.190+", "JSON 类型，验证语法并优化存储（H2 1.4.190+ 原生支持）", String.class),
    UUID("UUID", Parameters.NONE, "",
            "UUID 类型，自动生成/存储 UUID 格式字符串（如'xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx'）",
            String.class),
    GEOMETRY("GEOMETRY", Parameters.NONE, "", "GEOMETRY'）", String.class);

    private static final FieldTypeLookup<H2SqlFieldType> TYPES = new FieldTypeLookup<>(values());

    private final String fieldType;
    private final Parameters parameters;
    private final String supportedVersions;
    private final String description;
    private final List<Class<?>> javaTypes;

    /**
     * 记录 H2 列声明和双向映射所需的类型信息。
     *
     * @param fieldType 数据库识别的 SQL 类型名
     * @param parameters 列类型参数形式，固定参数直接包含在类型名中
     * @param supportedVersions 支持该类型的版本说明，空字符串表示未标注
     * @param description 类型用途和限制
     * @param javaTypes 可映射的 Java 类型，首项用于反向映射
     */
    H2SqlFieldType(String fieldType,
                   Parameters parameters,
                   String supportedVersions,
                   String description,
                   Class<?>... javaTypes) {
        this.fieldType = fieldType;
        this.parameters = parameters;
        this.supportedVersions = supportedVersions;
        this.description = description;
        this.javaTypes = List.of(javaTypes);
    }

    /**
     * 为原有调用方提供数组副本，避免修改枚举共享的类型映射。
     *
     * @return 与声明顺序一致的独立数组
     */
    public Class<?>[] getJavaTypes() {
        return javaTypes.toArray(Class<?>[]::new);
    }

    /**
     * 按声明顺序提供用于类型索引和反向映射的 Java 类型。
     *
     * @return 只读的类型列表
     */
    @Override
    public List<Class<?>> javaTypes() {
        return javaTypes;
    }

    /**
     * 查找 H2 列类型，优先匹配完整名称，再尝试去掉空白分隔的列修饰符。
     *
     * @param dataType 数据库类型名，可为空
     * @return 匹配的列类型，未命中时返回 null
     */
    public static H2SqlFieldType getFromDataType(String dataType) {
        return TYPES.byDeclaration(dataType);
    }

    /**
     * 优先匹配精确的 Java 类型，再按声明顺序匹配父类或接口。
     *
     * @param javaType 实体字段类型，可为空
     * @return 匹配的列类型，未命中时返回 null
     */
    public static H2SqlFieldType getByClass(Class<?> javaType) {
        return TYPES.byClass(javaType);
    }
}
