package io.github.lbkones.jpastarter.example.audit;

import io.github.lbkones.base.starter.Easy4JStarter;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.dbaccess.annotations.JdbcColumn;
import io.github.lbkones.dbaccess.annotations.JdbcTable;
import io.github.lbkones.dbaccess.dll.op.DynamicDDL;
import io.github.lbkones.jpa.annotations.CopyToNewEntity;
import io.github.lbkones.jpa.annotations.CopyToOldEntity;
import io.github.lbkones.jpa.base.BaseDto;
import io.github.lbkones.jpa.base.BaseEntityNoId;
import io.github.lbkones.jpa.gen.ConfigJpaGen;
import io.github.lbkones.jpa.gen.JpaGen;
import io.github.lbkones.jpastarter.example.audit.domain.AuditEntry;
import io.github.lbkones.pure.bean.ReflectUtil;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.SpringApplication;

import javax.sql.DataSource;
import javax.tools.ToolProvider;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 从 JPA Starter 入口验证两种审计基类和日期转换开关。
 * 每次启动使用独立的 H2 内存库，测试负责关闭实体管理器和应用上下文。
 */
class JpaAuditTimeTest {

    /**
     * 通过应用所在包发现测试实体，不额外覆盖时间映射。
     */
    @Easy4JStarter
    static class Application {
    }

    /**
     * 自行声明数值主键，继承不带主键的审计字段。
     */
    @Entity
    @Table(name = "custom_entry")
    @JdbcTable(name = "custom_entry")
    public static class CustomEntry extends BaseEntityNoId {
        @Id
        @JdbcColumn(isPrimaryKey = true)
        private Long id;
    }

    /**
     * 默认生成选项用字符串表达时间。新增和修改分别使用自己的字段映射。
     */
    static class AuditDto extends BaseDto {
        @CopyToNewEntity(filed = "createTime")
        private String created;

        @CopyToOldEntity(filed = "delTime")
        private String deleted;

        /**
         * 新增时必须显式提供创建时间。
         */
        @Override
        public void toNewEntityValidate() {
            CheckUtils.checkParamNotNull(created, "created");
        }
    }

    /**
     * 从生成器入口编译整套控制器、服务、仓库和 DTO，覆盖旧响应包名与时间类型不匹配。
     *
     * @param asString 是否将时间暴露为字符串
     * @param output 由 JUnit 在测试结束后清理的临时目录
     * @throws Exception 生成或读取临时源码失败
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void compilesGeneratedAuditSources(boolean asString, @TempDir Path output) throws Exception {
        var root = output.resolve("java/io/github/lbkones/jpastarter/example/audit");
        var config = new ConfigJpaGen.Builder().setMainClassPackage("io.github.lbkones.jpastarter.example.audit")
                .setJavaBaseUrl(output.toString()).setGenDtoDateToString(asString).build();
        JpaGen.build(config).gen();
        var type = asString ? "String" : "LocalDateTime";
        assertThat(Files.readString(root.resolve("dto/AuditEntryDto.java")))
                .contains("private " + type + " createTime;");
        /*
         * 与使用方一样启用 Lombok 注解处理，用当前模块解析的实际依赖编译。
         * 只向临时目录写入源码和字节码，不修改项目源文件。
         */
        var arguments = new ArrayList<>(List.of("--release", "17", "-encoding", "UTF-8",
                "-processor", "lombok.launch.AnnotationProcessorHider$AnnotationProcessor",
                "-classpath", System.getProperty("java.class.path"), "-d", output.toString()));
        try (var files = Files.walk(root)) {
            var sources = files.filter(file -> file.toString().endsWith(".java")).map(Path::toString).toList();
            assertThat(sources).hasSize(5);
            arguments.addAll(sources);
        }
        assertThat(ToolProvider.getSystemJavaCompiler().run(null, null, null, arguments.toArray(String[]::new)))
                .isZero();
        /*
         * 重复生成时保留应用开发者已经修改的文件。
         */
        var controller = root.resolve("controller/AuditEntryController.java");
        var customized = Files.readString(controller) + "\n/*\n * 已定制\n */\n";
        Files.writeString(controller, customized);
        JpaGen.build(config).gen();
        assertThat(Files.readString(controller)).isEqualTo(customized);
    }

    /**
     * 检查默认字符串 DTO 以及忽略空字段的增量更新行为。
     */
    @Test
    void convertsGeneratedAuditFields() {
        var defaults = new ConfigJpaGen.Builder().build();
        var generator = JpaGen.build(defaults);
        assertThat(generator.getSimpleName(defaults, LocalDateTime.class)).isEqualTo("String");
        var dto = new AuditDto();
        dto.created = "2024-02-29 23:59:59";
        dto.deleted = "2024-03-01 00:00:00";
        dto.toNewEntityValidate();
        var entry = dto.toNewEntity(AuditEntry.class);
        assertThat(entry.getCreateTime()).isEqualTo(LocalDateTime.of(2024, 2, 29, 23, 59, 59));
        assertThat(entry.getDelTime()).isNull();
        assertThat(dto.toModifyEntity(entry)).isSameAs(entry);
        dto.deleted = null;
        dto.toModifyEntity(entry);
        assertThat(entry.getDelTime()).isEqualTo(LocalDateTime.of(2024, 3, 1, 0, 0));
    }

    /**
     * 提交后清空一级缓存并重新查库，确认三个时间列不会截断为日期或出现时区偏移。
     */
    @Test
    void persistsBothAuditBaseClasses() {
        try (var context = SpringApplication.run(Application.class,
                "--server.port=0", "--easy4j.server-name=jpa-audit",
                "--easy4j.data-source-url=jdbc:h2:mem:jpa_audit@sa:",
                "--easy4j.disabled.db.autoddl=true", "--easy4j.flyway-enable=false",
                "--spring.jpa.open-in-view=false", "--logging.level.root=WARN")) {
            var source = context.getBean(DataSource.class);
            for (var type : new Class<?>[]{AuditEntry.class, CustomEntry.class}) {
                try (var ddl = new DynamicDDL(source, null, type)) {
                    ddl.autoDDLByJavaClass(true);
                }
            }
            var time = LocalDateTime.of(2024, 2, 29, 23, 59, 59);
            var entry = ReflectUtil.newInstance(AuditEntry.class);
            entry.setId("audit");
            entry.setCreateTime(time);
            entry.setLastUpdateTime(time.plusSeconds(1));
            var custom = new CustomEntry();
            custom.id = 7L;
            custom.setDelTime(time.plusMinutes(1));
            /*
             * 独立的实体管理器由本测试持有。写入异常时先回滚，再关闭管理器。
             */
            try (var manager = context.getBean(EntityManagerFactory.class).createEntityManager()) {
                var transaction = manager.getTransaction();
                transaction.begin();
                try {
                    manager.persist(entry);
                    manager.persist(custom);
                    transaction.commit();
                } finally {
                    if (transaction.isActive()) {
                        transaction.rollback();
                    }
                }
                manager.clear();
                var stored = manager.find(AuditEntry.class, entry.getId());
                assertThat(stored.getCreateTime()).isEqualTo(time);
                assertThat(stored.getLastUpdateTime()).isEqualTo(time.plusSeconds(1));
                assertThat(stored.getDelTime()).isNull();
                assertThat(manager.find(CustomEntry.class, 7L).getDelTime()).isEqualTo(time.plusMinutes(1));
            }
        }
    }
}
