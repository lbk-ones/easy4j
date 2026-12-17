# 无数据源 Spring Boot Starter

无主库的 Spring MVC 服务用 `@Easy4JStarterNd` 启动，配置 `easy4j.server-name` 和 `easy4j.server-port`。初始化器「轻量应用」提供空骨架和内存 CRUD。

```xml
<dependency>
    <groupId>io.github.lbk-ones</groupId>
    <artifactId>ej-spring-nd-boot-starter</artifactId>
    <version>3.0.0</version>
</dependency>
```

## 模块与运行条件

- 控制台、文档、加密、缓存、认证和监控按需开启。Redis 需可达。
- 省略 `ej-datasource`，排除 Spring JDBC、Spring Data JDBC、JDBC Starter 及 H2、MySQL、Oracle、SQL Server、PostgreSQL 驱动。保持内置 H2 关闭。
- 缺少 Spring JDBC 时跳过 Flyway、ORM、MyBatis-Plus 会话工厂和数据库日志。依赖数据库的功能请用[标准 Starter](../ej-spring-boot-starter/README.md)。
- 排除仅限当前依赖路径。添加依赖后用 `mvn dependency:tree` 排查 JDBC、驱动与连接池。
