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
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Date;
import java.util.List;

/**
 * Oracle 字段类型枚举，包含版本支持、简介及对应Java类型
 * 枚举的顺序很重要，第一个类型代表同类默认值
 *
 * @author bokun.li
 * @date 2025/8/20
 */
@Getter
@JsonFormat(shape = JsonFormat.Shape.OBJECT)
public enum OracleFieldType implements FieldType {
    /*
     * 整数类型（Oracle 无原生整数类型，统一用 NUMBER 模拟，通过精度区分）
     */
    NUMBER_INT("NUMBER(10)", Parameters.NONE, "",
            "10位整数，范围-2147483648~2147483647（对应 Java int/Integer）",
            int.class, Integer.class),
    NUMBER_SHORT("NUMBER(5)", Parameters.NONE, "",
            "5位整数，范围-32768~32767（对应 Java short/Short）",
            short.class, Short.class),
    NUMBER_BYTE("NUMBER(3)", Parameters.NONE, "",
            "3位整数，范围-128~127（对应 Java byte/Byte）",
            byte.class, Byte.class),
    NUMBER_LONG("NUMBER(19)", Parameters.NONE, "",
            "19位整数，范围-9223372036854775808~9223372036854775807（对应 Java long/Long）",
            long.class, Long.class),
    INTEGER("INTEGER", Parameters.NONE, "",
            "Oracle 整数别名，等价于 NUMBER(38)（兼容语法，建议用 NUMBER 指定精度）",
            int.class, Integer.class, long.class, Long.class),
    INT("INT", Parameters.NONE, "", "INTEGER 的别名，等价于 NUMBER(38)（兼容语法）", int.class, Integer.class),
    SMALLINT("SMALLINT", Parameters.NONE, "",
            "Oracle 小整数别名，等价于 NUMBER(38)（兼容语法，建议用 NUMBER(5) 精准匹配 short）",
            short.class, Short.class),
    IDENTITY_INT("NUMBER(10) GENERATED ALWAYS AS IDENTITY", Parameters.NONE, "12c+",
            "12c+ 自增10位整数（对应 Java int/Integer，替代序列+触发器）",
            int.class, Integer.class),
    IDENTITY_LONG("NUMBER(19) GENERATED ALWAYS AS IDENTITY", Parameters.NONE, "12c+",
            "12c+ 自增19位整数（对应 Java long/Long）",
            long.class, Long.class),

    /*
     * 小数类型（高精度/浮点型）
     */
    NUMBER_DECIMAL("NUMBER", Parameters.PRECISION_SCALE, "",
            "高精度定点数，M为总位数（1~38），D为小数位数（0~M）（对应 Java BigDecimal，适合财务数据）",
            BigDecimal.class),
    DECIMAL("DECIMAL", Parameters.PRECISION_SCALE, "", "NUMBER 的别名，高精度定点数（兼容语法）", BigDecimal.class),
    NUMERIC("NUMERIC", Parameters.PRECISION_SCALE, "", "NUMBER 的别名，高精度定点数（兼容语法）", BigDecimal.class),
    FLOAT("FLOAT", Parameters.NONE, "",
            "4字节单精度浮点数，精度约6~7位有效数字（对应 Java float/Float）",
            float.class, Float.class),
    DOUBLE_PRECISION("DOUBLE PRECISION", Parameters.NONE, "",
            "4字节单精度浮点数，精度约6~7位有效数字（对应 Java float/Float）",
            double.class, Double.class),
    BINARY_FLOAT("BINARY_FLOAT", Parameters.NONE, "",
            "4字节单精度浮点数，精度约6~7位有效数字（对应 Java float/Float）",
            float.class, Float.class),
    BINARY_DOUBLE("BINARY_DOUBLE", Parameters.NONE, "",
            "8字节双精度浮点数，精度约15~17位有效数字（对应 Java double/Double）",
            double.class, Double.class),

    /*
     * 字符串类型
     */
    VARCHAR2("VARCHAR2", Parameters.LENGTH, "",
            "可变长度字符串，M为最大长度（1~4000，12c+ 扩展到32767），无空格填充（对应 Java String/char/Character）",
            String.class, char.class, Character.class),
    CHAR("CHAR", Parameters.LENGTH, "",
            "固定长度字符串，M为长度（1~2000，默认1），不足补空格（对应 Java String/char/Character）",
            String.class, char.class, Character.class),
    CLOB("CLOB", Parameters.NONE, "", "大文本类型，存储超过4000字符的文本（对应 Java String，替代过时的 LONG 类型）", String.class),
    LONG("LONG", Parameters.NONE, "", "过时大文本类型（Oracle 不推荐，建议用 CLOB 替代），对应 Java String", String.class),

    /*
     * 二进制类型
     */
    BLOB("BLOB", Parameters.NONE, "", "二进制大对象，存储图片、文件等二进制数据（对应 Java byte[]）", byte[].class),
    RAW("RAW", Parameters.LENGTH, "", "固定长度二进制数据，M为长度（1~2000）（对应 Java byte[]，适合短二进制）", byte[].class),
    LONG_RAW("LONG RAW", Parameters.NONE, "", "过时二进制类型（Oracle 不推荐，建议用 BLOB 替代），对应 Java byte[]", byte[].class),

    /*
     * 日期时间类型
     */
    TIMESTAMP("TIMESTAMP", Parameters.NONE, "",
            "带小数秒的日期时间，{0}为小数位数（0~9，默认6），精度到毫秒/微秒（对应 Java Date/LocalDateTime）",
            Date.class, Timestamp.class, LocalDateTime.class),
    DATE("DATE", Parameters.NONE, "",
            "日期时间类型，格式'YYYY-MM-DD HH24:MI:SS'，精度到秒（对应 Java Date/ LocalDate/LocalTime/LocalDateTime）",
            Date.class, java.sql.Date.class, LocalDate.class, LocalTime.class, LocalDateTime.class),
    TIMESTAMP_TZ("TIMESTAMP WITH TIME ZONE", Parameters.NONE, "",
            "带时区的TIMESTAMP，自动处理时区转换（对应 Java Date/LocalDateTime）",
            Date.class, Timestamp.class, LocalDateTime.class),
    TIMESTAMP_LTZ("TIMESTAMP WITH LOCAL TIME ZONE", Parameters.NONE, "",
            "带本地时区的TIMESTAMP，存储为数据库时区（对应 Java Date/LocalDateTime）",
            Date.class, Timestamp.class, LocalDateTime.class),

    /*
     * 布尔类型（Oracle 无原生布尔，用 NUMBER(1) 模拟）
     */
    NUMBER_BOOLEAN("NUMBER(1)", Parameters.NONE, "",
            "模拟布尔类型，用 0=FALSE、1=TRUE 表示（对应 Java boolean/Boolean）",
            boolean.class, Boolean.class);

    private static final FieldTypeLookup<OracleFieldType> TYPES =
            new FieldTypeLookup<>(values(), FieldTypeLookup::baseName);

    private final String fieldType;
    private final Parameters parameters;
    private final String supportedVersions;
    private final String description;
    private final List<Class<?>> javaTypes;

    /**
     * 记录 Oracle 列声明和双向映射所需的类型信息。
     *
     * @param fieldType 数据库识别的 SQL 类型名
     * @param parameters 列类型参数形式，固定参数直接包含在类型名中
     * @param supportedVersions 支持该类型的版本说明，空字符串表示未标注
     * @param description 类型用途和限制
     * @param javaTypes 可映射的 Java 类型，首项用于反向映射
     */
    OracleFieldType(String fieldType,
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
     * 查找 Oracle 列类型，忽略大小写和精度参数，同名时选择最先声明的类型。
     *
     * @param dataType 数据库类型名，可为空
     * @return 匹配的列类型，未命中时返回 null
     */
    public static OracleFieldType getFromDataType(String dataType) {
        return TYPES.byName(dataType);
    }

    /**
     * 优先匹配精确的 Java 类型，再按声明顺序匹配父类或接口。
     *
     * @param javaType 实体字段类型，可为空
     * @return 匹配的列类型，未命中时返回 null
     */
    public static OracleFieldType getByClass(Class<?> javaType) {
        return TYPES.byClass(javaType);
    }
}
