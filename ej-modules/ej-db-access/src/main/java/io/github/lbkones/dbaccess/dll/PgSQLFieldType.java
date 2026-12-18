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
 * PostgreSQL 字段类型枚举，包含版本支持、简介及对应Java类型
 * 枚举的顺序很重要，第一个类型代表同类默认值
 *
 * @author bokun.li
 * @date 2025/8/19
 */
@Getter
@JsonFormat(shape = JsonFormat.Shape.OBJECT)
public enum PgSQLFieldType implements FieldType {
    /*
     * 整数类型（PostgreSQL 无 unsigned，需通过 CHECK 约束实现）
     */
    INT("INT", Parameters.NONE, "", "INT4 的别名，4字节有符号整数", int.class, Integer.class),
    INT4("INT4", Parameters.NONE, "",
            "4字节有符号整数，范围-2147483648~2147483647（同 MySQL INT）",
            int.class, Integer.class),
    INT2("INT2", Parameters.NONE, "", "2字节有符号整数，范围-32768~32767（同 MySQL SMALLINT）", short.class, Short.class),
    BIGINT("BIGINT", Parameters.NONE, "", "INT8 的别名，8字节有符号整数", Long.class, long.class),
    INT8("INT8", Parameters.NONE, "",
            "8字节有符号整数，范围-9223372036854775808~9223372036854775807（同 MySQL BIGINT）",
            long.class, Long.class),
    SMALLINT("SMALLINT", Parameters.NONE, "",
            "INT2 的别名，2字节有符号整数",
            short.class, Short.class, byte.class, Byte.class),
    SERIAL("SERIAL", Parameters.NONE, "", "自增4字节整数（隐式关联序列），范围1~2147483647", int.class, Integer.class),
    BIGSERIAL("BIGSERIAL", Parameters.NONE, "",
            "自增8字节整数（隐式关联序列），范围1~9223372036854775807",
            long.class, Long.class),
    SMALLSERIAL("SMALLSERIAL", Parameters.NONE, "", "自增2字节整数（隐式关联序列），范围1~32767", short.class, Short.class),

    /*
     * 小数类型
     */
    DECIMAL("DECIMAL", Parameters.PRECISION_SCALE, "", "NUMERIC 的别名，高精度定点数", BigDecimal.class),
    NUMERIC("NUMERIC", Parameters.PRECISION_SCALE, "",
            "高精度定点数，M为总位数（1~1000），D为小数位数（0~M），适合财务数据（同 MySQL DECIMAL）",
            BigDecimal.class),
    REAL("REAL", Parameters.NONE, "", "4字节单精度浮点数，精度约6~7位有效数字（同 MySQL FLOAT）", float.class, Float.class),
    FLOAT8("FLOAT8", Parameters.NONE, "", "8字节单精度浮点数", float.class, Float.class),
    FLOAT4("FLOAT4", Parameters.NONE, "", "4字节单精度浮点数", float.class, Float.class),
    DOUBLE_PRECISION("DOUBLE PRECISION", Parameters.NONE, "",
            "8字节双精度浮点数，精度约15~17位有效数字（同 MySQL DOUBLE）",
            double.class, Double.class),

    /*
     * 字符串类型
     */
    VARCHAR("VARCHAR", Parameters.LENGTH, "",
            "可变长度字符串，M为最大长度（1~65535，默认无限长），无空格填充（同 MySQL VARCHAR）",
            String.class),
    CHAR("CHAR", Parameters.LENGTH, "",
            "固定长度字符串，M为长度（1~255，默认1），不足补空格（同 MySQL CHAR）",
            String.class, char.class, Character.class),
    TEXT("TEXT", Parameters.NONE, "", "无限长度文本（无M限制），存储大文本数据（覆盖 MySQL TINYTEXT~LONGTEXT 功能）", String.class),
    BPCHAR("BPCHAR", Parameters.LENGTH, "", "CHAR 的内部别名（Blank-Padded Char），固定长度字符串", String.class),

    /*
     * 二进制类型
     */
    BYTEA("BYTEA", Parameters.NONE, "", "存储二进制数据（覆盖 MySQL BLOB 系列类型功能），无显式长度限制（受表空间限制）", byte[].class),

    /*
     * 日期时间类型
     */
    TIMESTAMP("TIMESTAMP", Parameters.NONE, "",
            "日期时间类型，格式'YYYY-MM-DD HH:MM:SS'，范围4713 BC~294276 AD（无时区）",
            Date.class, java.sql.Date.class, Timestamp.class, LocalDateTime.class),
    TIMESTAMPTZ("TIMESTAMP WITH TIME ZONE", Parameters.NONE, "",
            "带时区的日期时间类型，自动转换为数据库时区存储（PostgreSQL 特色）",
            Date.class, Timestamp.class, LocalDateTime.class),
    TIMESTAMPTZ2("TIMESTAMPTZ", Parameters.NONE, "",
            "带时区的日期时间类型，自动转换为数据库时区存储（PostgreSQL 特色）",
            Date.class, Timestamp.class, LocalDateTime.class),
    DATE("DATE", Parameters.NONE, "",
            "日期类型，格式'YYYY-MM-DD'，范围4713 BC~294276 AD（同 MySQL DATE）",
            Date.class, LocalDate.class),
    TIME("TIME", Parameters.NONE, "",
            "时间类型，格式'HH:MM:SS'，范围00:00:00~23:59:59.999999（无时区）",
            Time.class, LocalTime.class),
    TIMETZ("TIME WITH TIME ZONE", Parameters.NONE, "",
            "带时区的时间类型（PostgreSQL 特色）",
            Time.class, LocalTime.class),
    INTERVAL("INTERVAL", Parameters.NONE, "", "时间间隔类型，存储时间段（如'1 day 2 hours'），PostgreSQL 特色类型", String.class),

    /*
     * 布尔类型
     */
    BOOLEAN("BOOLEAN", Parameters.NONE, "",
            "布尔类型，取值 TRUE/FALSE/NULL（MySQL 需用 TINYINT 模拟，PostgreSQL 原生支持）",
            boolean.class, Boolean.class),
    BOOL("BOOL", Parameters.NONE, "", "BOOLEAN 的别名，布尔类型", boolean.class, Boolean.class),

    /*
     * 特殊类型
     */
    BIT("BIT", Parameters.LENGTH, "",
            "固定长度位序列，M为位数（1~8388607），不足补0（同 MySQL BIT）",
            byte[].class, Boolean.class),
    BIT_VARYING("BIT VARYING", Parameters.LENGTH, "", "可变长度位序列，M为最大位数（1~8388607）", byte[].class),
    VARBIT("VARBIT", Parameters.LENGTH, "", "BIT VARYING 的别名，可变长度位序列", byte[].class),

    JSON("JSON", Parameters.NONE, "9.2+", "存储JSON格式数据，仅验证语法，不优化查询", String.class),
    JSONB("JSONB", Parameters.NONE, "9.4+", "二进制JSON类型，验证语法+优化存储/查询（支持索引，PostgreSQL 推荐JSON类型）", String.class),
    UUID("UUID", Parameters.NONE, "8.3+",
            "存储UUID（通用唯一识别码），格式'xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx'，自动校验格式",
            String.class),
    INET("INET", Parameters.NONE, "", "存储IPv4/IPv6地址（如'192.168.1.1'），支持网络相关函数（PostgreSQL 特色）", String.class),
    CIDR("CIDR", Parameters.NONE, "", "存储无类域间路由地址（如'192.168.1.0/24'），PostgreSQL 特色", String.class),
    MONEY("MONEY", Parameters.NONE, "", "钱，PostgreSQL 特色", BigDecimal.class);

    private static final FieldTypeLookup<PgSQLFieldType> TYPES = new FieldTypeLookup<>(values());

    private final String fieldType;
    private final Parameters parameters;
    private final String supportedVersions;
    private final String description;
    private final List<Class<?>> javaTypes;

    /**
     * 记录 PostgreSQL 列声明和双向映射所需的类型信息。
     *
     * @param fieldType 数据库识别的 SQL 类型名
     * @param parameters 列类型参数形式，固定参数直接包含在类型名中
     * @param supportedVersions 支持该类型的版本说明，空字符串表示未标注
     * @param description 类型用途和限制
     * @param javaTypes 可映射的 Java 类型，首项用于反向映射
     */
    PgSQLFieldType(String fieldType,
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
     * 查找 PostgreSQL 列类型，忽略大小写，保留类型名中的空白和符号。
     *
     * @param dataType 数据库类型名，可为空
     * @return 匹配的列类型，未命中时返回 null
     */
    public static PgSQLFieldType getFromDataType(String dataType) {
        return TYPES.byName(dataType);
    }

    /**
     * 优先匹配精确的 Java 类型，再按声明顺序匹配父类或接口。
     *
     * @param javaType 实体字段类型，可为空
     * @return 匹配的列类型，未命中时返回 null
     */
    public static PgSQLFieldType getByClass(Class<?> javaType) {
        return TYPES.byClass(javaType);
    }
}
