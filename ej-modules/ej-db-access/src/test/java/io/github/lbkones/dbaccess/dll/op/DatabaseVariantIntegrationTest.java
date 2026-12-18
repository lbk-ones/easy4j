package io.github.lbkones.dbaccess.dll.op;

import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.dbaccess.annotations.JdbcColumn;
import io.github.lbkones.dbaccess.annotations.JdbcTable;
import io.github.lbkones.dbaccess.dll.DDLField;
import io.github.lbkones.dbaccess.dll.DDLTable;
import io.github.lbkones.dbaccess.dll.DDLFieldInfo;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import lombok.Data;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.time.Duration;
import java.util.List;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

/**
 * 使用原生 MySQL 或 PostgreSQL 驱动验证真实产品。仅在显式提供测试库地址时运行，
 * 测试只删除自己成功创建的表，外部数据库连接由 DDL 和 ORM 各自归还。
 */
@EnabledIfEnvironmentVariable(named = "EASY4J_VARIANT_TESTS", matches = "true")
class DatabaseVariantIntegrationTest {

    /**
     * 主键故意排在普通列之后，用于检验物理键列顺序与 ORM 参数绑定互不干扰。
     */
    @Data
    @JdbcTable(name = "ej_variant_entry")
    @DDLTable(comment = "分析库与关系库共用表")
    public static class Entry {
        @DDLField(comment = "业务名称")
        private String itemName;

        @JdbcColumn(isPrimaryKey = true)
        private Long id;
    }

    /**
     * 明细表故意将长文本排在可分桶列之前，验证调序后仍能保存两份完全相同的记录。
     */
    @Data
    @JdbcTable(name = "ej_variant_detail")
    @DDLTable(comment = "重复明细")
    public static class Detail {
        @DDLField(isLob = true)
        private String body;

        private Integer itemCode;
    }

    /**
     * 无主键的表保留重复行，分析库的排序键不能被反向识别成实体主键。
     *
     * @param product 使用 MySQL 协议的分析库产品
     */
    @ParameterizedTest
    @EnumSource(value = DbType.class, names = {"DORIS", "STARROCKS"})
    void preservesDuplicateRows(DbType product) {
        var source = source(product);
        try (var ddl = new DynamicDDL(source, null, Detail.class)) {
            assertNull(ddl.preview().actual(), "测试库必须没有同名表");
            ddl.autoDDLByJavaClass(true);
            try {
                var plan = ddl.preview();
                assertTrue(plan.actual().primaryKey().isEmpty());
                assertEquals(List.of(), plan.changes());
                var orm = OrmFactory.getInternal(source, config -> config.setPrintSqlIs(false));
                var detail = new Detail();
                detail.setBody("重复记录");
                detail.setItemCode(42);
                orm.batchSave(List.of(detail, detail), Detail.class, 2);
                assertEquals(List.of(detail, detail), orm.queryAll(Detail.class));
            } finally {
                ddl.dropTableIfExists(ddl.getContext().getTableName(), true);
            }
        }
    }

    /**
     * 使用独立的生成键表验证序列、自增列以及二级索引，避免干扰显式键的读写测试。
     */
    @Data
    @JdbcTable(name = "ej_variant_generated")
    @DDLTable(comment = "生成键验证")
    public static class Generated {
        @JdbcColumn(isPrimaryKey = true, autoIncrement = true)
        private Long id;

        @DDLField(isIndex = true)
        private String label;

        private Boolean enabled;

        @DDLField(isLob = true)
        private String textValue;
    }

    /**
     * 验证真实驱动提供的键列、索引和自增标记，分析库禁止推算并回填自增列。
     *
     * @param product 实际连接的数据库产品
     */
    @ParameterizedTest
    @EnumSource(value = DbType.class, names = {"DORIS", "STARROCKS", "OPEN_GAUSS"})
    void verifiesGeneratedKeys(DbType product) {
        var source = source(product);
        try (var ddl = new DynamicDDL(source, null, Generated.class)) {
            assertNull(ddl.preview().actual(), "测试库必须没有同名表");
            ddl.exeDDLStr(ddl.getCreateTableDDL());
            try {
                var comments = ddl.getCreateTableComments();
                if (comments != null) {
                    for (String comment : comments) ddl.exeDDLStr(comment);
                }
                for (String index : ddl.getIndexList()) ddl.exeDDLStr(index);
                var orm = OrmFactory.getInternal(source, config -> config.setPrintSqlIs(false));
                var item = new Generated();
                item.setEnabled(true);
                item.setTextValue("长文本内容");
                item.setLabel("生成键");
                orm.save(item, Generated.class);
                var loaded = orm.queryAll(Generated.class).get(0);
                assertNotNull(loaded.getId());
                assertTrue(loaded.getEnabled());
                assertEquals(item.getTextValue(), loaded.getTextValue());
                if (product == DbType.OPEN_GAUSS) assertEquals(loaded.getId(), item.getId());
                else assertNull(item.getId());
                /*
                 * StarRocks 异步创建索引，元数据可见后再判断是否存在重复的索引差异。
                 */
                await().pollInSameThread()
                        .atMost(Duration.ofSeconds(30))
                        .until(() -> !ddl.preview().actual().indexes().isEmpty());
                var plan = ddl.preview();
                assertTrue(plan.actual().columns().get(0).autoIncrement());
                assertEquals(List.of("id"), plan.actual().primaryKey());
                assertEquals(List.of(), plan.changes());
            } finally {
                ddl.dropTableIfExists(ddl.getContext().getTableName(), true);
            }
        }
    }

    /**
     * 从测试进程的环境变量读取连接参数，使用实际协议对应的 JDBC 驱动。
     *
     * @param product 数据库枚举标识
     * @return 每次借用新连接的测试数据源
     */
    private DriverManagerDataSource source(DbType product) {
        String prefix = "EASY4J_TEST_" + product.name() + "_";
        return new DriverManagerDataSource(System.getenv(prefix + "URL"),
                System.getenv(prefix + "USER"), System.getenv(prefix + "PASSWORD"));
    }

    /**
     * 从实体建表、再次预览、写入、分页、更新和删除，并补充一个普通列。
     *
     * @param product 实际产品，连接参数使用 EASY4J_TEST_产品名_URL、USER 和 PASSWORD 环境变量
     * @throws Exception 连接、执行或清理失败
     */
    @ParameterizedTest
    @EnumSource(value = DbType.class, names = {"DORIS", "STARROCKS", "OPEN_GAUSS"})
    void exercisesRealDatabase(DbType product) throws Exception {
        var source = source(product);
        try (var ddl = new DynamicDDL(source, null, Entry.class)) {
            assertEquals(product.getDb(), ddl.getContext().getDbType());
            assertNull(ddl.preview().actual(), "测试库必须没有同名表");
            assertNotNull(ddl.autoDDLByJavaClass(true));
            try {
                var plan = ddl.preview();
                assertEquals(List.of("id"), plan.actual().primaryKey());
                assertEquals(List.of(), plan.changes());
                assertNull(ddl.autoDDLByJavaClass(false));

                var orm = OrmFactory.getInternal(source, config -> config.setPrintSqlIs(false));
                for (long id = 1; id <= 2; id++) {
                    Entry entry = new Entry();
                    entry.setItemName("名称" + id);
                    entry.setId(id);
                    orm.save(entry, Entry.class);
                }
                var page = orm.queryPage(WhereBuild.get().asc("id"), new Page<>(2, 1), Entry.class);
                assertEquals(2, page.getTotal());
                Entry row = page.getRecords(Entry.class).get(0);
                assertEquals("名称2", row.getItemName());
                row.setItemName("更新");
                orm.updateById(row, true, Entry.class);
                assertEquals("更新", orm.queryByPrimaryKey(2L, Entry.class).getItemName());
                orm.deleteByPrimaryKey(1L, Entry.class);
                assertNull(orm.queryByPrimaryKey(1L, Entry.class));

                orm.truncate(Entry.class);
                assertTrue(orm.queryAll(Entry.class).isEmpty());
                Entry next = new Entry();
                next.setId(3L);
                next.setItemName("批量");
                orm.batchSave(List.of(row, next), Entry.class, 2);
                assertEquals(2, orm.queryAll(Entry.class).size());

                ddl.getDdlTableInfo().getFieldInfoList().add(new DDLFieldInfo()
                        .setName("note").setFieldClass(String.class).setComment("补列"));
                assertTrue(ddl.autoDDLByJavaClass(true).contains("add column"));
                await().pollInSameThread()
                        .atMost(Duration.ofSeconds(30))
                        .until(() -> ddl.autoDDLByJavaClass(false) == null);
            } finally {
                ddl.dropTableIfExists(ddl.getContext().getTableName(), true);
            }
        }
    }
}
