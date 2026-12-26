# AppApplication 启动类

应用只选一个 Starter。`dubbo3-spring-boot-starter`、`jpa-spring-boot-starter`、`sca-spring-boot-starter` 分别集成 DNS、JPA、SCA，均含 `ej-spring-boot-starter` 通用模块。

无主库用 `ej-spring-nd-boot-starter` 和 `io.github.lbkones.base.starter.Easy4JStarterNd`，省去 `ej-datasource` 并排除 Spring JDBC 和 H2 驱动。缺少 Spring JDBC 时不装配 Flyway、ORM、MyBatis-Plus 会话工厂和数据库日志。补依赖后复查依赖树。

Easy4j 3.0.0 使用 Java 17、Spring Boot 4.2.0 和 Jackson 3。使用同一次构建的 Starter 与 BOM。移除 Commons Lang 3.18.0 覆盖，沿用初始化器 Boot 父 POM 的 3.21.0。迁移见 [Boot 4 指南](boot4.md)。

`@Easy4JStarter` 默认按名称排除 Redis、响应式 Redis、Redis 仓库自动配置。`@Easy4JStarterNd` 排除四项 JDBC 自动配置（Boot 4 包 `org.springframework.boot.jdbc.autoconfigure`）。`exclude` 追加排除项，`excludeName` 替换完整默认列表。

生成的 Cloud 工程用同版 `ej-bom-springboot` 管理 Cloud 2026.0.0 和 Alibaba 2025.1.0.0。接入 Seata 时，SCA 显式加 `ej-spring-cloud-seata`，Dubbo 3 加 `ej-seata-dubbo3`。两者均传递 `ej-seata-boot`，为 Seata 2.5.0 登记 Boot 4 配置类型，无需设置 `seata.config.type`。

两端设 `easy4j.seata-enable=true` 并连接 TC。AT 模式另设 `seata.enable-auto-data-source-proxy=true`，各业务库预建回滚表。Cloud 默认用 `UNDO_LOG`，小写表名需设 `seata.client.undo.log-table=undo_log`。见[双服务 AT 验证](../../../../docs/boot42/seata-at/README.md)。

已有工程升级 Starter 后，用 `mvn dependency:tree "-Dincludes=org.apache.commons:commons-lang3,org.bouncycastle:bcprov-jdk18on,com.google.protobuf:protobuf-java"` 核对应用最终版本。本仓示例使用 BC 1.87，Dubbo 3.3.1 另引入 Protobuf 3.25.5。应用已管理更高修复版本时保留其版本。

## 最小入口

将 `AppApplication.java` 放在根包 `com.example.orders`。引入 Easy4j、Servlet MVC、ORM、数据源和 JDBC 驱动，配置数据源并迁移表。[订单增删改查](application.md)另需 `ej-idempotent`、`ej-log`、校验器、OpenAPI 3、Lombok、MapStruct 和 `ej-mapstruct`。限流按下表接入 Sentinel。

```java
package com.example.orders;

import io.github.lbkones.base.starter.Easy4JStarter;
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

- `ej-base` 的 `@Easy4JStarter` 组合 Boot 配置、自动装配、组件扫描、Easy4j 启动导入、`@EnableSpringUtil` 和 `@EnableScheduling`。无需再加 `@SpringBootApplication`。使用 Redis 时核对接入模块。
- `serverName`、`serverPort` 分别提供 `spring.application.name`、`server.port` 的低优先级值，注解默认值为 `easy4j-service` 和 `8080`。`serviceDesc`、`author` 提供服务说明和作者。数据库连接及凭据使用外部配置。`enableH2` 默认关闭，启用前核对 H2 模块和驱动。
- `scanBasePackageClasses` 或 `scanBasePackages` 扩展扫描范围时须包含应用根包。`proxyBeanMethods` 控制配置类方法代理。
- 订单示例的 [OrderOrmConfig](database.md#优先接入-spring-mapper) 使用 `@Configuration(proxyBeanMethods = false)` 和 `@OrmMapperScan(basePackageClasses = PurchaseOrderMapper.class)` 注册持久层代理。也可将扫描注解移到启动类，同一批 Mapper 只扫描一次。

## 排查启动失败

Easy4j 3.0.0 的 `ej-base` 通过 `META-INF/spring.factories` 注册 `Easy4jFailureAnalyzer`，无需添加配置或 Bean。启动失败时查看 Spring Boot 的 `APPLICATION FAILED TO START`，按 `Description` 定位原因，再按 `Action` 修复。

| 失败位置 | 报告中的线索 |
| --- | --- |
| 引导配置及属性绑定 | 端口、Redis 模式、连接简写、必填项和别名。布尔值、整数、时长及枚举转换失败时提供格式建议，来源带位置时显示配置文件名和行号 |
| Nacos | 区分缺少配置地址与缺少 Data ID。Dubbo 严格加载还提示连接与授权、文档分组和格式问题 |
| 数据源 | 区分未配置主库、未识别 JDBC 协议和 Druid 方言不兼容 |
| ORM Mapper | 定位扫描包、同名 Bean、实体类型及方法绑定问题，检查 `@OrmQuery` 返回类型和 `@OrmParam` 参数名 |

模块扩展时可在启动校验处抛出 `io.github.lbkones.base.diagnostics.StartupFailure.InvalidArgument` 或 `StartupFailure.InvalidState`，参数依次为可公开的原因、修复建议和可选的原始异常。说明中只放配置键或类名，避免拼接参数值、连接串、SQL 和下层异常消息。普通业务异常和无关的 Spring 绑定错误继续交给已有分析器。原始异常链仍供调试，分享调试日志前须检查敏感内容。

## 可选启动注解

| 启动注解 | 所属模块 | 生效范围 |
| --- | --- | --- |
| `@EnableCodeGen` | `ej-mybatisplus` | 注册 `/e4j/cg/*` 代码生成 Servlet。仅在需要生成器的受控开发环境开启，普通 ORM Mapper 无需此注解。 |
| `@EnableEasy4jEncryption` | `ej-encryption` | [Servlet 接口加解密与脱敏](encryption.md)。`easy4j.encryption.enabled=true` 后默认仅脱敏，整体加解密还需 `disabled-api-enc=false` 和匹配的密钥。 |
| `@EnableEasy4jSentinelResource` | `ej-sentinel` | 在缺少 Spring Cloud Alibaba Sentinel 自动配置时提供 `@SentinelResource` 切面。每个接口的 `value` 使用接口最终名称，与流控规则的资源名一致。 |
| `@EnableEasy4jOpenFeign` | `ej-spring-cloud-openfeign` | 启用 Feign 客户端扫描并导入降级工厂注册器，核对客户端包及降级依赖。 |
| `@EnableEasy4jDiscoveryClient` | `ej-spring-cloud-registry-nacos` | 启用 Spring Cloud 服务发现，注册中心地址、命名空间等沿用环境配置。 |
| `@EnableEasy4jOperateLog` | `ej-log` | 导入业务操作日志切面配置，需要 `easy4j.operate-log-enable=true`。方法级 `@RequestLog` 由请求日志拦截器处理。 |

用启动类 `main` 或可执行 JAR 启动。Easy4j 优先读取 Boot 识别的主类注解，测试另有入口时调用 `AppApplication.main(args)`，避免漏读默认值。

确认服务名、端口、数据源、Mapper、业务 Service 及 Web 拦截器均按预期加载，再按[接口验证步骤](application.md#验证)检查读写和异常响应。启用数据库幂等定时清理时，确认应用已通过 `ej-lock` 或其他实现提供 `DbLock`。[关闭自动建表](configuration.md#关闭自动建表和后台轮询)时，订单示例只需准备订单表和客户表。数据库幂等和两类日志会跳过，使用 Redis 幂等的应用仍需准备可用的 Redis 存储。
