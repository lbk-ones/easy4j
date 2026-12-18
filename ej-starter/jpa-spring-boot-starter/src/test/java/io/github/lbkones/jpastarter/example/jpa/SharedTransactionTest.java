package io.github.lbkones.jpastarter.example.jpa;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import io.github.lbkones.base.starter.Easy4JStarter;
import io.github.lbkones.dbaccess.annotations.JdbcColumn;
import io.github.lbkones.dbaccess.annotations.JdbcTable;
import io.github.lbkones.dbaccess.dll.op.DynamicDDL;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Id;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import org.apache.ibatis.annotations.Mapper;
import org.hibernate.Session;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.boot.SpringApplication;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 从 JPA Starter 的正常入口验证三种持久层共用一个本地事务。
 * 测试仅访问独立 H2 内存库，应用关闭时由容器释放连接池。
 */
class SharedTransactionTest {

    /**
     * 使用 Starter 自带的事务管理器、实体扫描和 Mapper 扫描。
     */
    @Easy4JStarter
    @Import(EntryService.class)
    static class Application {
    }

    /**
     * 三种持久层映射到同一张表，显式分配主键以区分各次写入。
     */
    @Entity
    @Table(name = "shared_entry")
    @JdbcTable(name = "shared_entry")
    @TableName("shared_entry")
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Entry {
        @Id
        @JdbcColumn(isPrimaryKey = true)
        @TableId(type = IdType.INPUT)
        private Long id;
    }

    /**
     * 通过 MyBatis-Plus 的通用写入方法参加当前事务。
     */
    @Mapper
    interface EntryMapper extends BaseMapper<Entry> {
    }

    /**
     * 由 Spring 代理划定事务边界，实体管理器和 SQL 会话由容器管理。
     */
    @RequiredArgsConstructor
    static class EntryService {
        private final IDBAccess database;
        private final DataSource source;
        private final SqlSessionTemplate template;
        private final EntryMapper mapper;

        @PersistenceContext
        private EntityManager entityManager;

        /**
         * 依次通过 JPA、Easy4j ORM 和 MyBatis-Plus 写入三行，检查连接身份及事务内可见性。
         *
         * @param reject 为真时在三次写入完成后抛出异常，触发事务回滚
         * @throws IllegalStateException 模拟业务拒绝本次写入
         */
        @Transactional
        public void write(boolean reject) {
            /*
             * 先强制 Hibernate 发出 SQL，以免仅清空一级缓存也能通过回滚断言。
             */
            entityManager.persist(new Entry(1L));
            entityManager.flush();
            database.save(new Entry(2L), Entry.class);
            assertThat(mapper.insert(new Entry(3L))).isOne();
            entityManager.unwrap(Session.class).doWork(connection -> {
                var borrowed = database.getConnection();
                try {
                    assertThat(borrowed).isSameAs(connection);
                    assertThat(template.getConnection()).isSameAs(connection);
                } finally {
                    DataSourceUtils.releaseConnection(borrowed, source);
                }
            });
            assertThat(database.queryAll(Entry.class)).extracting(Entry::getId)
                    .containsExactlyInAnyOrder(1L, 2L, 3L);
            if (reject) {
                throw new IllegalStateException("拒绝提交");
            }
        }
    }

    /**
     * 先触发异常再复用相同主键提交，事务外读取最终结果并排除一级缓存干扰。
     */
    @Test
    void rollsBackAndCommitsAllThreeWriters() {
        try (var context = SpringApplication.run(Application.class,
                "--server.port=0", "--easy4j.server-name=shared-tx",
                "--easy4j.data-source-url=jdbc:h2:mem:shared_tx@sa:",
                "--easy4j.disabled.db.autoddl=true", "--easy4j.flyway-enable=false",
                "--spring.jpa.open-in-view=false", "--logging.level.root=WARN")) {
            try (var ddl = new DynamicDDL(context.getBean(DataSource.class), null, Entry.class)) {
                ddl.autoDDLByJavaClass(true);
            }
            var service = context.getBean(EntryService.class);
            var database = context.getBean(IDBAccess.class);
            assertThatThrownBy(() -> service.write(true))
                    .isInstanceOf(IllegalStateException.class).hasMessage("拒绝提交");
            assertThat(database.queryAll(Entry.class)).isEmpty();
            service.write(false);
            assertThat(database.queryAll(Entry.class)).extracting(Entry::getId)
                    .containsExactlyInAnyOrder(1L, 2L, 3L);
        }
    }
}
