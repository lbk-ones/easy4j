package easy4j.infra.base.properties;

import lombok.Data;

/**
 * 内嵌控制台的访问配置。
 */
@Data
public class ConsoleProperties {
    private boolean enabled = false;
    private String username;
    private String password;
    private int maxPageSize = 200;
}
