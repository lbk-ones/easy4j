package easy4j.infra.base.properties;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * MyBatis-Plus 的租户配置，与 ORM 模块的插件覆盖项分别绑定。
 */
@Data
public class MybatisProperties {



    /**
     * 是否开启多租户模式
     */
    private boolean multiTenantEnabled = false;

    /**
     * 多租户的字段名称
     */
    private String tenantIdFieldName = "tenant_id";

    /**
     * 单租户的时候，默认租户ID的值
     */
    private Long defaultTenantId = 1L;

    private List<String> tenantIgnoreTables = new ArrayList<>();

}
