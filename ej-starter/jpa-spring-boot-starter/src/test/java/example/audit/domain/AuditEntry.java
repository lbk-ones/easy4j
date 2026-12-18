package example.audit.domain;

import easy4j.infra.dbaccess.annotations.JdbcTable;
import easy4j.module.jpa.base.BaseEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/**
 * 供 JPA 扫描和生成器共用的审计实体，使用基类提供的字符串主键。
 */
@Entity
@Table(name = "audit_entry")
@JdbcTable(name = "audit_entry")
public class AuditEntry extends BaseEntity {

    /**
     * 验证生成服务和 DTO 映射都能使用 JPA 允许的受保护构造器。
     */
    protected AuditEntry() {
    }
}
