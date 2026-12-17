package easy4j.module.jpa;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.BootstrapServiceRegistryBuilder;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.cfg.JdbcSettings;
import org.hibernate.dialect.H2Dialect;
import org.hibernate.jpa.boot.spi.IntegratorProvider;
import org.hibernate.mapping.Column;
import org.junit.jupiter.api.Test;

import java.util.HashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 验证 Hibernate 创建会话工厂时调用 Easy4j 集成器。仅检查映射元数据，
 * 不连接数据库，测试结束后关闭会话工厂和注册表。
 */
class CommentIntegratorTest {

    /**
     * 复现 IdClass 复合主键没有单一标识属性的场景，确认两个主键列和普通列都保留注释。
     */
    @Test
    void appliesCommentsDuringHibernateBootstrap() {
        var settings = new HashMap<String, Object>();
        new HibernateConfig().customize(settings);
        var provider = (IntegratorProvider) settings.get("hibernate.integrator_provider");
        var bootstrap = new BootstrapServiceRegistryBuilder();
        provider.getIntegrators().forEach(bootstrap::applyIntegrator);

        /*
         * 显式指定方言并关闭 JDBC 元数据探测，使用真实的 Hibernate 启动回调验证集成器签名。
         */
        try (var registry = new StandardServiceRegistryBuilder(bootstrap.build())
                .applySetting(JdbcSettings.DIALECT, H2Dialect.class.getName())
                .applySetting(JdbcSettings.ALLOW_METADATA_ON_BOOT, false)
                .build()) {
            var metadata = new MetadataSources(registry).addAnnotatedClass(OrderLine.class).buildMetadata();
            try (var ignored = metadata.buildSessionFactory()) {
                var table = metadata.getEntityBinding(OrderLine.class.getName()).getTable();
                assertEquals("订单明细", table.getComment());
                assertEquals("订单号", table.getColumn(new Column("orderId")).getComment());
                assertEquals("行号", table.getColumn(new Column("lineNo")).getComment());
                assertEquals("数量", table.getColumn(new Column("quantity")).getComment());
            }
        }
    }

    /**
     * 订单明细的复合主键，字段名和类型与实体中的标识属性一致。
     *
     * @param orderId 订单号
     * @param lineNo 订单内的行号
     */
    record OrderLineId(long orderId, int lineNo) {
    }

    /**
     * 仅用于验证表注释、复合主键注释和普通列注释的映射。
     */
    @Entity
    @IdClass(OrderLineId.class)
    @Comment("订单明细")
    static class OrderLine {
        @Id
        @Comment("订单号")
        long orderId;

        @Id
        @Comment("行号")
        int lineNo;

        @Comment("数量")
        int quantity;
    }
}
