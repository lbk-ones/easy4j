<h1 align="center">Easy4j</h1>

<p align="center"><strong>内置代码生成、租户权限和运维控制台的 Spring Boot 4 开发框架</strong></p>

<p align="center">
  <a href="pom.xml">源码 3.0.0</a> · Java 17 · Spring Boot 4.2.0 ·
  <a href="ej-modules/pom.xml">42 个一级模块</a> · <a href="ej-starter/pom.xml">9 个 Starter</a> ·
  <a href="LICENSE">Apache 2.0</a>
</p>

<p align="center">
  <a href="#快速开始">快速开始</a> ·
  <a href=".agents/skills/easy4j/references/boot4.md">Spring Boot 4 升级与回退</a> ·
  <a href="#验证订单权限">验证订单权限</a> ·
  <a href="#接入自己的应用">接入自己的应用</a> ·
  <a href="#连接配置">连接配置</a> ·
  <a href="#开发与运维实景">开发与运维实景</a> ·
  <a href="#模块导航">模块导航</a>
</p>

用同一账号切换租户，验证订单权限、追踪操作日志，再按需接入自己的应用。

## 快速开始

准备 **JDK 17、Maven 3.6.3+** 和空闲端口 `9091`。用 `mvn -v` 确认 JDK。示例内置 H2 和前端，首次构建需下载依赖。Boot 2 应用见 [2.x 分支](https://github.com/lbk-ones/easy4j/tree/springboot2-github)。

### 1. 构建并启动

```bash
git clone https://github.com/lbk-ones/easy4j.git
cd easy4j
mvn -Pconsole-example -pl :ej-console-example -am -DskipTests package
java -jar ej-texample/ej-console-example/target/ej-console-example.jar --spring.profiles.active=sauth-demo
```

> 保留 `sauth-demo`。它仅监听本机，重启会重置两个租户和演示账号。省略后使用 `rpc`，需外部数据库和 Redis。按 `Ctrl+C` 停止。

### 2. 打开控制台

| 入口 | 账号 | 密码 | 用途 |
| --- | --- | --- | --- |
| [运维工作台](http://127.0.0.1:9091/e4j/console/index.html) | `example` | `example-password` | 浏览器弹出的 HTTP Basic 登录框 |
| [身份与访问管理 → 接入调试](http://127.0.0.1:9091/e4j/console/tools/sauth/index.html#api) | `lin`（林晓雨） | `Easy4j-demo-2026` | 在页面内登录业务账号，验证当前租户的权限 |

在「云杉科技 · 1001」应看到 8 名成员、4 个角色和 6 项资源权限。[工作台截图](img/readme/home.png) · [成员管理](img/readme/members.png)

## 验证订单权限

[订单接口](ej-texample/ej-console-example/src/main/java/example/console/SauthDemo.java) `GET /example/sauth/orders` 要求 `order:read`。在「接入调试」用 `lin` 登录，发送「权限检查 → 订单工作台 → 查询订单」。切换租户会清空凭据，请重新登录。

| 租户 | 角色 | 权限检查 | 查询结果 |
| --- | --- | --- | --- |
| 云杉科技 1001 | 租户管理员 | [true](img/readme/access-1001.png) | `SO-2026-001`、`SO-2026-002` |
| 星河零售 1002 | 只读访客 | [false](img/readme/access-1002.png) | `A00051` 无权限 |

<details>
<summary>用 PowerShell 验证登录、查询和注销后拒绝访问</summary>

注销后重用原令牌应返回 `A00035`。

```powershell
$base = 'http://127.0.0.1:9091'
foreach ($tenant in 1001, 1002) {
    $body = @{ username = 'lin'; password = 'Easy4j-demo-2026'; tenantId = $tenant } | ConvertTo-Json
    $login = Invoke-RestMethod "$base/sauth/login" -Method Post -ContentType 'application/json' -Body $body
    if (-not $login.data.token) { throw $login.message }
    $headers = @{ 'X-Access-Token' = $login.data.token }
    Invoke-RestMethod "$base/example/sauth/orders" -Headers $headers | ConvertTo-Json -Depth 4
    Invoke-RestMethod "$base/sauth/logout" -Method Post -Headers $headers | Out-Null
    Invoke-RestMethod "$base/example/sauth/orders" -Headers $headers | ConvertTo-Json -Depth 4
}
```

</details>

### 不重新登录，验证角色变更

在「接入调试」用 `lin` 登录 1001，确认能查询订单。另开标签页，在[成员管理](http://127.0.0.1:9091/e4j/console/tools/sauth/index.html)把林晓雨改为[仅只读访客](img/readme/revoke-order.png)。回到原页用原令牌查询，应立即失去权限。在[操作审计](img/readme/role-audit.png)核对 `example` 给 `lin` 分配角色的记录，再恢复租户管理员权限。

[业务接入 API](ej-modules/ej-sauth/API.md) · [双进程 RPC 鉴权](ej-texample/ej-console-example/README.md#双进程验证-ej-rpc-鉴权)

## 接入自己的应用

使用本分支构建的 Easy4j 3.0.0，仓库与 Boot 3 构件隔离。[迁移记录](SPRING_BOOT_4_MIGRATION.md) · [项目初始化器](ej-modules/ej-initializr/README.md)

### 引入 Starter

在仓库根目录安装 `mvn -pl :ej-spring-boot-starter,:ej-bom-slim -am -DskipTests "-Dmaven.repo.local=target/phase2-repo" install`。业务项目用 `-Dmaven.repo.local` 指向同一仓库的绝对路径。

已有 Boot 4.2.0 项目添加 `io.github.lbk-ones:ej-spring-boot-starter:3.0.0`。从零开始可用下面的 POM。

<details>
<summary>从空目录创建项目时，展开查看完整 pom.xml</summary>

```xml
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <modelVersion>4.0.0</modelVersion>
  <parent>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-parent</artifactId>
    <version>4.2.0</version>
    <relativePath/>
  </parent>
  <groupId>demo</groupId>
  <artifactId>orders</artifactId>
  <version>1.0.0</version>
  <properties>
    <java.version>17</java.version>
  </properties>
  <dependencies>
    <dependency>
        <groupId>io.github.lbk-ones</groupId>
        <artifactId>ej-spring-boot-starter</artifactId>
        <version>3.0.0</version>
    </dependency>
  </dependencies>
  <build>
    <plugins>
      <plugin>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-maven-plugin</artifactId>
      </plugin>
    </plugins>
  </build>
</project>
```

</details>

### 按需精简运行包

初始化器默认先导入 [ej-bom-slim](ej-modules/ej-bom-slim/pom.xml)。手动导入时放在其他 Easy4j BOM 前，并显式添加 JDBC 驱动及所需 Excel 依赖。下面的示例在精简模式下需 `com.h2database:h2`。[兼容说明](.agents/skills/easy4j/references/boot4.md#精简-spring-boot-4-应用的运行依赖)

### 写一个可访问的接口

创建 `src/main/java/demo/OrdersApplication.java`。`@Easy4JStarter` 已含自动配置与组件扫描，替换现有注解前核对扫描范围和排除项。

```java
package demo;

import easy4j.infra.base.starter.Easy4JStarter;
import org.springframework.boot.SpringApplication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 使用内存 H2 启动本地示例，应用退出后数据自动清空。
 */
@Easy4JStarter(serverName = "orders", serverPort = 9090, enableH2 = true)
@RestController
public class OrdersApplication {

    /**
     * 启动示例服务。
     *
     * @param args 可选的 Spring Boot 启动参数
     */
    public static void main(String[] args) {
        SpringApplication.run(OrdersApplication.class, args);
    }

    /**
     * 验证控制器已注册。
     *
     * @return 服务名称
     */
    @GetMapping("/hello")
    public Map<String, String> hello() {
        return Map.of("service", "orders");
    }
}
```

```bash
mvn -DskipTests "-Dmaven.repo.local=/absolute/path/easy4j/target/phase2-repo" package
java -jar target/orders-1.0.0.jar --server.address=127.0.0.1
```

也可直接运行 `main`。访问 [GET /hello](http://127.0.0.1:9090/hello) 应返回 `{"service":"orders"}`。

## 连接配置

切换业务库时移除 `enableH2 = true`，添加驱动，配置 `application.yml`。只用数据库时仅保留 `data-source-url`。

```yaml
easy4j:
  data-source-url: "jdbc:postgresql://db:5432/orders@orders:${DB_PASSWORD}"
  redis-enable: true
  redis-server-url: "cache:6379@:${REDIS_PASSWORD}"
  console:
    enabled: true
    username: "${CONSOLE_USERNAME}"
    password: "${CONSOLE_PASSWORD}"
```

控制台默认关闭。启用时限制管理页和代码生成器访问范围，使用独立 Basic 凭据，避免记录完整连接串。示例账号仅限本机。

[连接简写与覆盖顺序](docs/connections.md) · [配置索引](var.md) · [配置源码](ej-modules/ej-base/src/main/java/easy4j/infra/base/properties/EjSysProperties.java)

## 开发与运维实景

### 从表结构到代码预览

在[代码生成器](http://127.0.0.1:9091/e4j/cg/index.html)勾选 `Controller` 和 `Service.Impl`，表前缀填 `SYS_SEC_ROLE`，去除表格前缀填 `SYS_SEC_`。[预览 Role.java](img/readme/preview.png) 不写文件，生成前请核对目录和覆盖选项。

[接口文档](http://127.0.0.1:9091/doc.html)使用独立演示账号 `easy4j`、密码 `easy123`。可用[内网工具集](http://127.0.0.1:9091/e4j/console/tools/intranet-toolkit.html)检查 `GET /sauth/menus` 返回的 JSON。

### 从请求追到操作人

<details>
<summary>重启示例并模拟下单</summary>

```bash
java -jar ej-texample/ej-console-example/target/ej-console-example.jar --spring.profiles.active=sauth-demo --easy4j.db-request-log-enable=true --easy4j.operate-log-enable=true
```

另开 PowerShell。[/example/order](ej-texample/ej-console-example/src/main/java/example/console/ExampleController.java) 等待约 3 秒，便于观察幂等记录，不写入真实订单。

```powershell
$base = 'http://127.0.0.1:9091'
$body = @{ username = 'lin'; password = 'Easy4j-demo-2026'; tenantId = 1001 } | ConvertTo-Json
$login = Invoke-RestMethod "$base/sauth/login" -Method Post -ContentType 'application/json' -Body $body
if (-not $login.data.token) { throw $login.message }
$headers = @{ 'X-Access-Token' = $login.data.token }
Invoke-RestMethod "$base/example/ping" -Headers $headers
Invoke-RestMethod "$base/example/order" -Method Post -Headers $headers | ConvertTo-Json
Invoke-RestMethod "$base/example/ping" -Headers $headers
Invoke-RestMethod "$base/sauth/logout" -Method Post -Headers $headers | Out-Null
```

</details>

在[日志中心](http://127.0.0.1:9091/e4j/console/index.html#/logs)按 `example-order` 找到[请求耗时和 Trace ID](img/readme/request-log.png)，按 `example / create` 核对[操作人和结果](img/readme/order-log.png)。日志异步写入。

### 让监控页面产生真实流量

只用独立测试 Redis，示例会写临时键并模拟读错误。已有实例可跳过第一条命令，用 `--easy4j.redis-server-url=127.0.0.1:实际端口` 指定地址。

```bash
docker run --rm -d --name easy4j-readme-redis -p 127.0.0.1:16379:6379 redis:7.4
java -jar ej-texample/ej-console-example/target/ej-console-example.jar --spring.profiles.active=redis-demo,rpc --easy4j.rpc.server.bind-address=127.0.0.1
```

同时启用 `redis-demo,rpc`，预留 `9089` 和 `19088`。用工作台账号登录 [9089 控制台](http://127.0.0.1:9089/e4j/console/index.html)，等 15 秒再查统计。结束后按 `Ctrl+C`，用 `docker stop easy4j-readme-redis` 停止自建容器。

| 入口 | 看什么 |
| --- | --- |
| [任务调度](http://127.0.0.1:9089/e4j/console/index.html#/schedule) | `DemoTraffic` 每 500 ms 发起一轮调用 |
| [RPC 监控](http://127.0.0.1:9089/e4j/console/tools/rpc-monitor.html) | `inventory-demo` 每 12 次有一次等待 450 ms，超过客户端 220 ms 超时。对照[调用趋势](img/readme/rpc-latency.png)和服务端结果 |
| [Redis 监控](http://127.0.0.1:9089/e4j/console/index.html#/redis) | `console-example:redis-demo:inventory` 每分钟触发一次 `WRONGTYPE`。对照[熔断、探测](img/readme/redis-inventory.png)与实例 PING |

### 验证订单提交与回滚

[本地消息表示例](ej-texample/ej-ltl-example/README.md)用 H2 检查订单与消息的事务提交、重复消费及回滚，成功后打印「订单消息已投递」并退出。

## 模块导航

### 按应用选择 Starter

| 应用场景 | Maven 构件 |
| --- | --- |
| Spring MVC、数据源、MyBatis-Plus 与常用业务组件 | [ej-spring-boot-starter](ej-starter/ej-spring-boot-starter/README.md) |
| 无数据源的 Spring Boot 服务 | [ej-spring-nd-boot-starter](ej-starter/ej-spring-nd-boot-starter/README.md) |
| Spring Data JPA | [jpa-spring-boot-starter](ej-starter/jpa-spring-boot-starter/pom.xml) |
| Dubbo 3 服务 | [dubbo3-spring-boot-starter](ej-starter/dubbo3-spring-boot-starter/README.md) |
| Spring Cloud Alibaba 服务与网关 | [sca-spring-boot-starter](ej-starter/sca-spring-boot-starter/pom.xml) · [sca-gateway-spring-boot-starter](ej-starter/sca-gateway-spring-boot-starter/pom.xml) |
| Nacos 接口文档聚合 | [knife4j-nacos-aggregation-starter](ej-starter/knife4j-nacos-aggregation-starter/pom.xml) |
| 独立部署 RPC 监控查询与页面 | [ej-rpc-monitor-spring-boot-starter](ej-starter/ej-rpc-monitor-spring-boot-starter/README.md) |
| 独立项目初始化器 | [ej-initializr-spring-boot-starter](ej-starter/ej-initializr-spring-boot-starter/README.md) |

### 按能力查文档

| 需求 | 模块与指南 |
| --- | --- |
| 启动、配置与工具 | [基础环境](ej-modules/ej-base/readme.md) · [通用工具 ej-pure](ej-modules/ej-pure/readme.md) · [Nacos 配置中心](ej-modules/ej-config/README.md) |
| 表结构、查询与迁移 | [JDBC ORM](ej-modules/ej-db-access/readme.md) · [动态 DDL](ej-modules/ej-db-access/src/main/java/easy4j/infra/dbaccess/dll/readme.md) · [Druid 与动态数据源](ej-modules/ej-datasource) · [MyBatis-Plus](ej-modules/ej-mybatisplus) · [JPA](ej-modules/ej-jpa/READNE.md) · [Flyway](ej-modules/ej-flyway) |
| 登录、授权与数据保护 | [Sauth 与租户 RBAC](ej-modules/ej-sauth/README.md) · [管理界面](ej-modules/ej-sauth-admin/README.md) · [Spring Security](ej-modules/ej-security/README.md) · [加解密与脱敏](ej-modules/ej-encryption/README.md) |
| 服务调用与治理 | [Easy4j RPC](ej-modules/ej-rpc/readme.md) · [服务发现](ej-modules/ej-rpc/service-discovery.md) · [DNS（Dubbo 3、Nacos、Sentinel）](ej-modules/ej-dns/README.md) · [Dubbo Starter](ej-starter/dubbo3-spring-boot-starter/README.md) · [Spring Cloud、OpenFeign、Gateway、Sentinel 与 Seata](ej-modules/ej-spring-cloud/readme.md) |
| 一致性与并发 | [本地消息表](ej-modules/ej-ltl-transactional/README.md) · [幂等](ej-modules/ej-idempotent/readme.md) · [分布式锁](ej-modules/ej-lock/readme.md) · [分布式 ID](ej-modules/ej-seed) |
| 缓存、存储与检索 | [Redis 与降级缓存](ej-modules/ej-redis/README.md) · [MinIO](ej-modules/ej-common/src/main/java/easy4j/infra/common/utils/minio/EasyMinio.md) · [Elasticsearch](ej-modules/ej-elasticsearch) |
| 任务与可观测性 | [任务调度与分发](ej-modules/ej-schedule/README.md) · [共享注册中心](ej-modules/ej-registry/README.md) · [XXL-JOB](ej-modules/ej-xxl-job) · [运维工作台](ej-modules/ej-console/README.md) · [RPC 监控](ej-modules/ej-rpc-monitor/README.md) · [Logback 采集、请求和操作日志](ej-modules/ej-log/README.md) · [Jaeger](ej-modules/ej-jaeger) |

## 开发与贡献

- [框架模块](ej-modules) · [Starter](ej-starter) · [可运行示例](ej-texample) · [集成测试](ej-test) · [更新记录](CHANGELOG.md)
- [AI 辅助开发](docs/ai/README.md)介绍如何在应用仓库中接入 [Easy4j Skill](.agents/skills/easy4j/SKILL.md)，按实际依赖版本选择 API。
- 修改代码前请阅读[仓库编码规范](AGENTS.md)。提交信息遵循 Conventional Commits，例如 `docs(readme): 补充控制台示例`。
- 本项目使用 [Apache License 2.0](LICENSE)。
