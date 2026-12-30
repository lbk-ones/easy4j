package io.github.lbkones.datasource;

import io.github.lbkones.context.DataSourceContextHolder;
import io.github.lbkones.datasource.RoutingTransactionTest.Entry;
import io.github.lbkones.datasource.RoutingTransactionTest.RouteService;
import io.github.lbkones.datasource.dynamic.DataSource;
import io.github.lbkones.datasource.dynamic.DynamicDataSource;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.datasource.ConnectionHolder;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionExecution;
import org.springframework.transaction.TransactionExecutionListener;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
import java.util.ArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * 复用主库和报表库的 H2 夹具，通过 Spring 代理验证不同事务传播方式下的实际读写。
 * 每轮使用独立的应用上下文，结束时关闭两个连接池并检查线程资源已释放。
 */
class RoutingPropagationTest {

    private final RoutingTransactionTest fixture = new RoutingTransactionTest();

    /**
     * 在类上指定报表库，各方法只声明事务传播方式，便于对照同库、跨库和无事务调用。
     */
    @DataSource("report")
    static class ReportPropagationService {

        /**
         * 有报表库事务时加入，否则在报表库非事务执行。
         *
         * @param operation 在报表库执行的业务
         */
        @Transactional(propagation = Propagation.SUPPORTS)
        public void supports(Runnable operation) {
            operation.run();
        }

        /**
         * 挂起已有事务，业务执行结束后恢复原事务。
         *
         * @param operation 不参与事务的报表业务
         */
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        public void notSupported(Runnable operation) {
            operation.run();
        }

        /**
         * 要求调用方已有报表库事务，缺失时应在进入业务前失败。
         *
         * @param operation 依赖现有事务的报表业务
         * @throws IllegalTransactionStateException 没有可加入的报表库事务
         */
        @Transactional(propagation = Propagation.MANDATORY)
        public void mandatory(Runnable operation) {
            operation.run();
        }

        /**
         * 在已有报表库事务中使用保存点，没有外层事务时新建事务。
         *
         * @param operation 需要保存点或新事务的报表业务
         * @throws IllegalTransactionStateException 外层连接属于其他库，无法创建报表库保存点
         */
        @Transactional(propagation = Propagation.NESTED)
        public void nested(Runnable operation) {
            operation.run();
        }

        /**
         * 仅允许在没有外层事务时执行报表业务。
         *
         * @param operation 不允许有外层事务的报表业务
         * @throws IllegalTransactionStateException 已有同库或其他库的事务
         */
        @Transactional(propagation = Propagation.NEVER)
        public void never(Runnable operation) {
            operation.run();
        }
    }

    /**
     * 两组测试均仅在报表库提交第 1 行，用实际查询结果验证非事务回调的目标库。
     *
     * @param database 本轮应用自动装配的 ORM
     */
    private void assertReportOutsideTransaction(IDBAccess database) {
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
        assertThat(database.queryAll(Entry.class)).extracting(Entry::getId).containsExactly(1L);
    }

    /**
     * 通过未提交行和连接持有者区分加入、挂起和保存点，统计实际新开的事务避免重复挂起。
     *
     * @param druid 为真使用 Druid，否则使用 HikariCP
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void respectsPropagationWithAnExistingTransaction(boolean druid) {
        try (var context = fixture.start(druid)) {
            var routing = context.getBean(DynamicDataSource.class);
            var database = context.getBean(IDBAccess.class);
            var service = context.getBean(RouteService.class);
            var report = context.getAutowireCapableBeanFactory().createBean(ReportPropagationService.class);
            fixture.createTables(routing);
            var started = new ArrayList<String>();
            context.getBean(DataSourceTransactionManager.class).addListener(new TransactionExecutionListener() {
                /**
                 * 只记录真正开启的事务，排除嵌套保存点通知。
                 *
                 * @param transaction 即将开始的事务或保存点
                 */
                @Override
                public void beforeBegin(TransactionExecution transaction) {
                    if (transaction.isNewTransaction()) {
                        started.add(DataSourceContextHolder.getDataSourceKey());
                    }
                }
            });

            Runnable forbidden = () -> fail("传播规则不允许执行业务");
            service.report(() -> {
                var outer = TransactionSynchronizationManager.getResource(routing);
                fixture.save(routing, database, 1L);
                Runnable joined = () -> {
                    assertThat(TransactionSynchronizationManager.getResource(routing)).isSameAs(outer);
                    assertThat(database.queryByPrimaryKey(1L, Entry.class)).isNotNull();
                };
                report.supports(joined);
                report.mandatory(joined);
                report.nested(() -> {
                    joined.run();
                    var status = TransactionAspectSupport.currentTransactionStatus();
                    assertThat(status.hasSavepoint()).isTrue();
                    fixture.save(routing, database, 2L);
                    status.setRollbackOnly();
                });
                assertThat(database.queryByPrimaryKey(2L, Entry.class)).isNull();
                report.notSupported(() -> {
                    assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
                    assertThat(database.queryByPrimaryKey(1L, Entry.class)).isNull();
                });
                assertThatThrownBy(() -> report.never(forbidden))
                        .isInstanceOf(IllegalTransactionStateException.class);

                /*
                 * 省略库名的注解切回主库，显式 REQUIRES_NEW 只能开启一次新事务，随后恢复报表库。
                 */
                service.inNewMainTransaction(() -> fixture.save(routing, database, 3L));
                joined.run();
            });
            assertThat(started).containsExactly("report", DataSourceContextHolder.DEFAULT_KEY);

            /*
             * 主库只有第 3 行，报表库只有第 1 行。跨库非事务查询必须挂起原连接，
             * 不能在主库执行，也不能把不支持跨库的传播方式悄悄改成独立事务。
             */
            service.inMainTransaction(() -> {
                var main = TransactionSynchronizationManager.getResource(routing);
                Runnable readReport = () -> assertReportOutsideTransaction(database);
                report.supports(readReport);
                report.notSupported(readReport);
                assertThatThrownBy(() -> report.mandatory(forbidden))
                        .isInstanceOf(IllegalTransactionStateException.class);
                assertThatThrownBy(() -> report.nested(forbidden))
                        .isInstanceOf(IllegalTransactionStateException.class);
                assertThatThrownBy(() -> report.never(forbidden))
                        .isInstanceOf(IllegalTransactionStateException.class);
                assertThat(TransactionSynchronizationManager.getResource(routing)).isSameAs(main);
                assertThat(database.queryAll(Entry.class)).extracting(Entry::getId).containsExactly(3L);
            });
            assertThat(started).containsExactly("report", DataSourceContextHolder.DEFAULT_KEY,
                    DataSourceContextHolder.DEFAULT_KEY);
            assertThat(TransactionSynchronizationManager.getResourceMap()).isEmpty();
        }
    }

    /**
     * 验证没有外层事务时的原有传播规则，并复现无事务同步作用域已借过主库连接后的跨库查询。
     *
     * @param druid 为真使用 Druid，否则使用 HikariCP
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void routesWithAndWithoutASynchronizedNonTransactionalConnection(boolean druid) {
        try (var context = fixture.start(druid)) {
            var routing = context.getBean(DynamicDataSource.class);
            var database = context.getBean(IDBAccess.class);
            var report = context.getAutowireCapableBeanFactory().createBean(ReportPropagationService.class);
            fixture.createTables(routing);
            assertThatThrownBy(() -> report.mandatory(() -> fail("缺少事务时不应执行业务")))
                    .isInstanceOf(IllegalTransactionStateException.class);
            report.nested(() -> {
                assertThat(TransactionAspectSupport.currentTransactionStatus().isNewTransaction()).isTrue();
                fixture.save(routing, database, 1L);
            });
            Runnable readReport = () -> assertReportOutsideTransaction(database);
            report.never(readReport);
            report.notSupported(readReport);
            report.supports(readReport);

            /*
             * 外层 SUPPORTS 未开启事务，但 Spring 在首次查询后会把主库连接绑定到路由数据源。
             * 内层 SUPPORTS 仍需读到报表库的第 1 行，退出后主库查询继续返回空。
             */
            var outer = new TransactionTemplate(context.getBean(DataSourceTransactionManager.class));
            outer.setPropagationBehavior(TransactionDefinition.PROPAGATION_SUPPORTS);
            outer.executeWithoutResult(status -> {
                assertThat(status.hasTransaction()).isFalse();
                /*
                 * 首次借连接发生在报表库时，也不能让这一连接留在外层同步范围中。
                 */
                report.supports(readReport);
                assertThat(TransactionSynchronizationManager.hasResource(routing)).isFalse();
                assertThat(database.queryAll(Entry.class)).isEmpty();
                var main = TransactionSynchronizationManager.getResource(routing);
                assertThat(main).isNotNull();
                /*
                 * Spring 暂时归还无事务连接时，恢复回调可能是第一个重新借连接的调用方。
                 * 回调和随后外层查询都必须读到主库，避免报表连接被缓存到主库的持有者。
                 */
                var resumed = new ArrayList<String>();
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    /**
                     * 挂起回调仍属于外层，不能提前看到报表库的路由标识。
                     */
                    @Override
                    public void suspend() {
                        assertThat(DataSourceContextHolder.getDataSourceKey())
                                .isEqualTo(DataSourceContextHolder.DEFAULT_KEY);
                    }

                    /**
                     * 在 JDBC 同步回调恢复连接持有者后，通过 ORM 立即查询主库。
                     */
                    @Override
                    public void resume() {
                        resumed.add(DataSourceContextHolder.getDataSourceKey());
                        assertThat(database.queryAll(Entry.class)).isEmpty();
                    }
                });
                report.supports(readReport);
                assertThat(resumed).containsExactly(DataSourceContextHolder.DEFAULT_KEY);
                assertThat(TransactionSynchronizationManager.getResource(routing)).isSameAs(main);
                assertThat(database.queryAll(Entry.class)).isEmpty();
            });
            assertThat(TransactionSynchronizationManager.getResourceMap()).isEmpty();
            assertThat(DataSourceContextHolder.getDataSourceKey()).isEqualTo(DataSourceContextHolder.DEFAULT_KEY);
        }
    }

    /**
     * 手动绑定的非事务连接没有参与 Spring 的挂起回调。拒绝跨库业务并保留原连接给持有者。
     *
     * @param druid 为真使用 Druid，否则使用 HikariCP
     * @throws SQLException 测试无法取得、检查或归还主库连接
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void rejectsConnectionThatCannotBeSuspended(boolean druid) throws SQLException {
        try (var context = fixture.start(druid)) {
            var routing = context.getBean(DynamicDataSource.class);
            var service = context.getBean(RouteService.class);
            try (var connection = routing.getConnection()) {
                var holder = new ConnectionHolder(connection);
                TransactionSynchronizationManager.bindResource(routing, holder);
                try {
                    assertThatThrownBy(() -> service.report(() -> fail("不能使用手动绑定的主库连接")))
                            .isInstanceOf(IllegalTransactionStateException.class);
                    assertThat(connection.isClosed()).isFalse();
                    assertThat(TransactionSynchronizationManager.getResource(routing)).isSameAs(holder);
                    assertThat(DataSourceContextHolder.getDataSourceKey())
                            .isEqualTo(DataSourceContextHolder.DEFAULT_KEY);
                } finally {
                    TransactionSynchronizationManager.unbindResource(routing);
                }
            }
        }
    }
}
