package io.github.lbkones.mybatisplus;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import io.github.lbkones.datasource.dynamic.DataSource;
import io.github.lbkones.datasource.dynamic.DynamicDataSource;
import io.github.lbkones.dbaccess.annotations.JdbcColumn;
import io.github.lbkones.dbaccess.annotations.JdbcTable;
import io.github.lbkones.dbaccess.dll.op.DynamicDDL;
import io.github.lbkones.pure.spring.SpringUtil;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.Banner;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 通过独立的原生 MyBatis 和 MyBatis-Plus 会话工厂验证同一路由数据源上的本地事务。
 * 每个应用独占 H2 内存库，Spring 负责事务结束时释放会话，测试关闭应用释放连接池。
 */
class MybatisRoutingTransactionTest {

    /**
     * 保留 Easy4j 自动配置的 MyBatis-Plus 工厂，仅为原生 Mapper 单独创建会话工厂。
     * 按模块启动时显式注册主键生成器依赖的 SpringUtil，由容器负责绑定与清理。
     */
    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @MapperScan(annotationClass = Mapper.class)
    @Import({SpringUtil.class, EntryService.class})
    static class TestApplication {

        /**
         * 通过 MyBatis-Spring 绑定原生 Mapper，避免由 MyBatis-Plus 代理两种接口。
         *
         * @param dataSource 应用首选数据源，动态关闭时为主库
         * @return 由线程安全的 Spring 会话模板执行 SQL 的原生代理
         * @throws Exception 会话工厂初始化失败
         */
        @Bean
        NativeMapper nativeMapper(javax.sql.DataSource dataSource) throws Exception {
            var factoryBean = new SqlSessionFactoryBean();
            factoryBean.setDataSource(dataSource);
            var factory = factoryBean.getObject();
            factory.getConfiguration().addMapper(NativeMapper.class);
            return new SqlSessionTemplate(factory).getMapper(NativeMapper.class);
        }
    }

    /**
     * 两个库使用相同表结构，显式主键用于识别每次写入来自哪个框架。
     */
    @Data
    @JdbcTable(name = "mapper_entry")
    @TableName("mapper_entry")
    public static class Entry {
        @JdbcColumn(isPrimaryKey = true)
        @TableId(type = IdType.INPUT)
        private Long id;
    }

    /**
     * 原生注解 SQL 既验证服务层事务，也验证 Mapper 方法自身的路由。
     */
    public interface NativeMapper {

        /**
         * 沿用当前业务调用的路由和事务写入一行。
         *
         * @param id 测试主键
         * @return 插入行数
         */
        @Insert("INSERT INTO mapper_entry (id) VALUES (#{id})")
        int insert(long id);

        /**
         * 从默认库查询最终提交的记录。
         *
         * @return 按升序排列的主键
         */
        @Select("SELECT id FROM mapper_entry ORDER BY id")
        List<Long> ids();

        /**
         * 从报表库查询已提交记录，动态关闭时应从主库查询。
         *
         * @return 按升序排列的主键
         */
        @DataSource("report")
        @Select("SELECT id FROM mapper_entry ORDER BY id")
        List<Long> reportIds();

        /**
         * 模拟误写库名，动态开启时不能执行插入。
         *
         * @return 意外执行时插入的行数
         * @throws IllegalStateException 开启动态路由且目标未注册
         */
        @DataSource("missing")
        @Insert("INSERT INTO mapper_entry (id) VALUES (99)")
        int insertIntoMissingSource();
    }

    /**
     * 通过 MyBatis-Plus 注入的通用方法沿用业务层路由。
     */
    @Mapper
    public interface EntryMapper extends BaseMapper<Entry> {
    }

    /**
     * 用接口上的库名验证继承自 BaseMapper 的方法也能切换数据源。
     */
    @Mapper
    @DataSource("report")
    public interface ReportMapper extends BaseMapper<Entry> {
    }

    /**
     * 同一业务操作交替使用两个 Mapper，切库前后均须正确挂起和恢复两个会话。
     */
    @RequiredArgsConstructor
    static class EntryService {
        private final NativeMapper nativeMapper;
        private final EntryMapper entryMapper;

        /**
         * 在当前路由连续写入两行，奇数主键由原生 Mapper 写入，偶数由 MyBatis-Plus 写入。
         *
         * @param firstId 当前记录对的奇数起始主键
         */
        public void save(long firstId) {
            assertThat(nativeMapper.insert(firstId)).isOne();
            var entry = new Entry();
            entry.setId(firstId + 1);
            assertThat(entryMapper.insert(entry)).isOne();
        }

        /**
         * 使用默认 REQUIRED 传播方式，在报表库写入一对记录。
         *
         * @param firstId 当前记录对的奇数起始主键
         */
        @DataSource("report")
        @Transactional
        public void saveReport(long firstId) {
            save(firstId);
        }

        /**
         * 仅声明库名，跨库进入时应创建独立事务，同库应沿用已有事务。
         *
         * @param operation 在所选库执行的业务，可抛出异常触发回滚
         */
        @DataSource("report")
        public void report(Runnable operation) {
            operation.run();
        }
    }

    /**
     * 启动双库或单库应用，单库环境不提供报表库连接参数。
     *
     * @param dynamic 是否开启动态数据源
     * @return 由当前测试负责关闭的应用
     */
    private ConfigurableApplicationContext start(boolean dynamic) {
        var builder = new SpringApplicationBuilder(TestApplication.class)
                .web(WebApplicationType.NONE).bannerMode(Banner.Mode.OFF)
                .logStartupInfo(false).registerShutdownHook(false);
        if (dynamic) {
            builder.properties("easy4j.dynamic-data-source.datasource.report.url=jdbc:h2:mem:mapperReport@sa:");
        }
        return builder.run("--easy4j.druid-enable=false",
                "--easy4j.data-source-url=jdbc:h2:mem:mapperMain" + dynamic + "@sa:",
                "--easy4j.dynamic-data-source.enabled=" + dynamic);
    }

    /**
     * 在事务外直接为各物理库建表，避免 DDL 隐式提交影响回滚判断。
     *
     * @param pool 当前应用管理的物理连接池
     */
    private void createTable(javax.sql.DataSource pool) {
        try (var table = new DynamicDDL(pool, null, Entry.class)) {
            table.autoDDLByJavaClass(true);
        }
    }

    /**
     * 验证外层回滚不影响另一个库的 REQUIRED 提交，内层回滚包含同库嵌套写入，
     * 并且错误库名在访问 Mapper 前被拒绝，主库事务仍可提交。
     */
    @Test
    void routesAndRestoresBothMapperSessions() {
        try (var context = start(true)) {
            var routing = context.getBean(DynamicDataSource.class);
            createTable(routing.getResolvedDefaultDataSource());
            createTable(routing.getResolvedDataSources().get("report"));
            var transaction = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
            var service = context.getBean(EntryService.class);
            var mapper = context.getBean(NativeMapper.class);
            var reportMapper = context.getBean(ReportMapper.class);

            /*
             * 先让两种会话都持有主库连接，跨库写入成功后仅回滚主库。
             */
            transaction.executeWithoutResult(status -> {
                service.save(1);
                service.saveReport(3);
                status.setRollbackOnly();
            });
            /*
             * 仅声明库名的内层事务失败时，嵌套 REQUIRED 的两行也必须回滚。
             * 两次失败后继续使用原始会话写入，检查恢复路由和事务的顺序。
             */
            transaction.executeWithoutResult(status -> {
                service.save(5);
                /*
                 * 两个主库会话已绑定时，直接调用带注解的 Mapper 只能读到报表库的数据。
                 */
                assertThat(mapper.reportIds()).containsExactly(3L, 4L);
                assertThat(reportMapper.selectList(null)).extracting(Entry::getId)
                        .containsExactlyInAnyOrder(3L, 4L);
                assertThatThrownBy(() -> service.report(() -> {
                    service.save(7);
                    service.saveReport(9);
                    throw new IllegalArgumentException("回滚报表");
                })).isInstanceOf(IllegalArgumentException.class).hasMessage("回滚报表");
                assertThatThrownBy(mapper::insertIntoMissingSource)
                        .isInstanceOf(IllegalStateException.class).hasMessageContaining("missing");
                service.save(11);
            });
            assertThat(mapper.ids()).containsExactly(5L, 6L, 11L, 12L);
            assertThat(mapper.reportIds()).containsExactly(3L, 4L);
            assertThat(reportMapper.selectList(null))
                    .extracting(Entry::getId).containsExactlyInAnyOrder(3L, 4L);
            assertThat(TransactionSynchronizationManager.getResourceMap()).isEmpty();
        }
    }

    /**
     * 关闭动态数据源后沿用同一套命名注解，验证两种 Mapper 都参与主库事务，
     * 外层回滚不能留下任何报表写入，单独提交时主库可查到所有记录。
     */
    @Test
    void usesOnlyMainTransactionWhenRoutingDisabled() {
        try (var context = start(false)) {
            createTable(context.getBean(javax.sql.DataSource.class));
            var transaction = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
            var service = context.getBean(EntryService.class);
            var mapper = context.getBean(NativeMapper.class);

            transaction.executeWithoutResult(status -> {
                service.save(1);
                service.report(() -> service.save(3));
                service.saveReport(5);
                status.setRollbackOnly();
            });
            assertThat(mapper.ids()).isEmpty();
            service.saveReport(7);
            assertThat(mapper.ids()).containsExactly(7L, 8L);
            assertThat(mapper.reportIds()).containsExactly(7L, 8L);
            assertThat(context.getBean(ReportMapper.class).selectList(null))
                    .extracting(Entry::getId).containsExactlyInAnyOrder(7L, 8L);
            assertThat(TransactionSynchronizationManager.getResourceMap()).isEmpty();
        }
    }
}
