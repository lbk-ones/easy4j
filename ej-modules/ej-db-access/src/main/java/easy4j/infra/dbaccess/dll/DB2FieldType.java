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
package easy4j.infra.dbaccess.dll;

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
 * 维护 Db2 建表和元数据反向映射使用的类型声明。多个类型接收同一 Java 类型时优先使用首项。
 */
@Getter
@JsonFormat(shape = JsonFormat.Shape.OBJECT)
public enum DB2FieldType implements FieldType {
    // 整数类型
    SMALLINT("SMALLINT", "", "", "16位整数，范围-32768~32767（对应 Java short/Short）", short.class, Short.class),
    INTEGER("INTEGER", "", "", "32位整数，范围-2147483648~2147483647（对应 Java int/Integer）", int.class, Integer.class),
    INT("INT", "", "", "INTEGER 的别名（对应 Java int/Integer）", int.class, Integer.class),
    BIGINT("BIGINT", "", "", "64位整数，范围-9223372036854775808~9223372036854775807（对应 Java long/Long）", long.class, Long.class),

    // 小数类型（定点数）
    DECIMAL("DECIMAL", "DECIMAL({0},{1})", "", "高精度定点数，M为总位数（1~31），D为小数位数（0~M）（对应 Java BigDecimal，适合财务数据）", BigDecimal.class),
    DEC("DEC", "DEC({0},{1})", "", "DECIMAL 的别名（对应 Java BigDecimal）", BigDecimal.class),
    NUMERIC("NUMERIC", "NUMERIC({0},{1})", "", "DECIMAL 的别名（对应 Java BigDecimal）", BigDecimal.class),

    // 小数类型（浮点数）
    FLOAT("FLOAT", "", "", "8字节双精度浮点数，精度约15~17位有效数字（对应 Java double/Double）", double.class, Double.class),
    REAL("REAL", "", "", "4字节单精度浮点数，精度约6~7位有效数字（对应 Java float/Float）", float.class, Float.class),
    DOUBLE("DOUBLE", "", "", "8字节双精度浮点数，精度约15~17位有效数字（对应 Java double/Double）", double.class, Double.class),
    DOUBLE_PRECISION("DOUBLE PRECISION", "", "", "DOUBLE 的别名，8字节双精度浮点数（对应 Java double/Double）", double.class, Double.class),

    // 小数类型（十进制浮点）
    DECFLOAT("DECFLOAT", "DECFLOAT({0})", "9.5+", "十进制浮点数类型，支持高精度科学计算，{0}为精度（16或34）（对应 Java BigDecimal）", BigDecimal.class),

    // 字符串类型
    VARCHAR("VARCHAR", "VARCHAR({0})", "", "可变长度字符串，M为最大长度（1~32672），无空格填充（对应 Java String/char/Character）", String.class, char.class, Character.class),
    CHAR("CHAR", "CHAR({0})", "", "固定长度字符串，M为长度（1~254），不足补空格（对应 Java String/char/Character）", String.class, char.class, Character.class),
    CLOB("CLOB", "", "", "大文本类型，存储超过32672字符的文本，单个最大2GB（对应 Java String）", String.class),

    // 二进制类型
    BLOB("BLOB", "", "", "二进制大对象，存储图片、文件等二进制数据，单个最大2GB（对应 Java byte[]）", byte[].class),
    BINARY("BINARY", "BINARY({0})", "", "固定长度二进制数据，M为长度（1~254）（对应 Java byte[]，适合短二进制）", byte[].class),
    VARBINARY("VARBINARY", "VARBINARY({0})", "", "可变长度二进制数据，M为最大长度（1~32672）（对应 Java byte[]）", byte[].class),

    // 日期时间类型
    TIMESTAMP("TIMESTAMP", "", "", "日期时间类型，格式'YYYY-MM-DD HH:MM:SS.NNNNNN'，精度到微秒（对应 Java Date/LocalDateTime）", Date.class, Timestamp.class, LocalDateTime.class),
    DATE("DATE", "", "", "日期类型，格式'YYYY-MM-DD'，精度到天（对应 Java Date/LocalDate）", Date.class, java.sql.Date.class, LocalDate.class),
    TIME("TIME", "", "", "时间类型，格式'HH:MM:SS'（对应 Java LocalTime）", LocalTime.class),

    // 布尔类型（DB2 无原生布尔，通常用 SMALLINT 模拟）
    SMALLINT_BOOLEAN("SMALLINT", "", "", "模拟布尔类型并存储 Java 字节整数",
            boolean.class, Boolean.class, byte.class, Byte.class),

    // 特殊类型
    XML("XML", "", "9.1+", "XML 类型，存储 XML 数据，支持 XPath 查询（对应 Java String）", String.class),
    GRAPHIC("GRAPHIC", "GRAPHIC({0})", "", "双字节字符类型（DBCS），M为长度（1~127）（对应 Java String）", String.class),
    VARGRAPHIC("VARGRAPHIC", "VARGRAPHIC({0})", "", "可变长度双字节字符类型（DBCS），M为最大长度（1~16336）（对应 Java String）", String.class),
    DBCLOB("DBCLOB", "", "", "大型双字节字符对象（DBCS），单个最大1GB（对应 Java String）", String.class);

    // 注意：以下类型 DB2 不支持
    // JSON - DB2 官方不提供原生 JSON 类型支持，可用 VARCHAR/CLOB 存储 JSON 字符串
    // BOOLEAN - DB2 不支持布尔类型，使用 SMALLINT(0/1) 模拟

    private static final FieldTypeLookup<DB2FieldType> TYPES =
            new FieldTypeLookup<>(values(), FieldTypeLookup::baseName);

    private final String fieldType;
    private final String fieldTypeTemplate;
    private final String supportedVersions;
    private final String description;
    private final Class<?>[] javaTypes;

    /**
     * 记录 Db2 列声明和双向映射所需的类型信息。
     *
     * @param fieldType 数据库识别的 SQL 类型名
     * @param fieldTypeTemplate 含参数占位符的模板，为空时使用类型名
     * @param supportedVersions 支持该类型的版本说明，空字符串表示未标注
     * @param description 类型用途和限制
     * @param javaTypes 可映射的 Java 类型，首项用于反向映射
     */
    DB2FieldType(String fieldType,
                 String fieldTypeTemplate,
                 String supportedVersions,
                 String description,
                 Class<?>... javaTypes) {
        this.fieldType = fieldType;
        this.fieldTypeTemplate = fieldTypeTemplate;
        this.supportedVersions = supportedVersions;
        this.description = description;
        this.javaTypes = javaTypes;
    }

    /**
     * 按原数组的声明顺序提供公共接口使用的 Java 类型。
     *
     * @return 只读的类型列表
     */
    @Override
    public List<Class<?>> javaTypes() {
        return List.of(javaTypes);
    }

    /**
     * 查找 Db2 列类型，忽略大小写和精度参数，同名时选择最先声明的类型。
     *
     * @param dataType 数据库类型名，可为空
     * @return 匹配的列类型，未命中时返回 null
     */
    public static DB2FieldType getFromDataType(String dataType) {
        return TYPES.byName(dataType);
    }

    /**
     * 优先匹配精确的 Java 类型，再按声明顺序匹配父类或接口。
     *
     * @param javaType 实体字段类型，可为空
     * @return 匹配的列类型，未命中时返回 null
     */
    public static DB2FieldType getByClass(Class<?> javaType) {
        return TYPES.byClass(javaType);
    }
}
