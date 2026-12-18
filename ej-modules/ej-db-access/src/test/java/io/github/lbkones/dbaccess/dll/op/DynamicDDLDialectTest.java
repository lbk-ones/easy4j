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
package io.github.lbkones.dbaccess.dll.op;

import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.dbaccess.TempDataSource;
import io.github.lbkones.dbaccess.dll.DDLField;
import io.github.lbkones.dbaccess.dll.DDLFieldInfo;
import io.github.lbkones.dbaccess.dll.DDLTable;
import io.github.lbkones.dbaccess.dll.DDLTableInfo;
import io.github.lbkones.dbaccess.dll.idx.DDLIndexInfo;
import io.github.lbkones.dbaccess.dll.idx.IndexType;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.datasource.init.ScriptStatementFailedException;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Stream;

import static io.github.lbkones.dbaccess.dll.op.DdlPlan.Kind.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * 通过 DynamicDDL 的自动建表和补列入口验证真实 JDBC 方言。
 * 默认使用 H2 内存库，可通过 ddl.database 单独验证临时实例。
 * 未指定单库时，启用 ddl-docker Maven Profile 会同时连接本机的五个开发容器。
 * 每个用例独占表及 DDL 连接，用例结束时清理自己的数据库对象并释放连接。
 * Oracle 的 FREEPDB1 测试账号需要建表、建视图和建序列权限，以及 USERS 表空间配额。
 */
class DynamicDDLDialectTest {
    private static final String ENTITY_TABLE = "ej_ddl_auto_entity";
    private static final String LABEL_DEFAULT = "it's  [DEFAULT]; keep";

    /**
     * 提供默认内存库或构建选项指定的测试库，单库选择优先于全量配置。
     *
     * @return 当前构建需要真实连接的所有数据库，每种数据库执行相同的测试入口
     * @throws IllegalArgumentException 指定的数据库名称不是已注册方言
     */
    static Stream<Database> databases() {
        String selected = System.getProperty("ddl.database");
        if (selected != null) {
            return Stream.of(Database.valueOf(selected.strip().toUpperCase(Locale.ROOT)));
        }
        return Boolean.getBoolean("ddl.docker") ? Stream.of(Database.values()) : Stream.of(Database.H2);
    }

    /**
     * 通过实体注解创建自增表。首次干跑只返回脚本，执行后验证数据库实际分配的主键
     * 和默认值，再从新的 DynamicDDL 实例确认不会重复建表。
     *
     * @param database 本次验证使用的真实数据库
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("databases")
    void createsAnnotatedEntityAndRecognizesItAfterReopening(Database database) {
        var dataSource = database.dataSource();
        try (var ddl = new DynamicDDL(dataSource, null, AnnotatedEntity.class)) {
            String table = ddl.getContext().getTableName();
            assertEquals(database.type.getDb(), ddl.getContext().getDbType());
            assertNull(ddl.preview().actual(), "实体测试需要一个空闲的表名");
            try {
                /*
                 * 已开启上下文的自动执行开关时，显式传 false 仍应只生成脚本。
                 */
                ddl.getOpConfig().setAutoExeDDL(true);
                String create = ddl.autoDDLByJavaClass(false);
                assertNotNull(create);
                assertNull(ddl.preview().actual());
                assertEquals(create, ddl.autoDDLByJavaClass(true));
                assertNull(ddl.autoDDLByJavaClass(true));

                var jdbc = new JdbcTemplate(dataSource);
                jdbc.update("INSERT INTO " + table + " (marker) VALUES (?)", 10);
                jdbc.update("INSERT INTO " + table + " (marker) VALUES (?)", 20);
                assertEquals(List.of(1L, 2L), jdbc.queryForList("SELECT id FROM " + table + " ORDER BY id", Long.class));
                assertEquals(List.of(LABEL_DEFAULT, LABEL_DEFAULT),
                        jdbc.queryForList("SELECT label FROM " + table + " ORDER BY id", String.class));
                assertEquals(List.of(database.identifier("id")), ddl.preview().actual().primaryKey());
                try (var reopened = new DynamicDDL(dataSource, null, AnnotatedEntity.class)) {
                    assertNull(reopened.autoDDLByJavaClass(false));
                    assertNull(reopened.autoDDLByJavaClass(true));
                }
            } finally {
                database.dropTestTable(ddl, table);
            }
        }
    }

    /**
     * 模拟已包含业务数据的旧表。验证干跑不补列，实际执行只补两列，
     * 数据、原列长度、额外列和原索引继续保留，重复执行返回空结果。
     *
     * @param database 本次验证使用的真实数据库
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("databases")
    void addsOnlyMissingColumnsAndPreservesExistingRows(Database database) {
        DDLFieldInfo label = field(database, "label", String.class).setDataLength(8);
        DDLFieldInfo legacy = field(database, "legacy", Integer.class);
        try (var table = new TestTable(database, List.of(field(database, "id", Integer.class), label, legacy))) {
            table.index(IndexType.BTREE, legacy.getName());
            assertNotNull(table.ddl.autoDDLByJavaClass(true));
            assertEquals(1, table.jdbc.update("INSERT INTO " + table.name + " (id, label, legacy) VALUES (1, 'old', 7)"));
            TableStructure.Index originalIndex = table.ddl.preview().actual().indexes().get(0);

            DDLFieldInfo newLabel = field(database, "new_label", String.class).setDataLength(30);
            DDLFieldInfo newCount = field(database, "new_count", Integer.class).setDefNum(42);
            label.setDataLength(24);
            table.model.setFieldInfoList(List.of(table.model.getFieldInfoList().get(0), label, newLabel, newCount));

            String alter = table.ddl.autoDDLByJavaClass(false);
            assertNotNull(alter);
            assertFalse(table.ddl.theColumnIsExists(newLabel));
            assertFalse(table.ddl.theColumnIsExists(newCount));
            assertEquals(alter, table.ddl.autoDDLByJavaClass(true));
            assertTrue(table.ddl.theColumnIsExists(newLabel));
            assertTrue(table.ddl.theColumnIsExists(newCount));
            assertNull(table.ddl.autoDDLByJavaClass(false));
            assertNull(table.ddl.autoDDLByJavaClass(true));

            assertEquals("old", table.jdbc.queryForObject("SELECT label FROM " + table.name, String.class));
            assertEquals(7, table.jdbc.queryForObject("SELECT legacy FROM " + table.name, Integer.class));
            assertNull(table.jdbc.queryForObject("SELECT new_label FROM " + table.name, String.class));
            table.jdbc.update("INSERT INTO " + table.name + " (id, label, legacy) VALUES (2, 'new', 8)");
            assertEquals(42, table.jdbc.queryForObject(
                    "SELECT new_count FROM " + table.name + " WHERE id = 2", Integer.class));
            DdlPlan remaining = table.ddl.preview();
            assertEquals(List.of(originalIndex), remaining.actual().indexes());
            assertTrue(remaining.changes().stream()
                    .anyMatch(change -> change.kind() == ALTER_COLUMN && label.getName().equals(change.objectName())));
            assertTrue(remaining.changes().stream()
                    .anyMatch(change -> change.kind() == DROP_COLUMN && legacy.getName().equals(change.objectName())));
        }
    }

    /**
     * 验证空字段模型不生成脚本。批量补列时让第二条语句因检查表达式不完整而在解析时失败，
     * 确认已补列和旧行仍可读取，修正模型后同一个实例只补齐剩余列。
     *
     * @param database 本次验证使用的真实数据库
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("databases")
    void handlesEmptyModelAndRetriesFailedAlter(Database database) {
        try (var table = new TestTable(database, List.of())) {
            assertEquals("", table.ddl.autoDDLByJavaClass(false));
            assertEquals("", table.ddl.autoDDLByJavaClass(true));
            table.model.setFieldInfoList(null);
            assertEquals("", table.ddl.autoDDLByJavaClass(false));
            assertEquals("", table.ddl.autoDDLByJavaClass(true));

            DDLFieldInfo id = field(database, "id", Integer.class);
            table.model.setFieldInfoList(List.of(id));
            assertNotNull(table.ddl.autoDDLByJavaClass(true));
            table.jdbc.update("INSERT INTO " + table.name + " (id) VALUES (7)");

            DDLFieldInfo first = field(database, "first_added", Integer.class);
            DDLFieldInfo extra = field(database, "extra", Integer.class)
                    .setGenConstraint(true)
                    .setCheck("extra >");
            table.model.setFieldInfoList(List.of(id, first, extra));
            assertNotNull(table.ddl.autoDDLByJavaClass(false));
            var failure = assertThrows(ScriptStatementFailedException.class, () -> table.ddl.autoDDLByJavaClass(true));
            assertTrue(failure.getMessage().contains("extra >"), failure::getMessage);
            assertTrue(table.ddl.theColumnIsExists(first));
            assertFalse(table.ddl.theColumnIsExists(extra));
            assertEquals(7, table.jdbc.queryForObject("SELECT id FROM " + table.name, Integer.class));

            extra.setCheck(null);
            assertNotNull(table.ddl.autoDDLByJavaClass(true));
            assertNull(table.ddl.autoDDLByJavaClass(true));
            assertNull(table.jdbc.queryForObject("SELECT extra FROM " + table.name, Integer.class));
        }
    }

    /**
     * 验证目标表的复合主键列顺序及非空、唯一索引和检查约束的真实执行效果。
     *
     * @param database 本次验证使用的真实数据库
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("databases")
    void enforcesCompositeKeyUniqueIndexNotNullAndCheck(Database database) {
        try (var table = new TestTable(database, List.of(
                field(database, "group_id", Integer.class).setPrimary(true),
                field(database, "seq_id", Integer.class).setPrimary(true),
                field(database, "code", String.class).setDataLength(12).setNotNull(true),
                field(database, "quantity", Integer.class).setCheck("quantity >= 0")))) {
            table.index(IndexType.UNIQUE, database.identifier("code"));

            assertNotNull(table.ddl.autoDDLByJavaClass(true));
            assertNull(table.ddl.autoDDLByJavaClass(true));
            assertEquals(List.of(database.identifier("group_id"), database.identifier("seq_id")),
                    table.ddl.preview().actual().primaryKey());

            String insert = "INSERT INTO " + table.name + " (group_id, seq_id, code, quantity) VALUES (?, ?, ?, ?)";
            assertEquals(1, table.jdbc.update(insert, 5, 1, "first", 0));
            assertEquals(1, table.jdbc.update(insert, 5, 2, "second", 1));
            assertThrows(DataAccessException.class, () -> table.jdbc.update(insert, 5, 1, "third", 0));
            assertThrows(DataAccessException.class, () -> table.jdbc.update(insert, 5, 3, "first", 0));
            assertThrows(DataAccessException.class, () -> table.jdbc.update(insert, 5, 3, null, 0));
            assertThrows(DataAccessException.class, () -> table.jdbc.update(insert, 5, 3, "third", -1));
            assertEquals(2, table.jdbc.queryForObject("SELECT COUNT(*) FROM " + table.name, Integer.class));
        }
    }

    /**
     * 建表后回读整数和长整型极值、正负定点数、浮点数及布尔值，
     * 并使用超出定点列精度的值验证列定义实际生效。
     *
     * @param database 本次验证使用的真实数据库
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("databases")
    void preservesNumericExtremesAndDecimalScale(Database database) {
        DDLFieldInfo byteValue = field(database, "byte_val", byte.class);
        if (database == Database.MYSQL) {
            byteValue.setDataType("TINYINT");
        }
        try (var table = new TestTable(database, List.of(
                byteValue,
                field(database, "small_val", Short.class),
                field(database, "int_val", int.class),
                field(database, "long_val", Long.class),
                field(database, "decimal_val", BigDecimal.class).setDataLength(6).setDataDecimal(2),
                field(database, "float_val", float.class),
                field(database, "double_val", Double.class),
                field(database, "flag", Boolean.class)))) {
            assertNotNull(table.ddl.autoDDLByJavaClass(true));
            assertNull(table.ddl.autoDDLByJavaClass(false));
            String insert = "INSERT INTO " + table.name + " VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
            int byteMin = database == Database.SQL_SERVER ? 0 : Byte.MIN_VALUE;
            int byteMax = database == Database.SQL_SERVER ? 255 : Byte.MAX_VALUE;
            BigDecimal max = new BigDecimal("9999.99");
            table.jdbc.update(insert, byteMin, Short.MIN_VALUE, Integer.MIN_VALUE, Long.MIN_VALUE,
                    max.negate(), -0.125f, 0.5, false);
            table.jdbc.update(insert, byteMax, Short.MAX_VALUE, Integer.MAX_VALUE, Long.MAX_VALUE,
                    max, 0.125f, -0.5, true);
            assertThrows(DataAccessException.class,
                    () -> table.jdbc.update(insert, 0, 0, 0, 0L, new BigDecimal("10000.00"), 0f, 0d, false));

            assertEquals(List.of(byteMin, byteMax),
                    table.jdbc.queryForList("SELECT byte_val FROM " + table.name + " ORDER BY int_val", Integer.class));
            assertEquals(List.of(Short.MIN_VALUE, Short.MAX_VALUE),
                    table.jdbc.queryForList("SELECT small_val FROM " + table.name + " ORDER BY int_val", Short.class));
            assertEquals(List.of(Integer.MIN_VALUE, Integer.MAX_VALUE),
                    table.jdbc.queryForList("SELECT int_val FROM " + table.name + " ORDER BY int_val", Integer.class));
            assertEquals(List.of(Long.MIN_VALUE, Long.MAX_VALUE),
                    table.jdbc.queryForList("SELECT long_val FROM " + table.name + " ORDER BY int_val", Long.class));
            assertEquals(List.of(max.negate(), max),
                    table.jdbc.queryForList("SELECT decimal_val FROM " + table.name + " ORDER BY int_val", BigDecimal.class));
            assertEquals(List.of(-0.125f, 0.125f),
                    table.jdbc.queryForList("SELECT float_val FROM " + table.name + " ORDER BY int_val", Float.class));
            assertEquals(List.of(0.5, -0.5),
                    table.jdbc.queryForList("SELECT double_val FROM " + table.name + " ORDER BY int_val", Double.class));
            assertEquals(List.of(false, true), table.jdbc.query("SELECT flag FROM " + table.name + " ORDER BY int_val",
                    (row, index) -> row.getBoolean(1)));
        }
    }

    /**
     * 验证省略及负数字符串长度使用默认值，定点列在小数位等于总位数、
     * 超过总位数和省略参数三种情况下生成正确的精度和有效值范围。
     *
     * @param database 本次验证使用的真实数据库
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("databases")
    void usesExpectedDefaultLengthsAndBoundaryScales(Database database) {
        try (var table = new TestTable(database, List.of(
                field(database, "implicit_text", String.class),
                field(database, "negative_length", String.class).setDataLength(-1),
                field(database, "implicit_num", BigDecimal.class),
                field(database, "fraction_only", BigDecimal.class).setDataLength(4).setDataDecimal(4),
                field(database, "excess_scale", BigDecimal.class).setDataLength(3).setDataDecimal(4)))) {
            assertNotNull(table.ddl.autoDDLByJavaClass(true));
            assertNull(table.ddl.autoDDLByJavaClass(true));
            String textType = database == Database.SQL_SERVER ? "NVARCHAR(255)" : "VARCHAR(255)";
            assertEquals(List.of(textType, textType, "DECIMAL(6,4)", "DECIMAL(4,4)", "DECIMAL(3,0)"),
                    table.ddl.preview().actual().columns().stream().map(TableStructure.Column::type).toList());

            String insert = "INSERT INTO " + table.name + " VALUES (?, ?, ?, ?, ?)";
            String fullText = "x".repeat(255);
            BigDecimal defaultMax = new BigDecimal("99.9999");
            BigDecimal fractionMax = new BigDecimal("0.9999");
            BigDecimal integerMax = new BigDecimal("999");
            assertEquals(1, table.jdbc.update(insert, fullText, fullText, defaultMax, fractionMax, integerMax));
            assertThrows(DataAccessException.class,
                    () -> table.jdbc.update(insert, fullText + "x", fullText, defaultMax, fractionMax, integerMax));
            assertThrows(DataAccessException.class,
                    () -> table.jdbc.update(insert, fullText, fullText, defaultMax, BigDecimal.ONE, integerMax));
            assertEquals(fractionMax,
                    table.jdbc.queryForObject("SELECT fraction_only FROM " + table.name, BigDecimal.class));
        }
    }

    /**
     * 命中各方言对超长字符串的处理边界。支持大对象回退的方言回读超过普通字符串上限的值，
     * SQL Server 则验证普通 Unicode 字符串在 4000 字符处仍保持长度约束。
     *
     * @param database 本次验证使用的真实数据库
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("databases")
    void handlesOversizedStringDeclarations(Database database) {
        int requestedLength = switch (database) {
            case MYSQL -> 65_535;
            case POSTGRESQL -> 10_485_760;
            case SQL_SERVER -> 4_001;
            default -> Integer.MAX_VALUE;
        };
        String expectedType = switch (database) {
            case MYSQL -> "LONGTEXT";
            case POSTGRESQL -> "TEXT";
            case SQL_SERVER -> "NVARCHAR(4000)";
            default -> "CLOB";
        };
        DDLFieldInfo content = field(database, "content", String.class).setDataLength(requestedLength);
        try (var table = new TestTable(database, List.of(content))) {
            assertEquals(expectedType, table.ddl.preview().desired().columns().get(0).type());
            assertNull(content.getDataType(), "预览使用字段副本");
            assertNotNull(table.ddl.autoDDLByJavaClass(true));
            assertNull(table.ddl.autoDDLByJavaClass(true));
            assertEquals(expectedType, table.ddl.preview().actual().columns().get(0).type());
            String insert = "INSERT INTO " + table.name + " (content) VALUES (?)";
            String payload = database == Database.SQL_SERVER ? "字".repeat(4000) : "x".repeat(70_000);
            assertEquals(1, table.jdbc.update(insert, payload));
            assertEquals(payload, table.jdbc.queryForObject("SELECT content FROM " + table.name, String.class));
            if (database == Database.SQL_SERVER) {
                assertThrows(DataAccessException.class, () -> table.jdbc.update(insert, payload + "字"));
            }
        }
    }

    /**
     * 验证显式 SQL 类型优先于 Java 推导，并检查建表和补列保留已引用的保留字、
     * 大小写及元数据通配字符。
     *
     * @param database 本次验证使用的真实数据库
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("databases")
    void preservesExplicitTypeAndQuotedColumnNames(Database database) {
        DDLFieldInfo fixedText = field(database, "select", Integer.class).setDataType("CHAR").setDataLength(2);
        try (var table = new TestTable(database, List.of(fixedText))) {
            var dialect = table.ddl.getContext().getDialect();
            fixedText.setName(dialect.forceEscape("select"));
            assertNotNull(table.ddl.autoDDLByJavaClass(true));
            assertNull(table.ddl.autoDDLByJavaClass(true));
            DdlPlan created = table.ddl.preview();
            assertEquals("CHAR(2)", created.actual().columns().get(0).type());
            assertTrue(created.changes().isEmpty(), () -> created.changes().toString());
            table.jdbc.update("INSERT INTO " + table.name + " (" + fixedText.getName() + ") VALUES (?)", "AB");

            DDLFieldInfo mixed = new DDLFieldInfo().setName(dialect.forceEscape("Mixed%_Name")).setFieldClass(Integer.class);
            table.model.setFieldInfoList(List.of(fixedText, mixed));
            assertNotNull(table.ddl.autoDDLByJavaClass(false));
            assertFalse(table.ddl.theColumnIsExists(mixed));
            assertNotNull(table.ddl.autoDDLByJavaClass(true));
            assertNull(table.ddl.autoDDLByJavaClass(true));
            assertEquals(List.of("select", "Mixed%_Name"),
                    table.ddl.preview().actual().columns().stream().map(TableStructure.Column::name).toList());
            assertEquals("AB", table.jdbc.queryForObject(
                    "SELECT " + fixedText.getName() + " FROM " + table.name, String.class));
        }
    }

    /**
     * 验证长度一和超过声明长度的字符串，日期跨闰日、时分秒、
     * 二进制零字节和文本大对象。另插入全空行检查可空列没有被隐式填值。
     *
     * @param database 本次验证使用的真实数据库
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("databases")
    void preservesTextBinaryTemporalValuesAndNulls(Database database) {
        try (var table = new TestTable(database, List.of(
                field(database, "id", Integer.class).setPrimary(true),
                field(database, "tiny", String.class).setDataLength(1),
                field(database, "body", String.class).setLob(true),
                field(database, "payload", byte[].class).setDataLength(8),
                field(database, "leap_day", Date.class).setDataType("DATE"),
                field(database, "event_at", LocalDateTime.class)))) {
            assertNotNull(table.ddl.autoDDLByJavaClass(true));
            assertNull(table.ddl.autoDDLByJavaClass(false));

            String insert = "INSERT INTO " + table.name + " VALUES (?, ?, ?, ?, ?, ?)";
            String largeText = "it's  [DEFAULT]; ".repeat(500);
            byte[] bytes = {0, 1, -1, 0, 127, -128, 1, 0};
            LocalDate leapDay = LocalDate.of(2024, 2, 29);
            LocalDateTime time = leapDay.atTime(23, 59, 58);
            table.jdbc.update(insert, 1, "Z", largeText, bytes, Date.valueOf(leapDay), Timestamp.valueOf(time));
            assertThrows(DataAccessException.class, () -> table.jdbc.update(insert, 2, "ZZ", null, null, null, null));
            table.jdbc.update("INSERT INTO " + table.name + " (id) VALUES (2)");

            table.jdbc.query("SELECT tiny, body, payload, leap_day, event_at FROM " + table.name + " ORDER BY id",
                    (RowMapper<Void>) (row, index) -> {
                        if (index == 0) {
                            assertEquals("Z", row.getString(1));
                            assertEquals(largeText, row.getString(2));
                            assertArrayEquals(bytes, row.getBytes(3));
                            assertEquals(leapDay, row.getDate(4).toLocalDate());
                            assertEquals(time, row.getTimestamp(5).toLocalDateTime());
                        } else {
                            for (int column = 1; column <= 5; column++) {
                                assertNull(row.getObject(column), "空行第 " + column + " 列");
                            }
                        }
                        return null;
                    });
            assertEquals(2, table.jdbc.queryForObject("SELECT COUNT(*) FROM " + table.name, Integer.class));
        }
    }

    /**
     * 验证 JSON 标记使用方言约定的原生类型或文本列，回读嵌套数组、布尔值和空值，
     * 并确认 H2、MySQL 和 PostgreSQL 的原生 JSON 列拒绝语法错误的文本。
     *
     * @param database 本次验证使用的真实数据库
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("databases")
    void createsNativeJsonOrTextFallback(Database database) {
        DDLFieldInfo document = field(database, "document", String.class).setJson(true).setDataLength(64);
        try (var table = new TestTable(database, List.of(document))) {
            String expectedType = switch (database) {
                case H2, MYSQL -> "JSON";
                case POSTGRESQL -> "JSONB";
                case ORACLE -> "CLOB";
                case DB2 -> "VARCHAR(64)";
                case SQL_SERVER -> "NVARCHAR(MAX)";
            };
            assertEquals(expectedType, table.ddl.preview().desired().columns().get(0).type());
            assertNotNull(table.ddl.autoDDLByJavaClass(true));
            assertNull(table.ddl.autoDDLByJavaClass(true));

            String parameter = switch (database) {
                case H2 -> "? FORMAT JSON";
                case POSTGRESQL -> "CAST(? AS JSONB)";
                default -> "?";
            };
            String insert = "INSERT INTO " + table.name + " (document) VALUES (" + parameter + ")";
            String json = """
                    {"nested":[true,null,-1],"text":"a b"}
                    """.trim();
            assertEquals(1, table.jdbc.update(insert, json));
            String stored = table.jdbc.queryForObject("SELECT document FROM " + table.name, String.class);
            assertEquals(JacksonUtil.parseObject(json), JacksonUtil.parseObject(stored));
            if (database == Database.H2 || database == Database.MYSQL || database == Database.POSTGRESQL) {
                assertEquals(expectedType, table.ddl.preview().actual().columns().get(0).type());
                assertThrows(DataAccessException.class, () -> table.jdbc.update(insert, "{"));
            }
        }
    }

    /**
     * 用只差下划线的视图检验 JDBC 元数据匹配。随后用同名视图占用目标名，
     * 验证干跑和执行均拒绝变更视图，视图中的原始数据仍可读取。
     *
     * @param database 本次验证使用的真实数据库
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("databases")
    void distinguishesSimilarNamesAndRejectsAnExistingView(Database database) {
        try (var source = new TestTable(database, List.of(field(database, "id", Integer.class)))) {
            source.ddl.autoDDLByJavaClass(true);
            source.jdbc.update("INSERT INTO " + source.name + " (id) VALUES (11)");
            String candidate = database.identifier(source.name + "_v");
            String neighbor = database.identifier(source.name + "xv");
            String viewQuery = " AS SELECT id FROM " + source.name;
            source.jdbc.execute("CREATE VIEW " + neighbor + viewQuery);
            try {
                var model = new DDLTableInfo().setTableName(candidate)
                        .setFieldInfoList(List.of(field(database, "missing", Integer.class)));
                try (var ddl = new DynamicDDL(source.ddl.getContext().getDataSource(), null, model)) {
                    assertNotNull(ddl.autoDDLByJavaClass(false));
                    assertNull(ddl.preview().actual());
                    source.jdbc.execute("CREATE VIEW " + candidate + viewQuery);
                    try {
                        assertEquals(List.of(OBJECT_TYPE),
                                ddl.preview().changes().stream().map(DdlPlan.Change::kind).toList());
                        assertThrows(IllegalStateException.class, () -> ddl.autoDDLByJavaClass(false));
                        assertThrows(IllegalStateException.class, () -> ddl.autoDDLByJavaClass(true));
                        assertEquals(11, source.jdbc.queryForObject("SELECT id FROM " + candidate, Integer.class));
                    } finally {
                        source.jdbc.execute("DROP VIEW " + candidate);
                    }
                }
                assertEquals(11, source.jdbc.queryForObject("SELECT id FROM " + neighbor, Integer.class));
            } finally {
                source.jdbc.execute("DROP VIEW " + neighbor);
            }
        }
    }

    /**
     * 创建使用当前数据库正常标识符大小写的字段。
     *
     * @param database 目标数据库
     * @param name 由小写字母和下划线组成的测试列名
     * @param type 用于推导 SQL 类型的 Java 类型
     * @return 可继续补充长度、默认值或约束的字段模型
     */
    private static DDLFieldInfo field(Database database, String name, Class<?> type) {
        return new DDLFieldInfo().setName(database.identifier(name)).setFieldClass(type);
    }

    /**
     * 测试实体用于验证注解解析、自增、显式字符串默认值及已存在表的重新识别。
     */
    @DDLTable(tableName = ENTITY_TABLE)
    static class AnnotatedEntity {
        @DDLField(isPrimary = true, isAutoIncrement = true)
        Long id;

        @DDLField(isNotNull = true)
        Integer marker;

        @DDLField(dataLength = 40, def = LABEL_DEFAULT)
        String label;
    }

    /**
     * 持有单个随机命名的表模型、生成器和 JDBC 验证入口。
     * 自动建表即使中途失败，关闭夹具时也尝试删除已生成的表，并始终释放 DDL 连接。
     */
    private static final class TestTable implements AutoCloseable {
        private final Database database;
        private final String name;
        private final DDLTableInfo model;
        private final JdbcTemplate jdbc;
        private final DynamicDDL ddl;

        /**
         * 准备独立的表模型和 JDBC 连接，供测试在正常入口触发建表或补列。
         *
         * @param database 目标数据库
         * @param fields 初始字段，允许为空列表以验证无操作场景
         */
        TestTable(Database database, List<DDLFieldInfo> fields) {
            this.database = database;
            name = database.identifier("ejddl_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12));
            model = new DDLTableInfo().setTableName(name).setFieldInfoList(fields);
            var dataSource = database.dataSource();
            jdbc = new JdbcTemplate(dataSource);
            ddl = new DynamicDDL(dataSource, null, model);
        }

        /**
         * 将单列索引绑定到本用例的表和模式。
         *
         * @param type 用例需要普通索引或唯一索引
         * @param column 索引键使用的实际列名
         */
        void index(IndexType type, String column) {
            model.setDdlIndexInfoList(List.of(new DDLIndexInfo()
                    .setName(name + "_ix")
                    .setSchema(ddl.getContext().getSchema())
                    .setTableName(name)
                    .setType(type)
                    .setKeys(new String[]{column})));
        }

        /**
         * 删除本用例的随机测试表，同时释放 DDL 占用的连接。
         */
        @Override
        public void close() {
            try (ddl) {
                database.dropTestTable(ddl, name);
            }
        }
    }

    /**
     * 记录 Docker 开发文档中的本机测试连接及 H2 的内存库连接。
     * H2 每次分配独立数据库，由测试的 DDL 连接维持存活。
     */
    enum Database {
        H2(DbType.H2, "org.h2.Driver", "jdbc:h2:mem:ddl_%s@sa:"),
        MYSQL(DbType.MYSQL, "com.mysql.cj.jdbc.Driver",
                "jdbc:mysql://127.0.0.1:3306/devdb?sslMode=DISABLED&allowPublicKeyRetrieval=true@root:DevDb2026"),
        POSTGRESQL(DbType.POSTGRE_SQL, "org.postgresql.Driver",
                "jdbc:postgresql://127.0.0.1:15432/devdb?sslmode=disable@postgres:DevDb2026"),
        ORACLE(DbType.ORACLE, "oracle.jdbc.OracleDriver",
                "jdbc:oracle:thin:@//127.0.0.1:11521/FREEPDB1@pdbadmin:DevDb2026"),
        DB2(DbType.DB2, "com.ibm.db2.jcc.DB2Driver",
                "jdbc:db2://127.0.0.1:50000/DEVDB:sslConnection=false;@db2inst1:DevDb2026"),
        SQL_SERVER(DbType.SQL_SERVER, "com.microsoft.sqlserver.jdbc.SQLServerDriver",
                "jdbc:sqlserver://127.0.0.1:1433;databaseName=devdb;encrypt=false;trustServerCertificate=true@sa:DevDb2026");

        private final DbType type;
        private final String driver;
        private final String url;

        /**
         * 配置测试使用的固定 JDBC 参数。
         *
         * @param type 框架应识别的数据库方言
         * @param driver 仓库解析到的 JDBC 驱动类
         * @param url 本机测试库连接简写，H2 的占位符由用例标识替换
         */
        Database(DbType type, String driver, String url) {
            this.type = type;
            this.driver = driver;
            this.url = url;
        }

        /**
         * 创建数据源，连接由测试生成器或 JDBC 模板在使用时开启和关闭。
         * 单库模式使用当前进程传入的测试连接，禁止回退到预设开发库。
         *
         * @return 指向当前用例数据库的临时数据源
         * @throws IllegalStateException 选择外部单库但未提供对应的 JDBC 地址
         */
        TempDataSource dataSource() {
            if (this != H2 && System.getProperty("ddl.database") != null) {
                String prefix = "EASY4J_TEST_" + name();
                String address = System.getenv(prefix + "_URL");
                if (address == null || address.isBlank()) {
                    throw new IllegalStateException("单库测试需要设置 " + prefix + "_URL");
                }
                return new TempDataSource(driver, address, System.getenv(prefix + "_USER"),
                        System.getenv(prefix + "_PASSWORD"));
            }
            String jdbcUrl = this == H2 ? url.formatted(UUID.randomUUID()) : url;
            return new TempDataSource(driver, jdbcUrl);
        }

        /**
         * 清理当前用例创建的表。Oracle 测试表直接释放表空间，避免反复运行时堆积在回收站。
         *
         * @param ddl 持有目标测试表连接和模式的生成器
         * @param name 由当前用例独占的表名
         */
        void dropTestTable(DynamicDDL ddl, String name) {
            if (this != ORACLE) {
                ddl.dropTableIfExists(name, true);
                return;
            }
            if (DdlMetadata.isTable(DdlMetadata.findTable(ddl.getContext(), name))) {
                ddl.exeDDLStr(ddl.dropTableIfExists(name, false) + " PURGE");
            }
        }

        /**
         * 将未定界的标识符转换为数据库存储的大小写，以便比较实际 JDBC 元数据。
         *
         * @param name 测试使用的小写标识符
         * @return 与实际元数据一致的标识符
         */
        String identifier(String name) {
            return switch (this) {
                case H2, ORACLE, DB2 -> name.toUpperCase(Locale.ROOT);
                default -> name;
            };
        }
    }
}
