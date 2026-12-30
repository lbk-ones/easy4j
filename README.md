<h1 align="center">
  <img src="img/easy4j-logo.svg" width="318" alt="Easy4j">
</h1>

<p align="center"><strong>内置代码生成、租户权限和运维控制台的 Spring Boot 4 开发框架</strong></p>

<p align="center">
  <a href="pom.xml">源码 3.0.2</a> · Java 17 · Spring Boot 4.2.0 ·
  <a href="ej-modules/pom.xml">42 个一级模块</a> · <a href="ej-starter/pom.xml">9 个 Starter</a> ·
  <a href="LICENSE">Apache 2.0</a>
</p>

<p align="center">
  <a href="#快速开始">快速开始</a> ·
  <a href="#接入自己的应用">接入应用</a> ·
  <a href="#连接配置">连接配置</a> ·
  <a href="docs/boot42/performance/README.md">压测报告</a> ·
  <a href=".agents/skills/easy4j/references/boot4.md">Boot 4 迁移指南</a> ·
  <a href="#模块导航">模块导航</a>
</p>

## 功能预览

| [运维工作台](ej-modules/ej-console/README.md) | [代码生成](ej-texample/ej-console-example/README.md#从表结构到代码预览) |
| :---: | :---: |
| [![运维工作台汇集日志、调度、缓存和开发工具](img/readme/home.png)](img/readme/home.png) | [![按数据库表选择生成的 Java 类和输出目录](img/readme/generator.png)](img/readme/generator.png) |
| **[租户与权限](ej-texample/ej-console-example/README.md#快速体验租户权限)** | **[RPC 监控](ej-texample/ej-console-example/README.md#同时查看-redis-和-rpc-监控)** |
| [![按租户管理成员、部门和角色](img/readme/members.png)](img/readme/members.png) | [![RPC 示例服务的调用趋势和实例状态](img/readme/rpc-overview.png)](img/readme/rpc-overview.png) |

## 快速开始

准备 **JDK 17、Maven 3.6.3+** 和空闲端口 `9091`。用 `mvn -v` 确认 JDK。示例内置 H2 和前端，首次构建需下载依赖。Boot 2 应用见 [2.x 分支](https://github.com/lbk-ones/easy4j/tree/springboot2-github)。

```bash
git clone https://github.com/lbk-ones/easy4j.git
cd easy4j
mvn -Pconsole-example -pl :ej-console-example -am -DskipTests package
java -jar ej-texample/ej-console-example/target/ej-console-example.jar --spring.profiles.active=sauth-demo
```

> `sauth-demo` 仅监听本机，重启会重置租户和演示账号。省略该参数将启用 `rpc`，需要 MySQL 和 Redis。演示凭据仅限本机测试。

| 入口 | 账号 | 密码 | 用途 |
| --- | --- | --- | --- |
| [运维工作台](http://127.0.0.1:9091/e4j/console/index.html) | `example` | `example-password` | 浏览器弹出的 HTTP Basic 登录框 |
| [身份与访问管理 → 接入调试](http://127.0.0.1:9091/e4j/console/tools/sauth/index.html#api) | `lin`（林晓雨） | `Easy4j-demo-2026` | 在页面内登录业务账号，验证当前租户的权限 |

可在[文件存储管理](ej-modules/ej-console/README.md#文件存储管理)切换目录，在[用户池](ej-modules/ej-sauth-admin/README.md#用户池管理)维护账号。

用 `lin` 登录[应用工作台](http://127.0.0.1:9091/oauth2/login?tenant_id=1001)，在订单和报表之间切换，或[直达订单](http://127.0.0.1:9091/oauth2/login?tenant_id=1001&app=orders)。

用 `lin` 在「接入调试」查询订单。租户 `1001` 可查到两条，切换到 `1002` 重新登录后返回 `A00051`（无权限）。

[控制台示例](ej-texample/ej-console-example/README.md) · [业务 API](ej-modules/ej-sauth/API.md) · [双进程 RPC 鉴权](ej-texample/ej-console-example/README.md#双进程验证-ej-rpc-鉴权) · [订单提交与回滚](ej-texample/ej-ltl-example/README.md)

## 性能实测

标准 API 示例在 **64 并发**下反复查询本机 PostgreSQL 的同一条记录，吞吐量为 **13,671 请求/秒**，P95 为 **18.23 ms**，P99 为 **35.65 ms**。

[查看压测报告](docs/boot42/performance/README.md) · 启动耗时、内存、并发延迟和测试条件

## 接入自己的应用

从 Easy4j 2.x 升级到 3.0.2 涉及 Jackson 3 和 RestClient 等不兼容变更，请重新编译调用方。[项目初始化器](ej-modules/ej-initializr/README.md)

### 引入 Starter

在仓库根目录安装 `mvn -pl :ej-spring-boot-starter -am -DskipTests "-Dmaven.repo.local=target/phase2-repo" install`。业务项目用 `-Dmaven.repo.local` 指向同一仓库的绝对路径。

已有 Boot 4.2.0 项目添加 `io.github.lbk-ones:ej-spring-boot-starter:3.0.2` 和实际使用的 JDBC 驱动。从零开始可用下面的 POM。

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
        <version>3.0.2</version>
    </dependency>
    <dependency>
        <groupId>com.h2database</groupId>
        <artifactId>h2</artifactId>
        <scope>runtime</scope>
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

### 按需添加运行依赖

从 3.0.2 标签之后的源码构建时，应用自行声明 JDBC 驱动和所需的 Excel 依赖。升级已有项目时，删除原先用于排除这些依赖的 BOM 导入，按[迁移说明](.agents/skills/easy4j/references/boot4.md#精简-spring-boot-4-应用的运行依赖)补齐依赖。下面的示例使用上述 POM 中的 H2。

<details>
<summary>运行一个返回服务名的接口</summary>

创建 `src/main/java/demo/OrdersApplication.java`。`@Easy4JStarter` 已含自动配置与组件扫描，替换现有注解前核对扫描范围和排除项。

```java
package demo;

import io.github.lbkones.base.starter.Easy4JStarter;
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

</details>

## 连接配置

切换业务库时移除 `enableH2 = true`，将 POM 中的 H2 换成对应驱动，并配置 `application.yml`。下例使用 `org.postgresql:postgresql`。只用数据库时仅保留 `data-source-url`。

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

[连接简写与覆盖顺序](docs/connections.md) · [配置索引](var.md) · [配置源码](ej-modules/ej-base/src/main/java/io/github/lbkones/base/properties/EjSysProperties.java)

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
| 表结构、查询与迁移 | [JDBC ORM](ej-modules/ej-db-access/readme.md) · [动态 DDL](ej-modules/ej-db-access/src/main/java/io/github/lbkones/dbaccess/dll/readme.md) · [Druid 与动态数据源](ej-modules/ej-datasource) · [MyBatis-Plus](ej-modules/ej-mybatisplus) · [JPA](ej-modules/ej-jpa/README.md) · [Flyway](ej-modules/ej-flyway) |
| 登录、授权与数据保护 | [Sauth 与租户 RBAC](ej-modules/ej-sauth/README.md) · [单点登录](ej-modules/ej-sauth/OAUTH2.md) · [管理界面](ej-modules/ej-sauth-admin/README.md) · [Spring Security](ej-modules/ej-security/README.md) · [加解密与脱敏](ej-modules/ej-encryption/README.md) |
| 服务调用与治理 | [Easy4j RPC](ej-modules/ej-rpc/readme.md) · [服务发现](ej-modules/ej-rpc/service-discovery.md) · [DNS（Dubbo 3、Nacos、Sentinel）](ej-modules/ej-dns/README.md) · [Dubbo Starter](ej-starter/dubbo3-spring-boot-starter/README.md) · [Spring Cloud、OpenFeign、Gateway、Sentinel 与 Seata](ej-modules/ej-spring-cloud/readme.md) |
| 一致性与并发 | [本地消息表](ej-modules/ej-ltl-transactional/README.md) · [幂等](ej-modules/ej-idempotent/readme.md) · [分布式锁](ej-modules/ej-lock/readme.md) · [分布式 ID](ej-modules/ej-seed) |
| 缓存、存储与检索 | [Redis 与降级缓存](ej-modules/ej-redis/README.md) · [文件存储与固定地址](ej-modules/ej-storage/README.md) · [Elasticsearch](ej-modules/ej-elasticsearch) |
| 任务与可观测性 | [任务调度与分发](ej-modules/ej-schedule/README.md) · [共享注册中心](ej-modules/ej-registry/README.md) · [XXL-JOB](ej-modules/ej-xxl-job) · [运维工作台](ej-modules/ej-console/README.md) · [RPC 监控](ej-modules/ej-rpc-monitor/README.md) · [Logback 采集、请求和操作日志](ej-modules/ej-log/README.md) · [Jaeger](ej-modules/ej-jaeger) |

## Java 包名

3.0.2 按 Maven 坐标确定模块根包。去掉 `groupId` 中的短横杠，再拼接去掉开头 `ej-` 和所有短横杠的 `artifactId`，统一使用小写。例如 `io.github.lbk-ones:ej-db-access` 对应 `io.github.lbkones.dbaccess`。模块内保留职责子包。

| 模块 | `io.github.lbkones` 下的包名 |
| --- | --- |
| `ej-sauth`、`ej-sauth-admin`、`ej-rpc-monitor` | `sauth`、`sauthadmin`、`rpcmonitor` |
| `ej-spring-cloud-*` | 以 `sc` 开头，如 `scopenfeign`、`scregistrynacos` |
| `ej-spring-boot-starter`、`ej-spring-nd-boot-starter` | `bootstarter`、`ndbootstarter` |
| 其他 `*-spring-boot-starter` | 保留功能名和 `starter`，如 `scastarter`、`rpcmonitorstarter` |
| `ej-elasticsearch`、`ej-ltl-transactional`、`ej-knife4j-nacos-aggregation` | `es`、`ltltx`、`knife4jnacosagg` |
| `ej-nacos-client-2.X`、`ej-nacos-client-3.X` | `nacosclient2x`、`nacosclient3x` |

升级时同步修改 import、反射类名、扫描路径和 SPI 声明，再全量重新编译。[ej-pure](ej-modules/ej-pure/readme.md) 已移除旧包兼容类。Maven 坐标和 `easy4j.*` 配置键保持不变。

## 开发与贡献

- [框架模块](ej-modules) · [Starter](ej-starter) · [可运行示例](ej-texample) · [集成测试](ej-test) · [更新记录](CHANGELOG.md)
- [AI 辅助开发](docs/ai/README.md)介绍如何在应用仓库中接入 [Easy4j Skill](.agents/skills/easy4j/SKILL.md)，按实际依赖版本选择 API。
- 修改代码前请阅读[仓库编码规范](AGENTS.md)。提交信息遵循 Conventional Commits，例如 `docs(readme): 补充控制台示例`。
- 本项目使用 [Apache License 2.0](LICENSE)。
