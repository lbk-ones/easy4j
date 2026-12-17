# AppApplication 启动类

本仓 `dubbo3-spring-boot-starter`、`jpa-spring-boot-starter` 和 `sca-spring-boot-starter` 已包含 `ej-spring-boot-starter` 的通用功能模块，各自保留 DNS、JPA 和 SCA 依赖。应用只选一个 Starter，按功能配置开关，Dubbo 3 接入 Seata 时仍要手动增加 `ej-seata-dubbo3`。无主库的服务用 `ej-spring-nd-boot-starter` 和 `easy4j.infra.base.starter.Easy4JStarterNd`。这个 Starter 省略 `ej-datasource` 并排除 Spring JDBC 与 H2 驱动。缺少 Spring JDBC 时不装配 Flyway、ORM、MyBatis-Plus 会话工厂和数据库日志。额外添加依赖后检查实际依赖树。

本分支 Easy4j 2.1.7 使用 Java 17 和 Spring Boot 4.2.0。构件需从同一分支构建，避免混入 Boot 3 的同版本构件。初始化器使用 Spring Boot 4.2.0 父 POM 管理的 Commons Lang 3.21.0。迁移已有工程时移除模板中 3.18.0 的覆盖。

`@Easy4JStarter` 默认按名称排除三项 Redis 自动配置。`@Easy4JStarterNd` 默认按名称排除四项 JDBC 自动配置，支持类路径中没有 JDBC 模块的应用。使用 `exclude` 追加排除项，设置 `excludeName` 会替换完整的默认名称列表。Boot 4 的 JDBC 自动配置位于 `org.springframework.boot.jdbc.autoconfigure`。

使用 Cloud 模块的生成工程会导入同版本的 `ej-bom-springboot`，统一管理 Cloud 2026.0.0 和 Alibaba 2025.1.0.0。SCA Starter 不再传递 `ej-spring-cloud-seata`。依赖该模块的应用必须显式声明依赖。该模块和 `ej-seata-dubbo3` 均传递引入 `ej-seata-boot`，为 Seata 2.5.0 登记 Boot 4 的配置类型。无需额外指定 `seata.config.type`。两端设置 `easy4j.seata-enable=true` 并配置可达的 TC，AT 模式还需设置 `seata.enable-auto-data-source-proxy=true` 并在各业务库预建回滚表。Cloud 默认表名为 `UNDO_LOG`，小写表名请显式设置 `seata.client.undo.log-table=undo_log`。参见[双服务 AT 验证](../../../../docs/boot42/seata-at/README.md)。

已有工程升级 Starter 后，用 `mvn dependency:tree "-Dincludes=org.apache.commons:commons-lang3,org.bouncycastle:bcprov-jdk18on,com.google.protobuf:protobuf-java"` 核对应用最终版本。本仓示例使用 BC 1.87，Dubbo 3.3.1 另引入 Protobuf 3.25.5。应用已管理更高修复版本时保留其版本。

## 最小入口

将 `AppApplication.java` 放在应用根包。下面的入口与[订单增删改查](application.md)共用 `com.example.orders`。启动前引入目标版本的 Easy4j 应用依赖、Servlet MVC、ORM、数据源及 JDBC 驱动，配置应用数据源并执行表迁移。完整订单示例还需要 `ej-idempotent`、`ej-log`、校验器、OpenAPI 3、Lombok、MapStruct 和 `ej-mapstruct`。启用限流时按下表接入 Sentinel。

```java
package com.example.orders;

import easy4j.infra.base.starter.Easy4JStarter;
import org.springframework.boot.SpringApplication;

/**
 * 启动订单应用，从当前根包扫描控制器、业务服务和数据库配置。
 * 数据源和后台组件由 Spring 容器管理，关闭上下文时统一释放。
 */
@Easy4JStarter(serverName = "order-service", serverPort = 8080)
public class AppApplication {
    /**
     * 使用当前应用配置启动 Spring Boot，并保留命令行覆盖参数。
     *
     * @param args 启动参数，例如 --server.port=8081
     */
    public static void main(String[] args) {
        SpringApplication.run(AppApplication.class, args);
    }
}
```

- `@Easy4JStarter` 来自 `ej-base`，组合 Spring Boot 配置、自动装配、组件扫描、Easy4j 启动导入、`@EnableSpringUtil` 和 `@EnableScheduling`。无需重复添加 `@SpringBootApplication`。自动配置声明排除 Spring Boot 默认的 Redis、响应式 Redis 和 Redis 仓库配置，使用 Redis 时核对项目的实际接入模块。
- `serverName`、`serverPort` 分别提供 `spring.application.name`、`server.port` 的低优先级值，注解默认值为 `easy4j-service` 和 `8080`。`serviceDesc`、`author` 提供服务说明和作者。数据库连接及凭据使用外部配置。`enableH2` 默认关闭，启用前核对 H2 模块和驱动。
- 根包以外的组件可用 `scanBasePackageClasses` 或 `scanBasePackages` 指定范围，显式指定时包含应用自身根包。排除自动配置用 `exclude` 或 `excludeName`。`proxyBeanMethods` 控制配置类方法代理。
- 订单示例的 [OrderOrmConfig](database.md#优先接入-spring-mapper) 使用 `@Configuration(proxyBeanMethods = false)` 和 `@OrmMapperScan(basePackageClasses = PurchaseOrderMapper.class)` 注册持久层代理。也可将扫描注解移到启动类，同一批 Mapper 只扫描一次。

## 可选启动注解

按应用依赖和部署需求选用以下注解。

| 启动注解 | 所属模块 | 生效范围 |
| --- | --- | --- |
| `@EnableCodeGen` | `ej-mybatisplus` | 注册 `/e4j/cg/*` 代码生成 Servlet。仅在需要生成器的受控开发环境开启，普通 ORM Mapper 无需此注解。 |
| `@EnableEasy4jEncryption` | `ej-encryption` | [Servlet 接口加解密与脱敏](encryption.md)。`easy4j.encryption.enabled=true` 后默认仅脱敏，整体加解密还需 `disabled-api-enc=false` 和匹配的密钥。 |
| `@EnableEasy4jSentinelResource` | `ej-sentinel` | 在缺少 Spring Cloud Alibaba Sentinel 自动配置时提供 `@SentinelResource` 切面。每个接口的 `value` 使用接口最终名称，与流控规则的资源名一致。 |
| `@EnableEasy4jOpenFeign` | `ej-spring-cloud-openfeign` | 启用 Feign 客户端扫描并导入降级工厂注册器，核对客户端包及降级依赖。 |
| `@EnableEasy4jDiscoveryClient` | `ej-spring-cloud-registry-nacos` | 启用 Spring Cloud 服务发现，注册中心地址、命名空间等沿用环境配置。 |
| `@EnableEasy4jOperateLog` | `ej-log` | 导入业务操作日志切面配置，需要 `easy4j.operate-log-enable=true`。方法级 `@RequestLog` 由请求日志拦截器处理。 |

使用启动类的 `main` 或打包后的可执行 JAR 启动。Easy4j 优先从 Spring Boot 识别的主类读取启动注解。若测试程序另有 `main`，可直接调用 `AppApplication.main(args)`，避免主类被识别为测试程序而漏掉注解默认值。

确认服务名、端口、数据源、Mapper、业务 Service 及 Web 拦截器均按预期加载，再按[接口验证步骤](application.md#验证)检查读写和异常响应。启用数据库幂等定时清理时，确认应用已通过 `ej-lock` 或其他实现提供 `DbLock`。[关闭自动建表](configuration.md#关闭自动建表和后台轮询)时，订单示例只需准备订单表和客户表。数据库幂等和两类日志会跳过，使用 Redis 幂等的应用仍需准备可用的 Redis 存储。
