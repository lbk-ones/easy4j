# 独立 RPC 监控 Starter

Spring Boot Servlet 应用引入以下依赖和 JDBC 驱动，用 `@SpringBootApplication` 启动。Easy4j BOM 已管理版本时可省略 `version`。

```xml
<dependency>
    <groupId>io.github.lbk-ones</groupId>
    <artifactId>ej-rpc-monitor-spring-boot-starter</artifactId>
    <version>${easy4j.version}</version>
</dependency>
```

下例使用独立查询库。复用主库时保留主库自动装配，省略查询 URL。

```yaml
spring:
  autoconfigure:
    exclude: org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration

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
        url: "jdbc:postgresql://db-host:5432/rpc_monitor@rpc_reader:${RPC_MONITOR_READ_PASSWORD}"
```

访问 `/e4j/rpc-monitor/`，页面和 API 共用 `easy4j.console` 的 HTTP Basic 凭据。业务端 `ej-rpc` 采集并写入数据，查询账号只需 `rpc_monitor_instance` 和 `rpc_monitor_window` 的 SELECT 权限。
