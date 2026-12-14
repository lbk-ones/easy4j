# 无数据源 Spring Boot Starter

`ej-spring-nd-boot-starter` 适合不连接主库的 Spring MVC 服务。使用 `@Easy4JStarterNd` 启动，配置 `easy4j.server-name` 和 `easy4j.server-port` 即可。初始化器的「轻量应用」提供空骨架和内存 CRUD 两个模板。

```xml
<dependency>
    <groupId>io.github.lbk-ones</groupId>
    <artifactId>ej-spring-nd-boot-starter</artifactId>
    <version>2.1.7</version>
</dependency>
```

## 模块与运行条件

- 与 `ej-spring-boot-starter` 共享功能模块，包括控制台、接口文档、加密、Redis、缓存、认证和监控。按各模块的开关配置，使用 Redis 时还需可连接的 Redis 服务。
- 省略 `ej-datasource`，排除 Spring JDBC、Spring Data JDBC、JDBC Starter 及 H2、MySQL、Oracle、SQL Server 和 PostgreSQL 驱动。`ej-h2` 是框架适配模块，保持内置 H2 开关关闭。
- 缺少 Spring JDBC 时跳过 Flyway、Easy4j ORM、MyBatis-Plus 会话工厂和数据库日志装配。不要开启依赖数据库的存储、迁移和调度功能。需要主库的应用请改用[标准 Starter](../ej-spring-boot-starter/README.md)。
- Maven 排除项只在当前依赖路径生效。额外添加其他依赖后，可用 `mvn dependency:tree` 检查是否重新带入 JDBC、驱动或连接池。
