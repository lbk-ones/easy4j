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

import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.dbaccess.TempDataSource;
import io.github.lbkones.dbaccess.dll.DDLField;
import io.github.lbkones.dbaccess.dll.DDLFieldInfo;
import io.github.lbkones.dbaccess.dll.DDLTable;
import io.github.lbkones.dbaccess.dll.idx.DDLIndex;
import io.github.lbkones.dbaccess.dll.idx.IndexType;
import io.github.lbkones.dbaccess.dll.op.DynamicDDLDialectTest.Database;
import io.github.lbkones.dbaccess.orm.conditions.wd.WdInt;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.Date;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 使用真实的 Java 实体和运行时字段注解验证类型推导、注解优先级和数据库约束。
 * 默认验证 H2，开启 ddl-docker Profile 后复用同一批开发数据源验证其余方言。
 */
class DynamicDDLFieldAnnotationTest {
    private static final String COMBINED_TABLE = "ej_ddl_field_combos";
    private static final String COMMENT = "owner's  label; keep";

    /**
     * 复用自动 DDL 跨库测试的方言和连接选择。
     *
     * @return 当前运行启用的数据库
     */
    static Stream<Database> databases() {
        return DynamicDDLDialectTest.databases();
    }

    /**
     * 与参数化测试使用同一组选定的数据库，防止单独验证其他方言时访问 MySQL。
     *
     * @return 本轮显式启用了 MySQL 时返回真
     */
    static boolean mysqlEnabled() {
        return databases().anyMatch(database -> database == Database.MYSQL);
    }

    /**
     * 验证八种基本类型及对应的八种包装类型，另检查 BigDecimal、String、byte[] 和条件包装类型。
     * 通过实体自动建表后写入边界值，并逐列用 JDBC 回读，覆盖生成 SQL 和数据库实际行为。
     *
     * @param database 本次执行使用的数据库
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("databases")
    void mapsPrimitiveBoxedAndScalarJavaTypes(Database database) {
        try (var table = new AnnotatedTable(database, ScalarTypes.class)) {
            table.create();
            assertEquals(20, table.ddl.preview().actual().columns().size());
            int byteMin = database == Database.SQL_SERVER ? 0 : Byte.MIN_VALUE;
            var decimal = new BigDecimal("99999.123");
            byte[] binary = {0, 127, -128, -1};
            assertEquals(1, table.jdbc.update(
                    "INSERT INTO " + table.name + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    false, true, byteMin, Byte.MAX_VALUE, Short.MIN_VALUE, Short.MAX_VALUE,
                    Integer.MIN_VALUE, Integer.MAX_VALUE, Long.MIN_VALUE, Long.MAX_VALUE,
                    -0.125f, 0.125f, -0.25d, 0.25d, "X", "Y", decimal, "字", binary, 42));
            table.jdbc.queryForObject("SELECT * FROM " + table.name, (row, index) -> {
                assertFalse(row.getBoolean(1));
                assertTrue(row.getBoolean(2));
                assertEquals(byteMin, row.getInt(3));
                assertEquals(Byte.MAX_VALUE, row.getInt(4));
                assertEquals(Short.MIN_VALUE, row.getShort(5));
                assertEquals(Short.MAX_VALUE, row.getShort(6));
                assertEquals(Integer.MIN_VALUE, row.getInt(7));
                assertEquals(Integer.MAX_VALUE, row.getInt(8));
                assertEquals(Long.MIN_VALUE, row.getLong(9));
                assertEquals(Long.MAX_VALUE, row.getLong(10));
                assertEquals(-0.125f, row.getFloat(11));
                assertEquals(0.125f, row.getFloat(12));
                assertEquals(-0.25d, row.getDouble(13));
                assertEquals(0.25d, row.getDouble(14));
                assertEquals("X", row.getString(15));
                assertEquals("Y", row.getString(16));
                assertEquals(decimal, row.getBigDecimal(17));
                assertEquals("字", row.getString(18));
                assertArrayEquals(binary, row.getBytes(19));
                assertEquals(42, row.getInt(20));
                return null;
            });
        }
    }

    /**
     * 验证 java.util、java.sql 与 java.time 的日期时间字段。
     * Oracle 将 LocalTime 映射为 DATE，绑定时提供基准日期；回读只比较原始时分秒。
     *
     * @param database 本次执行使用的数据库
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("databases")
    void mapsLegacyJdbcAndJavaTimeTypes(Database database) {
        try (var table = new AnnotatedTable(database, TemporalTypes.class)) {
            table.create();
            assertEquals(7, table.ddl.preview().actual().columns().size());
            LocalDate day = LocalDate.of(2024, 2, 29);
            LocalTime clock = LocalTime.of(23, 59, 58);
            Timestamp stamp = Timestamp.valueOf(day.atTime(clock));
            Object jdbcClock = switch (database) {
                case MYSQL, ORACLE, DB2 -> stamp;
                default -> Time.valueOf(clock);
            };
            Object localClock = database == Database.ORACLE ? stamp : Time.valueOf(clock);
            assertEquals(1, table.jdbc.update("INSERT INTO " + table.name + " VALUES (?, ?, ?, ?, ?, ?, ?)",
                    stamp, Date.valueOf(day), jdbcClock, stamp, Date.valueOf(day), localClock, stamp));
            table.jdbc.queryForObject("SELECT * FROM " + table.name, (row, index) -> {
                assertEquals(stamp, row.getTimestamp(1));
                assertEquals(day, row.getDate(2).toLocalDate());
                assertEquals(clock, row.getTime(3).toLocalTime());
                assertEquals(stamp, row.getTimestamp(4));
                assertEquals(day, row.getDate(5).toLocalDate());
                assertEquals(clock, row.getTime(6).toLocalTime());
                assertEquals(stamp, row.getTimestamp(7));
                return null;
            });
        }
    }

    /**
     * 验证自增主键忽略业务默认值，以及显式默认值、初始值、长度、精度、
     * 时间默认值、注释、非空、唯一、普通索引和两个来源的检查条件可以一起创建。
     *
     * @param database 本次执行使用的数据库
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("databases")
    void combinesDefaultsNamesPrecisionAndConstraints(Database database) {
        try (var table = new AnnotatedTable(database, CombinedFields.class)) {
            var desired = table.ddl.preview().desired();
            assertEquals(List.of(database.identifier("entry_id")), desired.primaryKey());
            var label = desired.columns().stream()
                    .filter(column -> column.name().equals(database.identifier("entry_code")))
                    .findFirst().orElseThrow();
            assertEquals("CHAR(8)", label.type());
            assertFalse(label.nullable());
            assertEquals(COMMENT, label.comment());

            table.create();
            assertTrue(table.ddl.preview().actual().indexes().stream().anyMatch(index ->
                    !index.unique() && index.keys().stream().map(TableStructure.Index.Key::expression)
                            .toList().equals(List.of(database.identifier("lookup_value")))));

            String insertByLookup = "INSERT INTO " + table.name + " (lookup_value) VALUES (?)";
            assertEquals(1, table.jdbc.update(insertByLookup, 7));
            String insert = "INSERT INTO " + table.name + " (entry_code, lookup_value, amount) VALUES (?, ?, ?)";
            BigDecimal limit = new BigDecimal("100.00");
            assertEquals(1, table.jdbc.update(insert, "other", 9, limit));
            assertEquals(List.of(1L, 2L),
                    table.jdbc.queryForList("SELECT entry_id FROM " + table.name + " ORDER BY entry_id", Long.class));
            assertThrows(DataAccessException.class, () -> table.jdbc.update(insertByLookup, 8));
            assertThrows(DataAccessException.class, () -> table.jdbc.update(insert, null, 7, limit));
            assertThrows(DataAccessException.class, () -> table.jdbc.update(insert, "third", -1, limit));
            assertThrows(DataAccessException.class, () -> table.jdbc.update(insert, "third", 5, limit));
            assertThrows(DataAccessException.class, () -> table.jdbc.update(insert, "third", 10, limit));
            assertThrows(DataAccessException.class, () -> table.jdbc.update(insert, "third", 1, new BigDecimal("100.01")));
            table.jdbc.queryForObject("SELECT entry_code, priority, rank_value, initialized, title, created_at, notes FROM "
                    + table.name + " WHERE lookup_value = 7", (row, index) -> {
                assertEquals("base", row.getString(1).stripTrailing());
                assertEquals(-2, row.getInt(2));
                assertEquals(42, row.getInt(3));
                assertEquals(3, row.getInt(4));
                assertEquals("it's  [DEFAULT]; keep", row.getString(5));
                assertTrue(Duration.between(row.getTimestamp(6).toInstant(), Instant.now()).abs()
                        .compareTo(Duration.ofDays(2)) < 0);
                assertNull(row.getString(7));
                return null;
            });
            String notes = "段落".repeat(4_000);
            table.jdbc.update("UPDATE " + table.name + " SET notes = ? WHERE lookup_value = 7", notes);
            assertEquals(notes, table.jdbc.queryForObject(
                    "SELECT notes FROM " + table.name + " WHERE lookup_value = 7", String.class));
        }
    }

    /**
     * 验证字段索引标记与表级索引相遇时，相同的单列声明只创建一次，
     * 联合索引和字段单列索引可同时存在，字段唯一约束可沿用有序联合键。
     *
     * @param database 本次执行使用的数据库
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("databases")
    void combinesColumnIndexesWithExplicitIndexDefinitions(Database database) {
        try (var table = new AnnotatedTable(database, ExplicitIndexFields.class)) {
            table.create();
            String group = database.identifier("group_id");
            String code = database.identifier("member_code");
            String area = database.identifier("area_code");
            var indexes = table.ddl.preview().actual().indexes();
            assertEquals(1, indexes.stream().filter(index -> !index.unique() && index.keys().stream()
                    .map(TableStructure.Index.Key::expression).toList().equals(List.of(group))).count());
            assertTrue(indexes.stream().anyMatch(index -> !index.unique() && index.keys().stream()
                    .map(TableStructure.Index.Key::expression).toList().equals(List.of(code))));
            assertTrue(indexes.stream().anyMatch(index -> !index.unique() && index.keys().stream()
                    .map(TableStructure.Index.Key::expression).toList().equals(List.of(area, code, group))));
            assertTrue(indexes.stream().anyMatch(index -> index.unique() && index.keys().stream()
                    .map(TableStructure.Index.Key::expression).toList().equals(List.of(area, code))));
            String insert = "INSERT INTO " + table.name + " VALUES (?, ?, ?)";
            assertEquals(1, table.jdbc.update(insert, 1, "A", "X"));
            assertEquals(1, table.jdbc.update(insert, 1, "A", "Y"));
            assertThrows(DataAccessException.class, () -> table.jdbc.update(insert, 2, "A", "X"));
        }
    }

    /**
     * 逐列检查常见的非标量类型。MySQL 的 BigInteger 整数回退和 SQL Server 的
     * SQL_VARIANT 回退有明确类型，其余无法推导的声明在生成前失败且不落库。
     *
     * @param database 本次执行使用的数据库
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("databases")
    void checksDialectFallbacksAndRejectsUnmappedJavaTypes(Database database) {
        try (var table = new AnnotatedTable(database, UnsupportedTypes.class)) {
            var model = table.ddl.getContext().getDdlTableInfo();
            var original = model.getFieldInfoList();
            assertEquals(14, original.size());
            for (DDLFieldInfo field : original) {
                model.setFieldInfoList(List.of(field));
                if (database == Database.SQL_SERVER) {
                    assertEquals("SQL_VARIANT", table.ddl.preview().desired().columns().get(0).type());
                    continue;
                }
                if (database == Database.MYSQL && field.getFieldClass() == BigInteger.class) {
                    assertEquals("INTEGER", table.ddl.preview().desired().columns().get(0).type());
                    continue;
                }
                String javaType = field.getFieldClass().getTypeName();
                assertThrows(EasyException.class, () -> table.ddl.autoDDLByJavaClass(false), javaType);
                assertThrows(EasyException.class, () -> table.ddl.autoDDLByJavaClass(true), javaType);
                assertNull(DdlMetadata.findTable(table.ddl.getContext(), table.name), javaType);
            }
            if (database == Database.SQL_SERVER) {
                model.setFieldInfoList(original);
                table.create();
                assertEquals(14, table.ddl.preview().actual().columns().stream()
                        .filter(column -> column.type().equals("SQL_VARIANT")).count());
                assertEquals(1, table.jdbc.update("INSERT INTO " + table.name + " (generic_value) VALUES (?)", "scalar"));
                assertEquals("scalar", table.jdbc.queryForObject("SELECT generic_value FROM " + table.name, String.class));
            }
        }
    }

    /**
     * 为没有可移植映射的 Java 类型显式指定 SQL 列类型，验证实体的类型选择以及实际数据边界。
     *
     * @param database 本次执行使用的数据库
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("databases")
    void mapsExplicitTypesForUuidBigIntegerAndEnum(Database database) {
        try (var table = new AnnotatedTable(database, ExplicitTypes.class)) {
            table.create();
            assertEquals(List.of("CHAR(36)", "DECIMAL(22,2)", "CHAR(12)", "CHAR(20)"),
                    table.ddl.preview().actual().columns().stream().map(TableStructure.Column::type).toList());
            var uuid = UUID.fromString("12345678-1234-4321-9876-0123456789ab");
            var beyondLong = new BigInteger("9223372036854775808");
            var instant = Instant.parse("2024-02-29T23:59:58Z");
            assertEquals(1, table.jdbc.update("INSERT INTO " + table.name + " VALUES (?, ?, ?, ?)",
                    uuid.toString(), new BigDecimal(beyondLong), Thread.State.RUNNABLE.name(), instant.toString()));
            table.jdbc.queryForObject("SELECT * FROM " + table.name, (row, index) -> {
                assertEquals(uuid, UUID.fromString(row.getString(1)));
                assertEquals(beyondLong, row.getBigDecimal(2).toBigIntegerExact());
                assertEquals(Thread.State.RUNNABLE, Thread.State.valueOf(row.getString(3).stripTrailing()));
                assertEquals(instant, Instant.parse(row.getString(4)));
                return null;
            });
        }
    }

    /**
     * 验证显式 ENUM、SET 类型、成员顺序、默认值及成员限制在真实 MySQL 中生效。
     */
    @Test
    @EnabledIf("mysqlEnabled")
    void usesMysqlTypeAttributes() {
        try (var table = new AnnotatedTable(Database.MYSQL, EnumFields.class)) {
            table.create();
            assertEquals(1, table.jdbc.update("INSERT INTO " + table.name + " (id, tags) VALUES (?, ?)", 1, "b,a"));
            assertEquals("in review", table.jdbc.queryForObject("SELECT review_state FROM " + table.name, String.class));
            assertEquals("a,b", table.jdbc.queryForObject("SELECT tags FROM " + table.name, String.class));
            assertEquals(1, table.jdbc.update(
                    "INSERT INTO " + table.name + " (id, review_state, tags) VALUES (?, ?, ?)", 2, "it's done", "a"));
            assertThrows(DataAccessException.class, () -> table.jdbc.update(
                    "INSERT INTO " + table.name + " (id, review_state, tags) VALUES (?, ?, ?)", 3, "unknown", "a"));
            assertThrows(DataAccessException.class, () -> table.jdbc.update(
                    "INSERT INTO " + table.name + " (id, tags) VALUES (?, ?)", 3, "unknown"));
            assertEquals(1, table.jdbc.update("UPDATE " + table.name + " SET price = ? WHERE id = 1",
                    new BigDecimal("999.99")));
            assertThrows(DataAccessException.class, () -> table.jdbc.update(
                    "UPDATE " + table.name + " SET price = ? WHERE id = 1", new BigDecimal("1000.00")));
            assertEquals(new BigDecimal("999.99"), table.jdbc.queryForObject(
                    "SELECT price FROM " + table.name + " WHERE id = 1", BigDecimal.class));
        }
        try (var table = new AnnotatedTable(Database.MYSQL, MissingEnumMembers.class)) {
            assertThrows(EasyException.class, () -> table.ddl.autoDDLByJavaClass(true));
            assertNull(DdlMetadata.findTable(table.ddl.getContext(), table.name));
        }
    }

    /**
     * 在保留联合主键和旧行的情况下，以新版本实体补齐必填且有默认值的已命名列。
     * 新列的索引可通过结构预览审阅，重复执行自动补列返回空结果。
     *
     * @param database 本次执行使用的数据库
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("databases")
    void addsAnnotatedColumnToAnExistingEntity(Database database) {
        try (var table = new AnnotatedTable(database, OriginalEntity.class)) {
            table.create();
            table.jdbc.update("INSERT INTO " + table.name + " (item_id, revision) VALUES (5, 2)");
            try (var evolved = new DynamicDDL(table.ddl.getContext().getDataSource(), null, EvolvedEntity.class)) {
                String stateName = database.identifier("entry_state");
                String alter = evolved.autoDDLByJavaClass(false);
                assertNotNull(alter);
                assertTrue(evolved.preview().actual().columns().stream().noneMatch(column -> column.name().equals(stateName)));
                assertEquals(alter, evolved.autoDDLByJavaClass(true));
                assertNull(evolved.autoDDLByJavaClass(true));
                assertEquals("new", table.jdbc.queryForObject(
                        "SELECT entry_state FROM " + table.name + " WHERE item_id = 5 AND revision = 2", String.class));
                assertEquals(List.of(database.identifier("item_id"), database.identifier("revision")),
                        evolved.preview().actual().primaryKey());
                assertTrue(evolved.preview().changes().stream().anyMatch(change -> change.kind() == DdlPlan.Kind.ADD_INDEX));
                assertThrows(DataAccessException.class, () -> table.jdbc.update(
                        "INSERT INTO " + table.name + " (item_id, revision, entry_state) VALUES (6, 1, NULL)"));
            }
        }
    }

    /**
     * 列顺序与类型回读用例一一对应。字段类型经实体解析器推导，数值精度和二进制长度由注解指定。
     */
    @DDLTable(tableName = "ej_ddl_field_scalars")
    static class ScalarTypes {
        boolean primitiveBool;
        Boolean boxedBool;
        byte primitiveByte;
        Byte boxedByte;
        short primitiveShort;
        Short boxedShort;
        int primitiveInt;
        Integer boxedInt;
        long primitiveLong;
        Long boxedLong;
        float primitiveFloat;
        Float boxedFloat;
        double primitiveDouble;
        Double boxedDouble;
        @DDLField(dataLength = 1)
        char primitiveChar;
        @DDLField(dataLength = 1)
        Character boxedChar;
        @DDLField(dataLength = 8, dataDecimal = 3)
        BigDecimal decimalValue;
        @DDLField(dataLength = 12)
        String textValue;
        @DDLField(dataLength = 4)
        byte[] binaryValue;
        WdInt wrappedInt;
    }

    /**
     * 覆盖方言内置的传统类型、JDBC 类型及 Java 时间类型，并明确声明 JDBC 日期的目标类型。
     */
    @DDLTable(tableName = "ej_ddl_field_temporal")
    static class TemporalTypes {
        java.util.Date utilDate;
        @DDLField(dataType = "DATE")
        Date sqlDate;
        Time sqlTime;
        Timestamp sqlTimestamp;
        LocalDate localDay;
        LocalTime localClock;
        LocalDateTime localStamp;
    }

    /**
     * 组合相互影响的字段属性，包含初始值与显式默认值的优先级和表级检查边界。
     */
    @DDLTable(tableName = COMBINED_TABLE)
    static class CombinedFields {
        @DDLField(name = "entry_id", isPrimary = true, isAutoIncrement = true, defInt = 99, isNotNull = true)
        Long generatedKey;
        @DDLField(name = "entry_code", dataType = "CHAR", dataLength = 8, def = "base",
                isNotNull = true, isUnique = true, comment = COMMENT)
        String code;
        @DDLField(name = "lookup_value", isIndex = true, isNotNull = true, check = "lookup_value >= 0",
                constraint = {"CHECK (lookup_value <= 9)", "CHECK (lookup_value <> 5)"})
        Integer lookupValue;
        @DDLField(def = "-2", defInt = 9)
        int priority = 11;
        @DDLField(name = "rank_value", defInt = 42)
        Integer rankValue = 8;
        @DDLField(defInt = -1)
        int initialized = 3;
        @DDLField(def = "it's  [DEFAULT]; keep")
        String title = "ignored";
        @DDLField(dataLength = 5, dataDecimal = 2, check = "amount <= 100")
        BigDecimal amount;
        @DDLField(name = "created_at", defTime = true, def = "2000-01-01", isNotNull = true)
        LocalDateTime createdAt;
        @DDLField(isLob = true, dataLength = 4)
        String notes;
    }

    /**
     * 同时声明字段索引、已覆盖的单列索引和与联合唯一约束关联的有序复合索引。
     */
    @DDLTable(tableName = "ej_ddl_field_indexes", indexes = {
            @DDLIndex(name = "ej_ddl_fields_group_ix", keys = {"group_id"}),
            @DDLIndex(name = "ej_ddl_fields_area_member_ix", keys = {"area_code", "member_code", "group_id"},
                    type = IndexType.BTREE)
    })
    static class ExplicitIndexFields {
        @DDLField(name = "group_id", isIndex = true)
        Integer groupId;
        @DDLField(name = "member_code", isIndex = true, isUnique = true, isNotNull = true, dataLength = 5)
        String memberCode;
        @DDLField(name = "area_code", isUnique = true, isNotNull = true, dataLength = 5)
        String areaCode;
    }

    /**
     * 用实体字段保留常见的无默认映射类型，包括泛型集合和待自定义序列化的值。
     */
    @DDLTable(tableName = "ej_ddl_field_unsupported")
    static class UnsupportedTypes {
        BigInteger bigInteger;
        UUID uuid;
        Instant instant;
        OffsetDateTime offsetDateTime;
        ZonedDateTime zonedDateTime;
        Duration duration;
        List<String> items;
        Map<String, String> properties;
        Byte[] boxedBytes;
        int[] intArray;
        char[] characters;
        Thread.State enumValue;
        UnsupportedTypes nestedValue;
        @DDLField(name = "generic_value")
        Object generic;
    }

    /**
     * 用显式 SQL 定义持久化 UUID、超出 long 范围的整数、枚举与时间点。
     */
    @DDLTable(tableName = "ej_ddl_field_explicit")
    static class ExplicitTypes {
        @DDLField(dataType = "CHAR", dataLength = 36)
        UUID entityKey;
        @DDLField(dataType = "DECIMAL", dataLength = 22, dataDecimal = 2)
        BigInteger quantity;
        @DDLField(dataType = "CHAR", dataLength = 12)
        Thread.State status;
        @DDLField(dataType = "CHAR", dataLength = 20)
        Instant eventTime;
    }

    /**
     * 同时覆盖 MySQL 枚举、集合、带引号成员和值的默认约束。
     */
    @DDLTable(tableName = "ej_ddl_field_enum")
    static class EnumFields {
        @DDLField(isPrimary = true)
        Integer id;
        @DDLField(name = "review_state", dataType = "ENUM", dataTypeAttr = {"in review", "it's done"},
                def = "in review", isNotNull = true)
        String reviewState;
        @DDLField(dataType = "SET", dataTypeAttr = {"a", "b", "c"})
        String tags;
        @DDLField(dataType = "DECIMAL", dataTypeAttr = {"5", "2"}, dataLength = 9, dataDecimal = 3)
        BigDecimal price;
    }

    /**
     * 声明显式 ENUM 类型但省略必需的成员列表。
     */
    @DDLTable(tableName = "ej_ddl_field_bad_enum")
    static class MissingEnumMembers {
        @DDLField(dataType = "ENUM")
        String status;
    }

    /**
     * 模拟已有记录的旧实体，两个字段按声明顺序组成主键。
     */
    @DDLTable(tableName = "ej_ddl_field_evolve")
    static class OriginalEntity {
        @DDLField(name = "item_id", isPrimary = true)
        Integer id;
        @DDLField(isPrimary = true)
        Integer revision;
    }

    /**
     * 模拟旧实体加列的应用升级，保留旧字段和主键定义。
     */
    @DDLTable(tableName = "ej_ddl_field_evolve")
    static class EvolvedEntity extends OriginalEntity {
        @DDLField(name = "entry_state", dataLength = 8, isNotNull = true, def = "new", isIndex = true, comment = COMMENT)
        String state;
    }

    /**
     * 持有单个实体的动态 DDL 和独立会话。仅当名称未被占用时取得清理责任。
     * Db2 用例独享临时模式，避免实体的固定表名与实例默认模式中的已有对象冲突。
     */
    private static final class AnnotatedTable implements AutoCloseable {
        private final Database database;
        private final DynamicDDL ddl;
        private final String name;
        private final JdbcTemplate jdbc;
        private final String db2Schema;

        /**
         * 从真实实体读取模型，使用数据源打开 DDL 连接并确认专用表名空闲。
         * Db2 的 DDL 与普通 JDBC 连接使用同一个临时模式。
         *
         * @param database 目标测试数据库
         * @param entity 带有固定测试表名的实体类
         */
        AnnotatedTable(Database database, Class<?> entity) {
            this.database = database;
            var dataSource = database.dataSource();
            db2Schema = database == Database.DB2
                    ? "EJDDF_" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT)
                    : null;
            if (db2Schema != null) {
                new JdbcTemplate(dataSource).execute("CREATE SCHEMA " + db2Schema);
                dataSource = new TempDataSource(
                        dataSource.getDriverClass(),
                        dataSource.getUrl() + "currentSchema=" + db2Schema + ";",
                        dataSource.getUsername(),
                        dataSource.getPassword());
            }
            jdbc = new JdbcTemplate(dataSource);
            DynamicDDL opened = null;
            try {
                opened = new DynamicDDL(dataSource, null, entity);
                name = opened.getContext().getTableName();
                assertNull(DdlMetadata.findTable(opened.getContext(), name), "实体测试需要一个空闲的表名");
                ddl = opened;
            } catch (RuntimeException | Error failure) {
                if (opened != null) opened.close();
                try {
                    dropDb2Schema();
                } catch (RuntimeException cleanupFailure) {
                    failure.addSuppressed(cleanupFailure);
                }
                throw failure;
            }
        }

        /**
         * 验证干跑与执行生成相同脚本，执行后再次调用无需变更。
         */
        void create() {
            String sql = ddl.autoDDLByJavaClass(false);
            assertNotNull(sql);
            assertNull(DdlMetadata.findTable(ddl.getContext(), name));
            assertEquals(sql, ddl.autoDDLByJavaClass(true));
            assertNull(ddl.autoDDLByJavaClass(true));
        }

        /**
         * 删除本用例建出的实体表并关闭独立 DDL 连接，再清理空的 Db2 临时模式。
         */
        @Override
        public void close() {
            try (ddl) {
                database.dropTestTable(ddl, name);
            }
            dropDb2Schema();
        }

        /**
         * 删除当前用例创建的 Db2 模式。使用 RESTRICT 保证仅删除已清空的测试模式。
         */
        private void dropDb2Schema() {
            if (db2Schema != null) {
                jdbc.execute("DROP SCHEMA " + db2Schema + " RESTRICT");
            }
        }
    }
}
