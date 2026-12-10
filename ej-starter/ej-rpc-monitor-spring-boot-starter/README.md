# 独立 RPC 监控 Starter

在 Spring Boot Servlet 应用中加入 Starter 和所用数据库的 JDBC 驱动。

```xml
<dependency>
    <groupId>io.github.lbk-ones</groupId>
    <artifactId>ej-rpc-monitor-spring-boot-starter</artifactId>
    <version>${easy4j.version}</version>
</dependency>
```

使用 Easy4j BOM 时可省略依赖版本。用一个 Spring Boot 应用启动监控服务。

```java
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class RpcMonitorApplication {
    public static void main(String[] args) {
        SpringApplication.run(RpcMonitorApplication.class, args);
    }
}
```

如果应用只配置独立查询数据源，可通过以下配置关闭 Spring Boot 主数据源的自动装配。需要复用应用主数据源时保留主数据源配置并省略查询 URL。

```yaml
spring:
  autoconfigure:
    exclude: org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration

easy4j:
  console:
    username: monitor
    password: ${RPC_MONITOR_WEB_PASSWORD}
  rpc-monitor:
    query:
      enabled: true
      environment: production
      datasource:
        type: jdbc
        url: jdbc:postgresql://db-host:5432/rpc_monitor
        username: rpc_reader
        password: ${RPC_MONITOR_READ_PASSWORD}
```

启动后访问 `/e4j/rpc-monitor/`。页面和接口共用 HTTP Basic 认证，凭据来自 `easy4j.console`。查询账号只需对写入端创建的 `rpc_monitor_instance` 和 `rpc_monitor_window` 具备 SELECT 权限。采集与写入由部署在业务应用中的 `ej-rpc` 提供。
