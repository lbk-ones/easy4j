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
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.Banner;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.datasource.ConnectionHolder;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.sql.Connection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.fail;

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
    @Import({RouteService.class, ReportService.class, MissingRouteService.class})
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
     * 测试通过容器代理进入各层业务方法，避免内部自调用跳过路由和事务通知。
     */
    static class RouteService {

        /**
         * 从默认路由进入主库事务，运行时异常传出时由 Spring 回滚。
         *
         * @param operation 主库事务内执行的业务
         */
        @Transactional
        public void inMainTransaction(Runnable operation) {
            operation.run();
        }

        /**
         * 仅指定报表库，验证切换数据源时是否自动处理已有事务。
         *
         * @param operation 按报表库路由执行的业务
         */
        @DataSource("report")
        public void routeToReport(Runnable operation) {
            operation.run();
        }

        /**
         * 省略数据源名称时使用主库，仅当当前活动事务属于主库时复用其连接。
         *
         * @param operation 按主库路由执行的业务
         */
        @DataSource
        public void routeToMain(Runnable operation) {
            operation.run();
        }

        /**
         * 切回主库并声明默认 REQUIRED，验证不会加入已经挂起的主库事务。
         *
         * @param operation 主库事务内执行的业务
         */
        @DataSource
        @Transactional
        public void requiredMain(Runnable operation) {
            operation.run();
        }

        /**
         * 默认事务传播下，进入报表库时新建事务，已在报表库时加入现有事务。
         *
         * @param operation 事务内执行的读写
         */
        @DataSource("report")
        @Transactional
        public void report(Runnable operation) {
            operation.run();
        }

        /**
         * 省略数据源名称并显式要求主库新事务，挂起外层事务后单独提交或回滚。
         *
         * @param operation 独立事务内执行的读写
         */
        @DataSource
        @Transactional(propagation = Propagation.REQUIRES_NEW)
        public void inNewMainTransaction(Runnable operation) {
            operation.run();
        }
    }

    /**
     * 模拟类级库名未注册以及方法级库名拼写错误，校验代理只检查最终生效的标识。
     */
    @DataSource("missing")
    static class MissingRouteService {

        /**
         * 即使不执行 SQL，也应在进入方法之前报告类上的错误库名。
         */
        public void missing() {
            fail("不应执行未注册数据源上的业务");
        }

        /**
         * 纯空格属于显式传入的错误名称，不能转换成主库。
         */
        @DataSource(" ")
        public void whitespace() {
            fail("纯空格不能作为默认路由");
        }

        /**
         * 使用错误库名请求新事务，不应先挂起已有事务或调用写入逻辑。
         *
         * @param operation 如果意外执行将写入错误数据库的回调
         */
        @DataSource("reprot")
        @Transactional(propagation = Propagation.REQUIRES_NEW)
        public void write(Runnable operation) {
            operation.run();
        }

        /**
         * 显式空字符串覆盖类级路由，正常在主库上执行业务。
         *
         * @param operation 主库操作
         */
        @DataSource("")
        public void main(Runnable operation) {
            operation.run();
        }
    }

    /**
     * 从类继承报表路由和只读事务，写入方法单独声明传播方式和回滚规则。
     */
    @DataSource("report")
    @Transactional(transactionManager = "transactionManager", readOnly = true,
            isolation = Isolation.SERIALIZABLE, timeoutString = "${report.read-timeout:60}")
    static class ReportService {

        /**
         * 在类级只读事务中验证报表数据和实际事务属性。
         *
         * @param operation 读取数据及检查事务的回调
         */
        public void read(Runnable operation) {
            operation.run();
        }

        /**
         * 覆盖类级事务，受检的读写异常触发回滚，参数异常保留已经完成的写入。
         *
         * @param operation 写入数据后抛出指定异常的回调
         * @throws Throwable 原样传递回调异常，交由 Spring 决定是否回滚
         */
        @Transactional(propagation = Propagation.REQUIRED,
                rollbackFor = IOException.class, noRollbackFor = IllegalArgumentException.class)
        public void write(Executable operation) throws Throwable {
            operation.execute();
        }
    }

    /**
     * 启动配置主库和报表库的应用，使两种连接池使用相同的路由和事务装配。
     *
     * @param druid 为真使用 Druid，否则使用 HikariCP
     * @return 由调用方在本轮验证结束后关闭的应用上下文
     */
    ConfigurableApplicationContext start(boolean druid) {
        return new SpringApplicationBuilder(TestApplication.class)
                .web(WebApplicationType.NONE).bannerMode(Banner.Mode.OFF)
                .logStartupInfo(false).registerShutdownHook(false)
                .run("--easy4j.druid-enable=" + druid,
                        "--report.read-timeout=45",
                        "--easy4j.data-source-url=jdbc:h2:mem:txMain@sa:",
                        "--spring.datasource.druid.min-idle=1",
                        "--easy4j.dynamic-data-source.enabled=true",
                        "--easy4j.dynamic-data-source.datasource.report.url=jdbc:h2:mem:txReport@sa:");
    }

    /**
     * 在事务外分别建表，避免 H2 的 DDL 隐式提交影响业务事务断言。
     *
     * @param routing 当前应用的首选路由数据源
     */
    void createTables(DynamicDataSource routing) {
        var report = routing.getResolvedDataSources().get("report");
        try (var mainTable = new DynamicDDL(routing.getResolvedDefaultDataSource(), null, Entry.class);
             var reportTable = new DynamicDDL(report, null, Entry.class)) {
            mainTable.autoDDLByJavaClass(true);
            reportTable.autoDDLByJavaClass(true);
        }
    }

    /**
     * 同一套服务部署到单库环境时不再注册报表库。切库注解应被忽略，
     * 默认传播随主库回滚，显式的新事务仍能独立提交到主库。
     *
     * @param druid 为真使用 Druid，否则使用 HikariCP
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void usesOnlyMainAndPreservesSpringPropagationWhenRoutingDisabled(boolean druid) {
        try (var context = new SpringApplicationBuilder(TestApplication.class)
                .web(WebApplicationType.NONE).bannerMode(Banner.Mode.OFF)
                .logStartupInfo(false).registerShutdownHook(false)
                .run("--easy4j.druid-enable=" + druid,
                        "--easy4j.data-source-url=jdbc:h2:mem:txSingle@sa:",
                        "--easy4j.dynamic-data-source.enabled=false")) {
            var main = context.getBean(javax.sql.DataSource.class);
            assertThat(main).isNotInstanceOf(DynamicDataSource.class);
            try (var table = new DynamicDDL(main, null, Entry.class)) {
                table.autoDDLByJavaClass(true);
            }
            var database = context.getBean(IDBAccess.class);
            var service = context.getBean(RouteService.class);
            var missing = context.getBean(MissingRouteService.class);
            /*
             * 单独的注解不应启动事务。进入主库事务后，两个报表方法共用原连接，
             * 即使显式新事务指定了不存在的库名，也只按 Spring 的传播规则执行。
             */
            service.routeToReport(() -> assertThat(TransactionSynchronizationManager.isActualTransactionActive())
                    .isFalse());
            assertThatThrownBy(() -> service.inMainTransaction(() -> {
                var outer = TransactionSynchronizationManager.getResource(main);
                service.routeToReport(() -> {
                    assertThat(TransactionSynchronizationManager.getResource(main)).isSameAs(outer);
                    save(main, database, 1L);
                });
                service.report(() -> {
                    assertThat(TransactionSynchronizationManager.getResource(main)).isSameAs(outer);
                    save(main, database, 2L);
                });
                missing.write(() -> save(main, database, 3L));
                assertThat(TransactionSynchronizationManager.getResource(main)).isSameAs(outer);
                throw new IllegalStateException("主库回滚");
            })).isInstanceOf(IllegalStateException.class).hasMessage("主库回滚");
            assertThat(database.queryAll(Entry.class)).extracting(Entry::getId).containsExactly(3L);
            assertThat(DataSourceContextHolder.getDataSourceKey()).isEqualTo(DataSourceContextHolder.DEFAULT_KEY);
            assertThat(TransactionSynchronizationManager.getResourceMap()).isEmpty();
        }
    }

    /**
     * 解析未知标识时应直接拒绝，原路由、外层事务及两个库的数据均不受失败调用影响。
     *
     * @param druid 为真使用 Druid，否则使用 HikariCP
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void rejectsMissingRouteBeforeBusinessOrTransactionSuspension(boolean druid) {
        try (var context = start(druid)) {
            var routing = context.getBean(DynamicDataSource.class);
            var service = context.getBean(RouteService.class);
            var missing = context.getBean(MissingRouteService.class);
            var database = context.getBean(IDBAccess.class);
            createTables(routing);

            /*
             * 未开启事务时也要校验，方法级空名称可以覆盖错误的类级名称。
             */
            assertThatThrownBy(missing::missing).isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("missing");
            assertThatThrownBy(missing::whitespace).isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("[ ]");
            assertThatThrownBy(() -> missing.write(() -> save(routing, database, 1L)))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("reprot");
            assertThat(DataSourceContextHolder.getDataSourceKey()).isEqualTo(DataSourceContextHolder.DEFAULT_KEY);
            service.inMainTransaction(() -> {
                var main = TransactionSynchronizationManager.getResource(routing);
                assertThatThrownBy(missing::missing).isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("missing");
                missing.main(() -> {
                    assertThat(TransactionSynchronizationManager.getResource(routing)).isSameAs(main);
                    save(routing, database, 2L);
                });
            });
            service.report(() -> {
                var report = TransactionSynchronizationManager.getResource(routing);
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    /**
                     * 错误库名必须在调用 Spring 挂起逻辑之前被拒绝。
                     */
                    @Override
                    public void suspend() {
                        fail("未知库名不应挂起报表事务");
                    }
                });
                assertThatThrownBy(() -> missing.write(() -> save(routing, database, 3L)))
                        .isInstanceOf(IllegalStateException.class).hasMessageContaining("reprot");
                assertThat(TransactionSynchronizationManager.getResource(routing)).isSameAs(report);
                assertThat(DataSourceContextHolder.getDataSourceKey()).isEqualTo("report");
                save(routing, database, 4L);
            });
            assertThat(database.queryAll(Entry.class)).extracting(Entry::getId).containsExactly(2L);
            service.routeToReport(() -> assertThat(database.queryAll(Entry.class))
                    .extracting(Entry::getId).containsExactly(4L));
            assertThat(TransactionSynchronizationManager.getResourceMap()).isEmpty();
        }
    }

    /**
     * 内层只声明数据源时，跨库独立提交或回滚，同库保留原事务，事务外仍只切换路由。
     *
     * @param druid 为真使用 Druid，否则使用 HikariCP
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void startsIndependentTransactionOnlyWhenChangingPools(boolean druid) {
        try (var context = start(druid)) {
            var routing = context.getBean(DynamicDataSource.class);
            var service = context.getBean(RouteService.class);
            var database = context.getBean(IDBAccess.class);
            createTables(routing);

            /*
             * 未指定库名的内层方法应能读取主库未提交数据。报表库单独提交后，外层回滚只撤销主库写入。
             */
            assertThatThrownBy(() -> service.inMainTransaction(() -> {
                var main = TransactionSynchronizationManager.getResource(routing);
                save(routing, database, 1L);
                service.routeToMain(() -> {
                    assertThat(TransactionSynchronizationManager.getResource(routing)).isSameAs(main);
                    assertThat(database.queryByPrimaryKey(1L, Entry.class)).isNotNull();
                });
                service.routeToReport(() -> {
                    var report = TransactionSynchronizationManager.getResource(routing);
                    assertThat(report).isNotNull().isNotSameAs(main);
                    save(routing, database, 2L);
                    service.routeToReport(() -> {
                        assertThat(TransactionSynchronizationManager.getResource(routing)).isSameAs(report);
                        assertThat(database.queryByPrimaryKey(2L, Entry.class)).isNotNull();
                    });
                });
                assertThat(TransactionSynchronizationManager.getResource(routing)).isSameAs(main);
                assertThat(DataSourceContextHolder.getDataSourceKey()).isEqualTo(DataSourceContextHolder.DEFAULT_KEY);
                throw new IllegalStateException("主库回滚");
            })).isInstanceOf(IllegalStateException.class).hasMessage("主库回滚");
            assertThat(database.queryAll(Entry.class)).isEmpty();
            service.routeToReport(() -> {
                assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
                assertThat(database.queryAll(Entry.class)).extracting(Entry::getId).containsExactly(2L);
            });

            /*
             * 内层报表事务失败后，外层捕获异常，继续使用恢复的主库连接并成功提交。
             */
            service.inMainTransaction(() -> {
                var main = TransactionSynchronizationManager.getResource(routing);
                assertThatThrownBy(() -> service.routeToReport(() -> {
                    save(routing, database, 3L);
                    throw new IllegalStateException("报表库回滚");
                })).isInstanceOf(IllegalStateException.class).hasMessage("报表库回滚");
                assertThat(TransactionSynchronizationManager.getResource(routing)).isSameAs(main);
                assertThat(DataSourceContextHolder.getDataSourceKey()).isEqualTo(DataSourceContextHolder.DEFAULT_KEY);
                save(routing, database, 4L);
            });
            assertThat(database.queryAll(Entry.class)).extracting(Entry::getId).containsExactly(4L);
            service.routeToReport(() -> assertThat(database.queryAll(Entry.class))
                    .extracting(Entry::getId).containsExactly(2L));
            assertThat(TransactionSynchronizationManager.hasResource(routing)).isFalse();
        }
    }

    /**
     * 默认 REQUIRED 首次跨库独立开启事务，随后调用同一方法时复用报表连接。
     * 反向切回主库时独立标记回滚，验证每层的事务状态、连接和路由都能正确恢复。
     *
     * @param druid 为真使用 Druid，否则使用 HikariCP
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void comparesWithBoundPoolAcrossNestedRoutes(boolean druid) {
        try (var context = start(druid)) {
            var routing = context.getBean(DynamicDataSource.class);
            var service = context.getBean(RouteService.class);
            var database = context.getBean(IDBAccess.class);
            createTables(routing);

            service.inMainTransaction(() -> {
                var outer = TransactionSynchronizationManager.getResource(routing);
                save(routing, database, 1L);
                service.report(() -> {
                    /*
                     * 同一个方法先跨库再同库，不能把第一次调用的独立事务传播方式写入注解缓存。
                     */
                    var report = TransactionSynchronizationManager.getResource(routing);
                    assertThat(report).isNotSameAs(outer);
                    assertThat(DataSourceContextHolder.getDataSourceKey()).isEqualTo("report");
                    save(routing, database, 2L);
                    service.report(() -> {
                        assertThat(TransactionSynchronizationManager.getResource(routing)).isSameAs(report);
                        assertThat(database.queryByPrimaryKey(2L, Entry.class)).isNotNull();
                        service.routeToMain(() -> {
                            /*
                             * 两个外层事务都处于挂起状态，此时主库应使用另一条连接。
                             */
                            assertThat(TransactionSynchronizationManager.getResource(routing))
                                    .isNotSameAs(outer).isNotSameAs(report);
                            assertThat(database.queryByPrimaryKey(1L, Entry.class)).isNull();
                            save(routing, database, 3L);
                            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
                        });
                        assertThat(TransactionSynchronizationManager.getResource(routing)).isSameAs(report);
                        assertThat(DataSourceContextHolder.getDataSourceKey()).isEqualTo("report");
                    });
                    assertThat(TransactionSynchronizationManager.getResource(routing)).isSameAs(report);
                });
                assertThat(TransactionSynchronizationManager.getResource(routing)).isSameAs(outer);
                assertThat(database.queryByPrimaryKey(1L, Entry.class)).isNotNull();
            });
            assertThat(DataSourceContextHolder.getDataSourceKey()).isEqualTo(DataSourceContextHolder.DEFAULT_KEY);
            assertThat(TransactionSynchronizationManager.getResourceMap()).isEmpty();
            assertThat(database.queryAll(Entry.class)).extracting(Entry::getId).containsExactly(1L);
            service.routeToReport(() -> assertThat(database.queryAll(Entry.class))
                    .extracting(Entry::getId).containsExactly(2L));
        }
    }

    /**
     * 主库经报表库再次切回主库，内层提交后让最外层回滚。
     * 两次主库访问应使用独立连接，最终只留下内层主库和报表库各自提交的记录。
     *
     * @param druid 为真使用 Druid，否则使用 HikariCP
     * @param required 为真时切回主库同时声明默认事务，否则仅使用切库注解
     */
    @ParameterizedTest
    @CsvSource({"true, false", "false, false", "true, true", "false, true"})
    void commitsInnerMainIndependentlyOfSuspendedMain(boolean druid, boolean required) {
        try (var context = start(druid)) {
            var routing = context.getBean(DynamicDataSource.class);
            var service = context.getBean(RouteService.class);
            var database = context.getBean(IDBAccess.class);
            createTables(routing);

            service.inMainTransaction(() -> {
                save(routing, database, 1L);
                var outer = (ConnectionHolder) TransactionSynchronizationManager.getResource(routing);
                var outerStatus = TransactionAspectSupport.currentTransactionStatus();
                service.routeToReport(() -> {
                    save(routing, database, 2L);
                    var report = TransactionSynchronizationManager.getResource(routing);
                    Runnable inner = () -> {
                        /*
                         * 最外层主库连接仍在挂起，新主库事务看不到它尚未提交的第 1 行。
                         */
                        var holder = (ConnectionHolder) TransactionSynchronizationManager.getResource(routing);
                        assertThat(holder.getConnection()).isNotSameAs(outer.getConnection());
                        assertThat(TransactionAspectSupport.currentTransactionStatus())
                                .isNotSameAs(outerStatus);
                        assertThat(TransactionAspectSupport.currentTransactionStatus().isNewTransaction()).isTrue();
                        assertThat(database.queryByPrimaryKey(1L, Entry.class)).isNull();
                        save(routing, database, 3L);
                    };
                    if (required) {
                        service.requiredMain(inner);
                    } else {
                        service.routeToMain(inner);
                    }
                    assertThat(TransactionSynchronizationManager.getResource(routing)).isSameAs(report);
                    assertThat(DataSourceContextHolder.getDataSourceKey()).isEqualTo("report");
                });
                /*
                 * 两个内层事务均已提交，只回滚恢复后的最外层主库事务。
                 */
                assertThat(TransactionSynchronizationManager.getResource(routing)).isSameAs(outer);
                assertThat(TransactionAspectSupport.currentTransactionStatus()).isSameAs(outerStatus);
                outerStatus.setRollbackOnly();
            });
            assertThat(database.queryAll(Entry.class)).extracting(Entry::getId).containsExactly(3L);
            service.routeToReport(() -> assertThat(database.queryAll(Entry.class))
                    .extracting(Entry::getId).containsExactly(2L));
            assertThat(DataSourceContextHolder.getDataSourceKey()).isEqualTo(DataSourceContextHolder.DEFAULT_KEY);
            assertThat(TransactionSynchronizationManager.getResourceMap()).isEmpty();
        }
    }

    /**
     * 跨库修改 REQUIRED 的事务边界后，方法自定义回滚规则和类级事务属性仍然生效。
     *
     * @param druid 为真使用 Druid，否则使用 HikariCP
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void preservesRequiredTransactionAttributesAcrossPools(boolean druid) {
        try (var context = start(druid)) {
            var routing = context.getBean(DynamicDataSource.class);
            var service = context.getBean(RouteService.class);
            var report = context.getBean(ReportService.class);
            var database = context.getBean(IDBAccess.class);
            createTables(routing);
            service.inMainTransaction(() -> {
                /*
                 * 两种异常的回滚规则均与 Spring 默认值相反，避免丢失注解属性后测试仍通过。
                 */
                var checked = new IOException("报表写入失败");
                assertThatThrownBy(() -> report.write(() -> {
                    save(routing, database, 1L);
                    throw checked;
                })).isSameAs(checked);
                var unchecked = new IllegalArgumentException("保留报表记录");
                assertThatThrownBy(() -> report.write(() -> {
                    save(routing, database, 2L);
                    throw unchecked;
                })).isSameAs(unchecked);

                /*
                 * 通过 Spring 绑定的事务元数据检查只读和隔离级别，超时由连接持有者记录。
                 * 独立读取应仅看到第二次写入已提交的数据。
                 */
                report.read(() -> {
                    assertThat(TransactionSynchronizationManager.isCurrentTransactionReadOnly()).isTrue();
                    assertThat(TransactionSynchronizationManager.getCurrentTransactionIsolationLevel())
                            .isEqualTo(Connection.TRANSACTION_SERIALIZABLE);
                    var holder = (ConnectionHolder) TransactionSynchronizationManager.getResource(routing);
                    assertThat(holder.getTimeToLiveInSeconds()).isBetween(1, 45);
                    assertThat(database.queryAll(Entry.class)).extracting(Entry::getId).containsExactly(2L);
                });
                assertThat(TransactionSynchronizationManager.isCurrentTransactionReadOnly()).isFalse();
                save(routing, database, 3L);
            });
            assertThat(database.queryAll(Entry.class)).extracting(Entry::getId).containsExactly(3L);
        }
    }

    /**
     * 禁用 Spring 同步回调后仍有真实的 JDBC 事务，切库判断应跟随其绑定连接。
     * 使用编程式事务，确认外层无需来自声明式事务代理。
     *
     * @param druid 为真使用 Druid，否则使用 HikariCP
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void switchesWithJdbcTransactionEvenWithoutSynchronization(boolean druid) {
        try (var context = start(druid)) {
            var routing = context.getBean(DynamicDataSource.class);
            var service = context.getBean(RouteService.class);
            var database = context.getBean(IDBAccess.class);
            var manager = context.getBean(DataSourceTransactionManager.class);
            createTables(routing);
            manager.setTransactionSynchronization(AbstractPlatformTransactionManager.SYNCHRONIZATION_NEVER);
            new TransactionTemplate(manager).executeWithoutResult(status -> {
                assertThat(TransactionSynchronizationManager.isSynchronizationActive()).isFalse();
                save(routing, database, 1L);
                service.routeToReport(() -> save(routing, database, 2L));
                status.setRollbackOnly();
            });
            assertThat(TransactionSynchronizationManager.getResourceMap()).isEmpty();
            assertThat(database.queryAll(Entry.class)).isEmpty();
            service.routeToReport(() -> assertThat(database.queryAll(Entry.class))
                    .extracting(Entry::getId).containsExactly(2L));
        }
    }

    /**
     * 另一事务管理器挂起外层同步回调时，路由数据源仍保留原来的主库连接。
     * 验证切库根据当前绑定的 JDBC 事务判断，结束后两个管理器的连接各自恢复。
     *
     * @param druid 为真使用 Druid，否则使用 HikariCP
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void keepsRouteWhileAnotherManagerOwnsSynchronization(boolean druid) {
        try (var context = start(druid)) {
            var routing = context.getBean(DynamicDataSource.class);
            var service = context.getBean(RouteService.class);
            var database = context.getBean(IDBAccess.class);
            createTables(routing);

            /*
             * 第二个管理器直接绑定物理池，不接管路由数据源的连接。
             * 主库回滚后，自动开启的报表事务仍应保留已提交的数据。
             */
            var pool = routing.getResolvedDefaultDataSource();
            var other = new TransactionTemplate(new DataSourceTransactionManager(pool));
            service.inMainTransaction(() -> {
                var main = TransactionSynchronizationManager.getResource(routing);
                save(routing, database, 1L);
                other.executeWithoutResult(status -> {
                    var independent = TransactionSynchronizationManager.getResource(pool);
                    assertThat(independent).isNotNull().isNotSameAs(main);
                    service.routeToReport(() -> save(routing, database, 2L));
                    assertThat(TransactionSynchronizationManager.getResource(pool)).isSameAs(independent);
                    assertThat(TransactionSynchronizationManager.getResource(routing)).isSameAs(main);
                });
                TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            });
            assertThat(TransactionSynchronizationManager.getResourceMap()).isEmpty();
            assertThat(database.queryAll(Entry.class)).isEmpty();
            service.routeToReport(() -> assertThat(database.queryAll(Entry.class))
                    .extracting(Entry::getId).containsExactly(2L));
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
        try (var context = start(druid)) {
            var routing = context.getBean(DynamicDataSource.class);
            var report = routing.getResolvedDataSources().get("report");
            var service = context.getBean(RouteService.class);
            var executor = context.getBean(DsExecutor.class);
            var database = context.getBean(IDBAccess.class);
            createTables(routing);

            service.report(() -> {
                save(routing, database, 1L);
                assertThatThrownBy(() -> service.inNewMainTransaction(() -> {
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
                service.inNewMainTransaction(() -> save(routing, database, 4L));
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
            service.inMainTransaction(() -> {
                var main = TransactionSynchronizationManager.getResource(routing);
                assertThatThrownBy(() -> service.routeToReport(() -> save(routing, database, 6L)))
                        .isInstanceOf(CannotCreateTransactionException.class);
                /*
                 * 声明式 REQUIRED 由原事务通知创建，目标库连接失败时同样必须恢复主库事务。
                 */
                assertThatThrownBy(() -> service.report(() -> save(routing, database, 7L)))
                        .isInstanceOf(CannotCreateTransactionException.class);
                assertThat(TransactionSynchronizationManager.getResource(routing)).isSameAs(main);
                assertThat(DataSourceContextHolder.getDataSourceKey()).isEqualTo(DataSourceContextHolder.DEFAULT_KEY);
                assertThat(database.queryByPrimaryKey(4L, Entry.class)).isNotNull();
            });
            assertThat(TransactionSynchronizationManager.hasResource(routing)).isFalse();
            assertThat(DataSourceContextHolder.getDataSourceKey()).isEqualTo(DataSourceContextHolder.DEFAULT_KEY);
            assertThat(database.queryAll(Entry.class)).extracting(Entry::getId).containsExactly(4L);
        }
    }

    /**
     * 在当前事务内通过 ORM 写入，验证 ORM 使用 Spring 绑定的连接且可读到未提交数据。
     *
     * @param routing 容器中的首选数据源，关闭动态路由时为主库
     * @param database 当前应用的 ORM
     * @param id 本次写入的主键
     */
    void save(javax.sql.DataSource routing, IDBAccess database, long id) {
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
