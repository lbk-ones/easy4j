package io.github.lbkones.datasource;

import io.github.lbkones.context.DataSourceContextHolder;
import io.github.lbkones.dbaccess.annotations.JdbcColumn;
import io.github.lbkones.dbaccess.annotations.JdbcTable;
import io.github.lbkones.dbaccess.dll.op.DynamicDDL;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.datasource.dynamic.DataSource;
import io.github.lbkones.datasource.dynamic.DsExecutor;
import io.github.lbkones.datasource.dynamic.DynamicDataSource;
import lombok.Data;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.Banner;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.datasource.ConnectionHolder;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 通过真实的 Spring 代理和两套独立的 H2 内存库验证动态切库与本地事务。
 * 每轮关闭应用容器，释放该轮的两个连接池。
 */
class RoutingTransactionTest {

    /**
     * 保留应用实际的自动装配、数据源切面和事务管理器。
     */
    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @Import(RouteService.class)
    static class TestApplication {
    }

    /**
     * 两个库使用同一张测试表，由写入的主键区分事务。
     */
    @Data
    @JdbcTable(name = "route_entry")
    public static class Entry {
        @JdbcColumn(isPrimaryKey = true)
        private Long id;
    }

    /**
     * 测试通过容器代理分别进入两层业务方法，避免内部自调用跳过切面。
     */
    static class RouteService {

        /**
         * 在报表库事务内执行业务，回调抛出运行时异常时由 Spring 回滚。
         *
         * @param operation 事务内执行的读写
         */
        @DataSource("report")
        @Transactional
        public void report(Runnable operation) {
            operation.run();
        }

        /**
         * 未配置的标识沿用主库回退规则，挂起外层事务后单独提交或回滚。
         *
         * @param operation 独立事务内执行的读写
         */
        @DataSource("unknown")
        @Transactional(propagation = Propagation.REQUIRES_NEW)
        public void fallback(Runnable operation) {
            operation.run();
        }
    }

    /**
     * 验证提交、内外层回滚、路由恢复和报表库连接失败时的主库可用性。
     *
     * @param druid 为真使用 Druid，否则使用 HikariCP
     * @throws Exception 无法关闭测试用的报表连接池
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void restoresRoutesAndTransactions(boolean druid) throws Exception {
        try (var context = new SpringApplicationBuilder(TestApplication.class)
                .web(WebApplicationType.NONE).bannerMode(Banner.Mode.OFF)
                .logStartupInfo(false).registerShutdownHook(false)
                .run("--easy4j.druid-enable=" + druid,
                        "--easy4j.data-source-url=jdbc:h2:mem:txMain@sa:",
                        "--spring.datasource.druid.min-idle=1",
                        "--easy4j.dynamic-data-source.enabled=true",
                        "--easy4j.dynamic-data-source.datasource.report.url=jdbc:h2:mem:txReport@sa:")) {
            var routing = context.getBean(DynamicDataSource.class);
            var report = routing.getResolvedDataSources().get("report");
            var service = context.getBean(RouteService.class);
            var executor = context.getBean(DsExecutor.class);
            var database = context.getBean(IDBAccess.class);
            /*
             * 两个库分别建表，防止 H2 的 DDL 隐式提交影响业务事务断言。
             */
            try (var mainTable = new DynamicDDL(routing.getResolvedDefaultDataSource(), null, Entry.class);
                 var reportTable = new DynamicDDL(report, null, Entry.class)) {
                mainTable.autoDDLByJavaClass(true);
                reportTable.autoDDLByJavaClass(true);
            }

            service.report(() -> {
                save(routing, database, 1L);
                assertThatThrownBy(() -> service.fallback(() -> {
                    save(routing, database, 2L);
                    throw new IllegalStateException("主库写入失败");
                })).isInstanceOf(IllegalStateException.class).hasMessage("主库写入失败");
                assertThat(DataSourceContextHolder.getDataSourceKey()).isEqualTo("report");
                assertThat(database.queryByPrimaryKey(1L, Entry.class)).isNotNull();
            });
            assertThat(database.queryAll(Entry.class)).isEmpty();

            /*
             * 内层主库提交后，外层报表事务回滚不应撤销已经提交的独立事务。
             */
            assertThatThrownBy(() -> service.report(() -> {
                save(routing, database, 3L);
                service.fallback(() -> save(routing, database, 4L));
                assertThat(DataSourceContextHolder.getDataSourceKey()).isEqualTo("report");
                /*
                 * 挂起报表事务重新借连接，避免原有绑定连接掩盖路由恢复错误。
                 * 新连接只能看到报表库已提交的第 1 行。
                 */
                var committed = executor.executeInNewTransactionUnchecked(() -> database.queryAll(Entry.class));
                assertThat(committed).extracting(Entry::getId).containsExactly(1L);
                throw new IllegalStateException("报表写入失败");
            })).isInstanceOf(IllegalStateException.class).hasMessage("报表写入失败");
            assertThat(DataSourceContextHolder.getDataSourceKey()).isEqualTo(DataSourceContextHolder.DEFAULT_KEY);
            assertThat(database.queryAll(Entry.class)).extracting(Entry::getId).containsExactly(4L);
            service.report(() -> assertThat(database.queryAll(Entry.class))
                    .extracting(Entry::getId).containsExactly(1L));

            /*
             * 主动关闭报表库触发事务创建失败，验证业务未执行且下一次主库访问不受影响。
             */
            ((AutoCloseable) report).close();
            assertThatThrownBy(() -> service.report(() -> save(routing, database, 5L)))
                    .isInstanceOf(CannotCreateTransactionException.class);
            assertThat(TransactionSynchronizationManager.hasResource(routing)).isFalse();
            assertThat(DataSourceContextHolder.getDataSourceKey()).isEqualTo(DataSourceContextHolder.DEFAULT_KEY);
            assertThat(database.queryAll(Entry.class)).extracting(Entry::getId).containsExactly(4L);
        }
    }

    /**
     * 在当前事务内通过 ORM 写入，验证 ORM 使用 Spring 绑定的连接且可读到未提交数据。
     *
     * @param routing 容器中的首选路由数据源
     * @param database 当前应用的 ORM
     * @param id 本次写入的主键
     */
    private void save(DynamicDataSource routing, IDBAccess database, long id) {
        var holder = (ConnectionHolder) TransactionSynchronizationManager.getResource(routing);
        assertThat(holder).isNotNull();
        var connection = database.getConnection();
        try {
            assertThat(connection).isSameAs(holder.getConnection());
        } finally {
            DataSourceUtils.releaseConnection(connection, routing);
        }
        var entry = new Entry();
        entry.setId(id);
        database.save(entry, Entry.class);
        assertThat(database.queryByPrimaryKey(id, Entry.class)).isEqualTo(entry);
    }
}
