package io.github.lbkones.dbaccess.dll;

import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.dbaccess.dialect.impl.DB2Dialect;
import io.github.lbkones.dbaccess.dialect.impl.DorisDialect;
import io.github.lbkones.dbaccess.dialect.impl.H2Dialect;
import io.github.lbkones.dbaccess.dialect.impl.MysqlDialect;
import io.github.lbkones.dbaccess.dialect.impl.OracleDialect;
import io.github.lbkones.dbaccess.dialect.impl.PostgresqlDialect;
import io.github.lbkones.dbaccess.dialect.impl.SQLServerDialect;
import io.github.lbkones.dbaccess.dialect.impl.StarRocksDialect;
import io.github.lbkones.dbaccess.dll.op.OpConfig;
import io.github.lbkones.dbaccess.dll.op.OpContext;
import io.github.lbkones.dbaccess.dll.op.OpSelector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.Time;
import java.util.List;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 通过公开枚举入口和 JDBC 方言校验统一字段类型契约。
 * 仅解析类型名称和 Java 声明，无需建立数据库连接。
 */
class FieldTypeTest {

    /**
     * 遍历全部产品的类型声明，确保每项都能提供建表和反向映射所需的信息。
     */
    @Test
    void exposesEveryProductThroughFieldType() {
        checkTypes(SQLiteFieldType.values(), SQLiteFieldType::getFromDataType, SQLiteFieldType::getByClass);
        checkTypes(MySQLFieldType.values(), MySQLFieldType::getFromDataType, MySQLFieldType::getByClass);
        checkTypes(PgSQLFieldType.values(), PgSQLFieldType::getFromDataType, PgSQLFieldType::getByClass);
        checkTypes(OracleFieldType.values(), OracleFieldType::getFromDataType, OracleFieldType::getByClass);
        checkTypes(H2SqlFieldType.values(), H2SqlFieldType::getFromDataType, H2SqlFieldType::getByClass);
        checkTypes(DB2FieldType.values(), DB2FieldType::getFromDataType, DB2FieldType::getByClass);
        checkTypes(SqlServerFieldType.values(), SqlServerFieldType::getFromDataType, SqlServerFieldType::getByClass);
        checkTypes(DorisFieldType.values(), DorisFieldType::getFromDataType, DorisFieldType::getByClass);
        checkTypes(StarRocksFieldType.values(), StarRocksFieldType::getFromDataType, StarRocksFieldType::getByClass);
        checkTypes(OpenGaussFieldType.values(), OpenGaussFieldType::getFromDataType, OpenGaussFieldType::getByClass);
    }

    /**
     * 允许多个枚举项共用同一个基础类型名或 Java 类型，具体优先级由产品用例独立验证。
     *
     * @param <T> 当前产品实现的字段类型
     * @param types 产品的所有枚举项
     * @param byName 产品公开的 SQL 类型名查找入口
     * @param byClass 产品公开的 Java 类型查找入口
     */
    private <T extends FieldType> void checkTypes(T[] types,
                                                  Function<String, T> byName,
                                                  Function<Class<?>, T> byClass) {
        assertNull(byName.apply(null));
        assertNull(byName.apply("  "));
        assertNull(byName.apply("UNKNOWN_TYPE"));
        assertNull(byClass.apply(null));
        for (T type : types) {
            assertNotNull(byName.apply(type.getFieldType()), type::getFieldType);
            assertFalse(type.sqlTemplate().isBlank(), type::getFieldType);
            assertSame(type.javaTypes().get(0), type.preferredJavaType());
            for (Class<?> javaType : type.javaTypes()) {
                assertNotNull(byClass.apply(javaType), javaType::getName);
            }
            for (String alias : type.aliases()) {
                assertSame(type, byName.apply(alias), alias);
            }
        }
    }

    /**
     * 通过建表器选取实际列约束，复现二进制、位串、时间和浮点列省略长度时的错误。
     *
     * @param product 当前操作的数据库产品
     * @param name 不带参数的数据库类型名
     * @param expected 补齐必要参数后的完整声明
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "MYSQL | VARBINARY | VARBINARY(255)",
            "MYSQL | DECIMAL UNSIGNED | DECIMAL(6,4) UNSIGNED",
            "MYSQL | DOUBLE UNSIGNED | DOUBLE UNSIGNED",
            "MARIADB | BINARY | BINARY(255)",
            "H2 | VARBINARY | VARBINARY(255)",
            "ORACLE | RAW | RAW(255)",
            "DB2 | GRAPHIC | GRAPHIC(127)",
            "DB2 | CHAR | CHAR(254)",
            "DB2 | BINARY | BINARY(254)",
            "DB2 | DECFLOAT | DECFLOAT(34)",
            "POSTGRE_SQL | BIT VARYING | BIT VARYING(1)",
            "SQL_SERVER | BINARY | BINARY(255)",
            "SQL_SERVER | DATETIMEOFFSET | DATETIMEOFFSET(3)",
            "SQL_SERVER | FLOAT | FLOAT(53)",
            "SQL_SERVER | TIME | TIME(0)",
            "DORIS | CHAR | CHAR(255)",
            "STARROCKS | DECIMAL | DECIMAL(6,4)",
            "OPEN_GAUSS | VARCHAR | VARCHAR(255)",
            "SQLITE | TEXT | TEXT"
    })
    void suppliesMissingLength(DbType product, String name, String expected) {
        var context = new OpContext().setDbType(product.getDb()).setOpConfig(new OpConfig());
        var field = new DDLFieldInfo().setFieldClass(String.class).setDataType(name);
        assertEquals(expected, OpSelector.selectOpCC(context).getDataType(field));
    }

    /**
     * 显式参数应覆盖默认值，成员列表必须按字符串转义，不能被默认长度代替。
     */
    @Test
    void preservesExplicitArgumentsAndValidatesMembers() {
        var context = new OpContext().setDbType(DbType.MYSQL.getDb()).setOpConfig(new OpConfig());
        var columns = OpSelector.selectOpCC(context);
        var field = new DDLFieldInfo().setFieldClass(BigDecimal.class).setDataType("DECIMAL")
                .setDataLength(8).setDataDecimal(2).setDataTypeAttr(new String[]{"12", "0"});
        assertEquals("DECIMAL(12,0)", columns.getDataType(field));
        field.setDataTypeAttr(new String[]{"9"});
        assertEquals("DECIMAL(9,2)", columns.getDataType(field));
        field.setSource("1").setDataDecimal(0).setDataTypeAttr(null);
        assertEquals("DECIMAL(8,0)", columns.getDataType(field));
        field.setSource(null).setDataType("FLOAT");
        assertEquals("FLOAT(8,0)", columns.getDataType(field));
        field.setDataType("DOUBLE UNSIGNED").setDataTypeAttr(new String[]{"11", "3"});
        assertEquals("DOUBLE(11,3) UNSIGNED", columns.getDataType(field));
        field.setDataType("ENUM").setDataTypeAttr(null);
        assertThrows(EasyException.class, () -> columns.getDataType(field));
        field.setDataTypeAttr(new String[]{"it's", "ok"});
        assertEquals("ENUM('it''s','ok')", columns.getDataType(field));
    }

    /**
     * 检查数组、列表及 openGauss 的包装类型旧入口，并确保公共列表不可修改。
     */
    @Test
    void preservesLegacyAccessorsAndSqlTemplates() {
        FieldType varchar = MySQLFieldType.VARCHAR;
        assertArrayEquals(new Class<?>[]{String.class}, MySQLFieldType.VARCHAR.getJavaTypes());
        assertEquals("VARCHAR({0})", varchar.sqlTemplate());
        assertThrows(UnsupportedOperationException.class, () -> varchar.javaTypes().clear());
        assertEquals("VARCHAR(MAX)", SqlServerFieldType.VARCHAR_MAX.sqlTemplate());
        assertEquals(List.of(int.class, Integer.class), DorisFieldType.INT.getJavaTypes());
        assertEquals(List.of(int.class, Integer.class), OpenGaussFieldType.SERIAL.javaTypes());
        assertSame(Integer.class, OpenGaussFieldType.SERIAL.getJavaType());
        assertSame(int.class, OpenGaussFieldType.SERIAL.getPrimitiveType());
    }

    /**
     * 所有产品通过公共接口声明参数形式，仅分析库声明分桶能力。
     */
    @Test
    void exposesKeyModelRulesOnFieldType() {
        FieldType varchar = DorisFieldType.VARCHAR;
        assertSame(FieldType.Parameters.LENGTH, varchar.getParameters());
        assertTrue(varchar.isKeyAllowed());
        FieldType decimal = StarRocksFieldType.DECIMAL;
        assertSame(FieldType.Parameters.PRECISION_SCALE, decimal.getParameters());
        assertFalse(decimal.isKeyAllowed());
        FieldType id = StarRocksFieldType.INT;
        assertSame(FieldType.Parameters.NONE, id.getParameters());
        assertTrue(id.isKeyAllowed());
        assertEquals(StarRocksFieldType.INT.getAliases(), id.aliases());

        FieldType relational = MySQLFieldType.VARCHAR;
        assertSame(FieldType.Parameters.LENGTH, relational.getParameters());
        assertFalse(relational.isKeyAllowed());
        assertEquals("VARCHAR({0})", relational.sqlTemplate());
    }

    /**
     * 候选范围可小于整个产品类型表，查找需遵守传入顺序并拒绝范围外的类型。
     */
    @Test
    void honorsCallerProvidedSubsetAndOrder() {
        DorisFieldType[] candidates = {DorisFieldType.STRING, DorisFieldType.VARCHAR};
        assertSame(DorisFieldType.STRING, FieldType.findByClass(candidates, String.class));
        assertSame(DorisFieldType.STRING, FieldType.findByName(candidates, " LongText "));
        assertNull(FieldType.findByName(candidates, "INT"));
        assertNull(FieldType.findByName(candidates, null));
        assertNull(FieldType.findByClass(candidates, null));
        assertSame(MySQLFieldType.VARCHAR, FieldType.findByName(MySQLFieldType.values(), "varchar"));
    }

    /**
     * 覆盖带精度、多词、列修饰符和兼容协议别名，避免一种产品的规则影响其他产品。
     */
    @Test
    void retainsProductSpecificNameRules() {
        assertSame(DB2FieldType.DECIMAL, DB2FieldType.getFromDataType(" decimal(12,2) "));
        assertSame(OracleFieldType.NUMBER_INT, OracleFieldType.getFromDataType("NUMBER(19)"));
        assertSame(H2SqlFieldType.CHARACTER_VARYING, H2SqlFieldType.getFromDataType("character varying"));
        assertSame(H2SqlFieldType.INT, H2SqlFieldType.getFromDataType("INT AUTO_INCREMENT"));
        assertSame(SqlServerFieldType.INT, SqlServerFieldType.getFromDataType("int identity"));
        assertSame(SqlServerFieldType.VARCHAR_MAX, SqlServerFieldType.getFromDataType("varchar(max)"));
        assertSame(MySQLFieldType.INT_UNSIGNED, MySQLFieldType.getFromDataType("int unsigned"));
        assertSame(PgSQLFieldType.TIMESTAMPTZ, PgSQLFieldType.getFromDataType("timestamp with time zone"));
        assertNull(MySQLFieldType.getFromDataType("varchar(12)"));
        assertNull(OpenGaussFieldType.getFromDataType(" serial "));
        assertSame(DorisFieldType.STRING, DorisFieldType.getFromDataType(" LongText "));
        assertSame(StarRocksFieldType.INT, FieldType.findByName(StarRocksFieldType.values(), " integer "));
    }

    /**
     * 时间类型同时命中父类和精确类型，验证 MySQL 按声明顺序、其他方言优先精确匹配。
     */
    @Test
    void retainsJavaTypePrecedence() {
        assertSame(MySQLFieldType.TIMESTAMP, MySQLFieldType.getByClass(Time.class));
        assertSame(MySQLFieldType.INT, MySQLFieldType.getByClass(BigInteger.class));
        assertNull(MySQLFieldType.getByClass(Object.class));
        assertSame(PgSQLFieldType.TIME, PgSQLFieldType.getByClass(Time.class));
        assertSame(PgSQLFieldType.TIMESTAMP, PgSQLFieldType.getByClass(java.util.Date.class));
        assertSame(DB2FieldType.INTEGER, DB2FieldType.getByClass(Integer.class));
        assertSame(DorisFieldType.VARCHAR, FieldType.findByClass(DorisFieldType.values(), String.class));
        assertSame(OpenGaussFieldType.BIGSERIAL, OpenGaussFieldType.getByClass(long.class));
    }

    /**
     * Db2 曾误用 Oracle 的类型表，导致 DECFLOAT 无法反向映射，且错误接受 VARCHAR2。
     * 同时检查旧配置入口和方言入口都使用 Db2 定义。
     */
    @Test
    @SuppressWarnings("deprecation")
    void resolvesDb2MetadataWithDb2Definitions() {
        DB2Dialect dialect = new DB2Dialect(null);
        assertSame(BigDecimal.class, dialect.getJavaClassByTypeNameAndDbType("DECFLOAT(34)#34"));
        assertSame(long.class, dialect.getJavaClassByTypeNameAndDbType("BIGINT#19"));
        assertNull(dialect.getJavaClassByTypeNameAndDbType("VARCHAR2"));
        assertSame(BigDecimal.class, new OpConfig().getJavaClassByTypeNameAndDbType("DECFLOAT", "db2"));
    }

    /**
     * 共享元数据解析流程后仍需保留各库的首选类型、单比特列规则和协议回退。
     */
    @Test
    void mapsJdbcTypesAndPreservesBitWidths() {
        assertSame(Long.class, new PostgresqlDialect(null).getJavaClassByTypeNameAndDbType("BIGINT#19"));
        assertSame(int.class, new OracleDialect(null).getJavaClassByTypeNameAndDbType("NUMBER(10)#10"));
        assertSame(String.class, new H2Dialect(null).getJavaClassByTypeNameAndDbType("CHARACTER VARYING#40"));
        assertSame(String.class, new SQLServerDialect(null).getJavaClassByTypeNameAndDbType("VARCHAR(MAX)#100"));
        assertNull(new H2Dialect(null).getJavaClassByTypeNameAndDbType(null));
        assertSame(int.class, new MysqlDialect(null).getJavaClassByTypeNameAndDbType("BIT#1"));
        assertSame(byte[].class, new MysqlDialect(null).getJavaClassByTypeNameAndDbType("bit#8"));
        assertSame(boolean.class, new DorisDialect(null).getJavaClassByTypeNameAndDbType("BIT#1"));
        assertSame(byte[].class, new StarRocksDialect(null).getJavaClassByTypeNameAndDbType("BIT#8"));
    }
}
