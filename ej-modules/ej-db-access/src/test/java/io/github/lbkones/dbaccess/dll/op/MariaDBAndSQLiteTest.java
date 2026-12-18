package io.github.lbkones.dbaccess.dll.op;

import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.dbaccess.annotations.JdbcColumn;
import io.github.lbkones.dbaccess.annotations.JdbcTable;
import io.github.lbkones.dbaccess.dll.DDLField;
import io.github.lbkones.dbaccess.dll.DDLFieldInfo;
import io.github.lbkones.dbaccess.dll.DDLTable;
import io.github.lbkones.dbaccess.dll.DDLTableInfo;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import lombok.Data;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 从自动建表到 ORM 读写验证两种真实驱动的列元数据、索引和主键。
 * SQLite 在用例临时目录独立建库，MariaDB 仅在显式配置测试库后运行。
 */
class MariaDBAndSQLiteTest {

    /**
     * 使用显式自增列、带索引的保留字和缺省长度的二进制列验证跨库模型。
     */
    @Data
    @JdbcTable(name = "ej_dialect_entry")
    @DDLTable(comment = "数据库方言测试")
    public static class Entry {
        @JdbcColumn(name = "row_key", isPrimaryKey = true, autoIncrement = true)
        private Long id;

        @JdbcColumn(name = "order")
        @DDLField(isIndex = true, comment = "排序名称", isNotNull = true)
        private String label;

        @DDLField(dataType = "VARBINARY")
        private byte[] payload;

        @DDLField(dataLength = 12, dataDecimal = 2)
        private BigDecimal price;

        private Boolean enabled;

        @DDLField(dataType = "JSON")
        private String details;

        private LocalDateTime updatedAt;
    }

    /**
     * 只有自增键的表没有可绑定参数，插入时仍应为每个实例生成独立的键。
     */
    @Data
    @JdbcTable(name = "ej_dialect_entry")
    public static class KeyOnly {
        @JdbcColumn(name = "row_key", isPrimaryKey = true, autoIncrement = true)
        private Long id;
    }

    /**
     * 文件库允许 DDL 与 ORM 分别借用连接并读取同一个表。
     *
     * @param directory 当前测试独占的可写临时目录
     */
    @Test
    void sqlite(@TempDir Path directory) {
        String url = "jdbc:sqlite:" + directory.resolve("mysql_test.db");
        verify(OrmFactory.getTempDataSource(url, null, null), DbType.SQLITE);
    }

    /**
     * SQLite 复合主键只生成一次表约束，自增标记与复合主键冲突时在执行前拒绝。
     *
     * @param directory 当前测试独占的临时库目录
     */
    @Test
    void sqliteCompositeKey(@TempDir Path directory) {
        var source = OrmFactory.getTempDataSource("jdbc:sqlite:" + directory.resolve("keys.db"), null, null);
        var first = new DDLFieldInfo().setName("tenant_id").setFieldClass(Long.class).setPrimary(true);
        var second = new DDLFieldInfo().setName("item_id").setFieldClass(Long.class).setPrimary(true);
        var table = new DDLTableInfo().setTableName("ej_pair")
                .setFieldInfoList(List.of(first, second));
        try (var ddl = new DynamicDDL(source, null, table)) {
            first.setAutoIncrement(true);
            assertThrows(EasyException.class, ddl::getCreateTableDDL);
            first.setAutoIncrement(false);
            ddl.exeDDLStr(ddl.getCreateTableDDL());
            assertEquals(List.of("tenant_id", "item_id"), ddl.preview().actual().primaryKey());
            assertEquals(List.of(), ddl.preview().changes());
        }
    }

    /**
     * 按现有集成测试的环境变量约定连接独立的 MariaDB 测试库。
     */
    @Test
    @EnabledIfEnvironmentVariable(named = "EASY4J_TEST_MARIADB_URL", matches = ".+")
    void mariaDB() {
        verify(OrmFactory.getTempDataSource(
                System.getenv("EASY4J_TEST_MARIADB_URL"),
                System.getenv("EASY4J_TEST_MARIADB_USER"),
                System.getenv("EASY4J_TEST_MARIADB_PASSWORD")), DbType.MARIADB);
    }

    /**
     * 检查建表幂等、补列、单行和多行生成键、分页与按键修改。
     * 先确认表名未被占用，结束时仅清理本次创建的表。
     *
     * @param source 当前测试库数据源
     * @param product 预期从 JDBC 识别的数据库产品
     */
    private void verify(DataSource source, DbType product) {
        String schema = product == DbType.SQLITE ? "main" : null;
        try (var ddl = new DynamicDDL(source, schema, Entry.class)) {
            assertEquals(product.getDb(), ddl.getContext().getDbType());
            assertNull(ddl.preview().actual(), "测试库已有同名表");
            ddl.autoDDLByJavaClass(true);
            try {
                assertNull(ddl.autoDDLByJavaClass(true));
                assertEquals(List.of(), ddl.preview().changes());
                /*
                 * 再通过独立连接反向解析，确认驱动上报的精度和小数位能还原为实体声明。
                 */
                try (var reverse = new DynamicDDL(source, "ej_dialect_entry")) {
                    var price = reverse.getDdlTableInfo().getFieldInfoList().stream()
                            .filter(field -> "price".equalsIgnoreCase(field.getName()))
                            .findFirst().orElseThrow();
                    assertEquals(BigDecimal.class, price.getFieldClass());
                    assertEquals(12, price.getDataLength());
                    assertEquals(2, price.getDataDecimal());
                }
                var orm = OrmFactory.getInternal(source, config -> config.setInTransaction(true).setPrintSqlIs(false));
                Entry first = new Entry();
                first.setLabel("第一行");
                first.setPayload(new byte[]{0, 1, -1});
                first.setPrice(new BigDecimal("12.34"));
                first.setEnabled(true);
                first.setDetails("{\"active\":true}");
                first.setUpdatedAt(LocalDateTime.of(2026, 12, 15, 9, 10, 12));
                orm.save(first, Entry.class);
                assertNotNull(first.getId());
                assertEquals(first, orm.queryByPrimaryKey(first.getId(), Entry.class));

                Entry second = new Entry();
                second.setLabel("第二行");
                Entry third = new Entry();
                third.setLabel("第三行");
                orm.save(List.of(second, third), Entry.class);
                assertNotNull(second.getId());
                assertNotNull(third.getId());
                assertNotEquals(second.getId(), third.getId());
                var page = orm.queryPage(WhereBuild.get().asc("row_key"), new Page<>(2, 1), Entry.class);
                assertEquals(3, page.getTotal());
                assertEquals(second, page.getRecords(Entry.class).get(0));
                third.setLabel("已修改");
                assertEquals(1, orm.updateById(third, true, Entry.class));
                assertEquals(third, orm.queryByPrimaryKey(third.getId(), Entry.class));
                assertEquals(1, orm.deleteById(first, Entry.class));
                assertNull(orm.queryByPrimaryKey(first.getId(), Entry.class));
                /*
                 * 第二行违反非空约束时，首行和生成键都不能残留，重试仍可使用原实体。
                 */
                Entry pending = new Entry();
                pending.setLabel("待重试");
                assertThrows(DataAccessException.class, () -> orm.save(List.of(pending, new Entry()), Entry.class));
                assertNull(pending.getId());
                assertEquals(2, orm.queryAll(Entry.class).size());

                /*
                 * 批量写入和按主键删除应参与同一事务，回滚后恢复原来的两行。
                 */
                var transaction = new TransactionTemplate(new DataSourceTransactionManager(source));
                transaction.executeWithoutResult(status -> {
                    assertEquals(2, orm.batchDeleteByPrimaryKeys(List.of(second.getId(), third.getId()), Entry.class));
                    assertThrows(DataAccessException.class, () -> orm.save(List.of(pending, new Entry()), Entry.class));
                    assertNull(pending.getId());
                    assertTrue(orm.queryAll(Entry.class).isEmpty());
                    Entry item = new Entry();
                    item.setLabel("批量写入");
                    assertEquals(2, orm.batchSave(List.of(item, item), Entry.class, 1));
                    assertNull(orm.queryByPrimaryKey(second.getId(), Entry.class));
                    status.setRollbackOnly();
                });
                assertEquals(second, orm.queryByPrimaryKey(second.getId(), Entry.class));
                assertEquals(2, orm.queryAll(Entry.class).size());

                /*
                 * 向已有数据的表追加可空列，重复自动建表不应再次生成该语句。
                 */
                var column = new DDLFieldInfo().setName("note").setFieldClass(String.class);
                ddl.getContext().getDdlTableInfo().getFieldInfoList().add(column);
                assertEquals(DdlPlan.Kind.ADD_COLUMN, ddl.preview().changes().get(0).kind());
                assertNotNull(ddl.autoDDLByJavaClass(true));
                assertNull(ddl.autoDDLByJavaClass(true));
                assertEquals(List.of(), ddl.preview().changes());
                orm.truncate(Entry.class);
                assertTrue(orm.queryAll(Entry.class).isEmpty());
            } finally {
                ddl.dropTableIfExists(ddl.getContext().getTableName(), true);
            }
        }

        /*
         * 上一模型清理后复用当前测试表名，验证不含业务列的批量保存。
         */
        try (var ddl = new DynamicDDL(source, schema, KeyOnly.class)) {
            assertNull(ddl.preview().actual());
            ddl.autoDDLByJavaClass(true);
            try {
                var orm = OrmFactory.getInternal(source, config -> config.setPrintSqlIs(false));
                KeyOnly first = new KeyOnly();
                KeyOnly second = new KeyOnly();
                orm.save(List.of(first, second), KeyOnly.class);
                assertNotNull(first.getId());
                assertNotNull(second.getId());
                assertNotEquals(first.getId(), second.getId());
                assertEquals(2, orm.queryAll(KeyOnly.class).size());
            } finally {
                ddl.dropTableIfExists(ddl.getContext().getTableName(), true);
            }
        }
    }
}
