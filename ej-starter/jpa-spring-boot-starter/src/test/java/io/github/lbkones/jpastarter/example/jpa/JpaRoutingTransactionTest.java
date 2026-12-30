package io.github.lbkones.jpastarter.example.jpa;

import io.github.lbkones.datasource.dynamic.DataSource;
import io.github.lbkones.datasource.dynamic.DynamicDataSource;
import io.github.lbkones.dbaccess.dll.op.DynamicDDL;
import io.github.lbkones.jpastarter.example.jpa.SharedTransactionTest.Application;
import io.github.lbkones.jpastarter.example.jpa.SharedTransactionTest.Entry;
import io.github.lbkones.jpastarter.example.jpa.SharedTransactionTest.EntryService;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * 通过 JPA Starter 自动装配的 Spring Data 仓库验证动态切库和单库部署。
 * 每个场景使用独立的 H2 内存库，测试结束时关闭应用上下文并释放连接池。
 */
class JpaRoutingTransactionTest {

    /**
     * 通过 Spring 代理进入各层业务方法，仓库调用沿用当前线程的 JPA 事务。
     */
    static class RoutedService {

        /**
         * 未声明数据源时从主库开始事务，业务异常传出时回滚。
         *
         * @param operation 主库事务内的业务操作
         */
        @Transactional
        public void main(Runnable operation) {
            operation.run();
        }

        /**
         * 使用默认传播方式访问报表库，同库调用应复用当前持久化上下文。
         *
         * @param operation 报表库事务内的业务操作
         */
        @DataSource("report")
        @Transactional
        public void report(Runnable operation) {
            operation.run();
        }

        /**
         * 仅指定报表库，跨库时由路由通知划定独立事务边界。
         *
         * @param operation 访问报表库的业务操作
         */
        @DataSource("report")
        public void routeOnly(Runnable operation) {
            operation.run();
        }

        /**
         * 访问报表库时不启动事务，用于验证主库实体管理器的挂起和恢复。
         *
         * @param operation 在目标库同步范围内执行的业务
         */
        @DataSource("report")
        @Transactional(propagation = Propagation.SUPPORTS)
        public void supports(Runnable operation) {
            operation.run();
        }

        /**
         * 主库事务不能满足报表库必须加入已有事务的要求。
         *
         * @throws IllegalTransactionStateException 代理在进入业务方法前拒绝跨库调用
         */
        @DataSource("report")
        @Transactional(propagation = Propagation.MANDATORY)
        public void mandatory() {
            fail("不能加入另一个库的 JPA 事务");
        }

        /**
         * 模拟库名拼写错误，启用动态数据源时必须在执行业务前拒绝调用。
         */
        @DataSource("reprot")
        @Transactional
        public void missing() {
            fail("错误的库名不应进入业务方法");
        }
    }

    /**
     * 分别为两个物理库建表，避免 H2 的建表操作影响后续事务提交和回滚。
     *
     * @param source 由应用管理的目标连接池
     */
    private void createTable(javax.sql.DataSource source) {
        try (var ddl = new DynamicDDL(source, null, Entry.class)) {
            ddl.autoDDLByJavaClass(true);
        }
    }

    /**
     * 默认传播跨库后独立提交，同库共享持久化上下文。
     * 仅使用切库注解时，报表库写入失败应独立回滚并恢复原主库事务。
     */
    @Test
    void isolatesJpaTransactionsAndRestoresTheOuterPersistenceContext() {
        try (var context = SpringApplication.run(Application.class,
                "--server.port=0", "--easy4j.server-name=jpa-routing",
                "--easy4j.data-source-url=jdbc:h2:mem:jpa_main@sa:",
                "--easy4j.dynamic-data-source.enabled=true",
                "--easy4j.dynamic-data-source.datasource.report.url=jdbc:h2:mem:jpa_report@sa:",
                "--easy4j.disabled.db.autoddl=true", "--easy4j.flyway-enable=false",
                "--spring.jpa.open-in-view=false", "--logging.level.root=WARN")) {
            var routing = context.getBean(DynamicDataSource.class);
            createTable(routing.getResolvedDefaultDataSource());
            createTable(routing.getResolvedDataSources().get("report"));
            var service = context.getAutowireCapableBeanFactory().createBean(RoutedService.class);
            var writers = context.getBean(EntryService.class);
            var repository = context.getBean(EntryRepository.class);
            var factory = context.getBean(EntityManagerFactory.class);
            assertThat(context.getBean(JpaTransactionManager.class).getDataSource()).isSameAs(routing);

            /*
             * 强制 Hibernate 在切库前发出 SQL，确保外层已经持有主库连接。
             * 报表库允许三种持久层共用新连接写入，其中主键 1 与主库相同。
             * 报表库提交后再回滚主库，通过新事务回读，排除一级缓存干扰。
             */
            assertThatThrownBy(() -> service.main(() -> {
                repository.saveAndFlush(new Entry(1L));
                var main = TransactionSynchronizationManager.getResource(factory);
                assertThat(main).isNotNull();
                service.report(() -> {
                    var report = TransactionSynchronizationManager.getResource(factory);
                    assertThat(report).isNotNull().isNotSameAs(main);
                    assertThat(repository.findById(1L)).isEmpty();
                    service.report(() -> {
                        assertThat(TransactionSynchronizationManager.getResource(factory)).isSameAs(report);
                        writers.write(false);
                    });
                });
                assertThat(TransactionSynchronizationManager.getResource(factory)).isSameAs(main);
                throw new IllegalStateException("回滚主库");
            })).isInstanceOf(IllegalStateException.class).hasMessage("回滚主库");
            assertThat(repository.findAll()).isEmpty();

            /*
             * 在调用仓库之前检查报表事务已建立，避免仓库方法自身的事务掩盖切库失败。
             * 跨库异常和错误标识均不应中断已捕获异常的主库事务。
             */
            service.main(() -> {
                repository.saveAndFlush(new Entry(4L));
                var main = TransactionSynchronizationManager.getResource(factory);
                /*
                 * 已绑定主库连接时直接调用带路由的仓库方法，查询只能看到报表库已提交的记录。
                 */
                assertThat(repository.findAllByOrderByIdAsc()).extracting(Entry::getId)
                        .containsExactly(1L, 2L, 3L);
                assertThat(TransactionSynchronizationManager.getResource(factory)).isSameAs(main);
                assertThatThrownBy(() -> service.routeOnly(() -> {
                    assertThat(TransactionSynchronizationManager.getResource(factory)).isNotNull().isNotSameAs(main);
                    repository.saveAndFlush(new Entry(5L));
                    throw new IllegalStateException("回滚报表库");
                })).isInstanceOf(IllegalStateException.class).hasMessage("回滚报表库");
                assertThatThrownBy(service::missing).isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("reprot");
                assertThatThrownBy(service::mandatory).isInstanceOf(IllegalTransactionStateException.class);
                service.supports(() -> {
                    assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
                    assertThat(TransactionSynchronizationManager.hasResource(factory)).isFalse();
                    assertThat(repository.findById(1L)).isPresent();
                });
                assertThat(TransactionSynchronizationManager.getResource(factory)).isSameAs(main);
                repository.saveAndFlush(new Entry(6L));
            });
            assertThat(repository.findAll()).extracting(Entry::getId).containsExactlyInAnyOrder(4L, 6L);
            service.report(() -> assertThat(repository.findAll()).extracting(Entry::getId)
                    .containsExactlyInAnyOrder(1L, 2L, 3L));
            assertThat(TransactionSynchronizationManager.getResourceMap()).isEmpty();
            verifyRequestPersistenceContext(factory, service, repository);
            assertThat(TransactionSynchronizationManager.getResourceMap()).isEmpty();
        }
    }

    /**
     * 模拟 Web 请求在事务外持有已缓存主库实体的持久化上下文。
     * 切到报表库时不能命中主库缓存，调用返回时应恢复原持有者并保留原对象。
     *
     * @param factory JPA Starter 自动装配的实体管理器工厂
     * @param service 经过路由和事务代理的业务服务
     * @param repository 使用当前线程持久化上下文的仓库
     */
    private void verifyRequestPersistenceContext(EntityManagerFactory factory, RoutedService service,
                                                 EntryRepository repository) {
        try (var entityManager = factory.createEntityManager()) {
            var holder = new EntityManagerHolder(entityManager);
            TransactionSynchronizationManager.bindResource(factory, holder);
            try {
                var cached = entityManager.find(Entry.class, 4L);
                assertThat(cached).isNotNull();
                service.report(() -> {
                    assertThat(repository.findById(4L)).isEmpty();
                    assertThat(repository.findById(1L)).isPresent();
                });
                assertThat(TransactionSynchronizationManager.getResource(factory)).isSameAs(holder);
                assertThat(entityManager.find(Entry.class, 4L)).isSameAs(cached);
            } finally {
                TransactionSynchronizationManager.unbindResource(factory);
            }
        }
    }

    /**
     * 单库部署不配置报表库，保留原业务注解时仍使用主库并服从外层事务。
     */
    @Test
    void ignoresReportRouteAndSharesMainTransactionWhenDisabled() {
        try (var context = SpringApplication.run(Application.class,
                "--server.port=0", "--easy4j.server-name=jpa-single",
                "--easy4j.data-source-url=jdbc:h2:mem:jpa_single@sa:",
                "--easy4j.dynamic-data-source.enabled=false",
                "--easy4j.disabled.db.autoddl=true", "--easy4j.flyway-enable=false",
                "--spring.jpa.open-in-view=false", "--logging.level.root=WARN")) {
            createTable(context.getBean(javax.sql.DataSource.class));
            var service = context.getAutowireCapableBeanFactory().createBean(RoutedService.class);
            var repository = context.getBean(EntryRepository.class);

            /*
             * 两种注解组合都应参加主库回滚，事务外再次调用报表服务时可正常提交。
             */
            assertThatThrownBy(() -> service.main(() -> {
                service.report(() -> repository.saveAndFlush(new Entry(1L)));
                service.routeOnly(() -> repository.saveAndFlush(new Entry(2L)));
                throw new IllegalStateException("回滚单库");
            })).isInstanceOf(IllegalStateException.class).hasMessage("回滚单库");
            assertThat(repository.findAll()).isEmpty();
            service.report(() -> repository.saveAndFlush(new Entry(3L)));
            assertThat(repository.findAll()).extracting(Entry::getId).containsExactly(3L);
            assertThat(repository.findAllByOrderByIdAsc()).extracting(Entry::getId).containsExactly(3L);
        }
    }
}
