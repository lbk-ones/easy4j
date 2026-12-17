<h1 align="center">Easy4j</h1>

<p align="center"><strong>内置代码生成、租户权限和运维控制台的 Spring Boot 4 开发框架</strong></p>

<p align="center">
  <a href="pom.xml">源码 2.1.7</a> · Java 17 · Spring Boot 4.2.0 ·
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

用 JDK 17 和 Maven 就能[启动双租户订单示例](#快速开始)。用同一账号登录两家公司的工作台，在云杉科技能查到两条订单，在星河零售会收到无权访问的提示。你可以在控制台核对角色、调试接口、追查请求，再用同一份 JAR 观察缓存和 RPC 调用。

![云杉科技的成员管理全页，展示组织、岗位、所属角色和可执行操作](img/readme/members.png)

## 快速开始

| 环境 | 最低要求与用途 |
| --- | --- |
| JDK | 17，需包含 `javac`。仓库使用 UTF-8，控制台示例已在 JDK 17 和 21 下构建 |
| Maven | 编译和打包插件要求 3.6.3 及以上，实测 3.9.9。运行 `mvn -v` 确认 Maven 实际使用的 JDK |
| 本机 | 浏览器、空闲的 `9091` 端口。首次构建需要下载 Maven 依赖 |
| 中间件 | 首个示例仅使用进程内 H2。无需外部数据库、Redis、Nacos、Docker 或 Node.js，前端已随 JAR 打包 |

本文对应 `master` 分支及其 [Spring Boot 依赖版本](ej-modules/ej-bom/pom.xml)。使用 Spring Boot 2 的存量应用请参考 [2.x 分支](https://github.com/lbk-ones/easy4j/tree/springboot2-github)的接入方式。

### 1. 构建并启动

已有源码时从仓库根目录执行最后两条命令。`-Pconsole-example` 将示例加入 Maven 构建，`-am` 同时编译依赖的框架模块。

```bash
git clone https://github.com/lbk-ones/easy4j.git
cd easy4j
mvn -Pconsole-example -pl :ej-console-example -am -DskipTests package
java -jar ej-texample/ej-console-example/target/ej-console-example.jar --spring.profiles.active=sauth-demo
```

> 请保留 `sauth-demo`。它会创建 H2 表、两个租户和演示账号，只监听本机，重启后重置。省略这个参数会进入默认的 `rpc` 配置，需要外部数据库和 Redis。使用 `Ctrl+C` 停止服务。

### 2. 打开控制台

| 入口 | 账号 | 密码 | 用途 |
| --- | --- | --- | --- |
| [运维工作台](http://127.0.0.1:9091/e4j/console/index.html) | `example` | `example-password` | 浏览器弹出的 HTTP Basic 登录框 |
| [身份与访问管理 → 接入调试](http://127.0.0.1:9091/e4j/console/tools/sauth/index.html#api) | `lin`（林晓雨） | `Easy4j-demo-2026` | 在页面内登录业务账号，验证当前租户的权限 |

进入[身份与访问管理](http://127.0.0.1:9091/e4j/console/tools/sauth/index.html)，选中「云杉科技 · 1001」。看到 **8 名成员、4 个角色、6 项资源权限**，说明建表、数据初始化和管理界面都已就绪。

<details>
<summary>查看完整运维工作台，了解各模块的入口</summary>

工作台读取当前应用的模块和配置。灰色卡片会显示未启用的原因。需要实时数据的 Redis、任务调度和 RPC 示例见[开发与运维实景](#开发与运维实景)。

![Easy4j 运维工作台全页，包含运维管理与开发工具](img/readme/home.png)

</details>

## 验证订单权限

[示例控制器](ej-texample/ej-console-example/src/main/java/example/console/SauthDemo.java)用 `@HasPermission("order:read")` 保护 `GET /example/sauth/orders`。登录后由服务端按当前租户计算权限。

1. 打开[接入调试](http://127.0.0.1:9091/e4j/console/tools/sauth/index.html#api)，选择「密码登录」和「林晓雨 · lin」，输入上表中的业务密码，点击「发送请求」。
2. 选择「权限检查」，应用选「订单工作台」，权限选「查询订单」，再次发送请求。
3. 在右上角切换到「星河零售 · 1002」。页面会清空凭据，重新登录同一账号，再做一次权限检查。

| 云杉科技 · 1001 | 星河零售 · 1002 |
| --- | --- |
| 租户管理员，`data` 为 `true` | 只读访客，`data` 为 `false` |
| [![云杉科技的权限检查返回 true](img/readme/access-1001.png)](img/readme/access-1001.png) | [![星河零售的权限检查返回 false](img/readme/access-1002.png)](img/readme/access-1002.png) |

**再用业务接口验证。** 在另一个 PowerShell 窗口运行下面的脚本。它分别登录两个租户，查询订单，退出登录，再用原令牌重试。脚本不会输出登录令牌。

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

| 请求 | 预期结果 |
| --- | --- |
| 在 1001 查询订单 | 返回 `SO-2026-001`、`SO-2026-002` |
| 在 1002 查询订单 | 返回 `A00051`，当前成员无查询权限 |
| 退出后重用任一令牌 | 返回 `A00035`，用户未登录或会话已过期 |

### 不重新登录，验证角色变更

1. 在「接入调试」重新登录租户 1001，发送一次「查询订单」权限检查，保留这个标签页。
2. 在另一个标签页打开[成员管理](http://127.0.0.1:9091/e4j/console/tools/sauth/index.html)，找到林晓雨，点击「分配角色」。取消「租户管理员」，只选「只读访客」并保存。
3. 回到第一个标签页再次发送请求，`data` 变为 `false`。此时使用同一令牌访问订单接口会返回 `A00051`。
4. 在「安全与审计 → 操作审计」核对操作人 `example`、动作「分配角色」和操作对象 `lin`。将角色恢复为「租户管理员」，原会话即可重新查询订单。

| 变更成员角色 | 查看变更记录 |
| --- | --- |
| [![林晓雨仅保留只读访客角色](img/readme/revoke-order.png)](img/readme/revoke-order.png) | [![操作审计记录控制台账号为 lin 分配角色](img/readme/role-audit.png)](img/readme/role-audit.png) |

[业务接入 API](ej-modules/ej-sauth/API.md) · [双进程 RPC 鉴权](ej-texample/ej-console-example/README.md#双进程验证-ej-rpc-鉴权)

<details>
<summary>查看角色授权和组织任职的完整界面</summary>

「订单运营」角色拥有查询和编辑订单两项权限。打开「配置权限」可按资源组调整授权。

![订单运营角色的权限配置对话框与角色列表](img/readme/permissions.png)

在「接入调试 → 组织与任职」查看当前租户下的工号、职位、机构和部门。

![接入调试的组织与任职请求和返回数据](img/readme/profile.png)

</details>

## 接入自己的应用

本分支基于 Spring Boot 4.2.0 和 Java 17，仍沿用 Easy4j 2.1.7 的源码版本号。以下示例使用从本分支构建的 Starter，勿与同版本的 Boot 3 构件混用。升级范围及隔离构建方法见[改造方案](SPRING_BOOT_4_MIGRATION.md)。示例通过启动注解启用 H2，无需额外的数据库配置文件。

### 引入 Starter

在 Easy4j 仓库根目录执行 `mvn -pl :ej-spring-boot-starter -am -DskipTests "-Dmaven.repo.local=target/phase2-repo" install`。在业务项目的 `pom.xml` 中添加以下依赖，构建时通过 `-Dmaven.repo.local` 指定同一仓库的绝对路径。

```xml
<dependency>
    <groupId>io.github.lbk-ones</groupId>
    <artifactId>ej-spring-boot-starter</artifactId>
    <version>2.1.7</version>
</dependency>
```

### 写一个可访问的接口

新建 `src/main/java/demo/OrdersApplication.java`。`@Easy4JStarter` 已包含 Spring Boot 自动配置和组件扫描。已有启动类时在该类上替换启动注解，先核对原有的扫描范围和排除项。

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

配置了 `spring-boot-maven-plugin` 的应用可以运行 `mvn spring-boot:run`，也可以在 IDE 中启动 `main`。访问 [GET /hello](http://127.0.0.1:9090/hello) 应返回 `{"service":"orders"}`。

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
        <version>2.1.7</version>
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

在业务项目根目录执行以下命令。

```bash
mvn -DskipTests package
java -jar target/orders-1.0.0.jar --server.address=127.0.0.1
```

</details>

## 连接配置

从内存库切换到业务库时，去掉启动注解的 `enableH2 = true`，准备好数据库和对应 JDBC 驱动，在 `application.yml` 中配置地址。单独使用数据库只需要第一项。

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

| 连接场景 | 写法 |
| --- | --- |
| 账号和密码 | `地址@用户名:密码`，凭据放在路径和查询参数之后 |
| 只有密码 | `地址@密码`。若密码可能含冒号，使用 `地址@:密码` |
| 显式空密码 | `"jdbc:h2:mem:orders@sa:"`，YAML 中保留引号 |
| 多节点共享凭据 | `easy4j.nacos-url=n1:8848,n2:8848@nacos:${NACOS_PASSWORD}` |

[连接简写指南](docs/connections.md)覆盖动态数据源、Redis 集群与哨兵、Nacos、MinIO、Elasticsearch、XXL-JOB、RPC 等入口，列出了原有分项配置的优先级。配置中心、注册中心等可选能力需引入相应模块。[配置项索引](var.md) · [统一配置源码](ej-modules/ej-base/src/main/java/easy4j/infra/base/properties/EjSysProperties.java)

> 示例账号仅用于本机体验。业务应用默认关闭控制台，启用后使用独立的 HTTP Basic 凭据。请限制管理页面和代码生成器的访问范围，通过环境变量或密钥配置源提供凭据，避免记录完整连接串。

## 开发与运维实景

下面的截图均来自仓库示例的实际运行页面。点击并排的截图可查看原图。先用 `sauth-demo` 完成开发和接口验证，再用同一份 JAR 启动监控演示。

### 从表结构到代码预览

打开[代码生成器](http://127.0.0.1:9091/e4j/cg/index.html)，用 H2 中的 `SYS_SEC_ROLE` 表试一次。选择 `Controller` 和 `Service.Impl`，表前缀填 `SYS_SEC_ROLE`，去除表格前缀填 `SYS_SEC_`。点击「预览代码」后可逐个检查 `Role.java`、DTO 和服务代码。预览不会写入项目，实际生成前请核对输出目录和覆盖选项。

| 选择表、包名与生成类型 | 预览实体和字段映射 |
| --- | --- |
| [![代码生成器的数据库配置、生成类型和输出路径](img/readme/generator.png)](img/readme/generator.png) | [![角色表对应的 Role.java 源码预览](img/readme/preview.png)](img/readme/preview.png) |

<details>
<summary>查看 Knife4j 接口文档与内网工具集</summary>

在[接口文档](http://127.0.0.1:9091/doc.html)中展开 `identity-controller → login`，查看登录参数和响应结构。当前本地示例的 Knife4j 独立账号为 `easy4j`，密码为 `easy123`。

![Knife4j 展示登录接口的请求示例、请求体和响应模型](img/readme/openapi.png)

将 `GET /sauth/menus` 的响应粘贴到[内网工具集](http://127.0.0.1:9091/e4j/console/tools/intranet-toolkit.html)的 JSON 页，按 `Ctrl+Enter` 检查菜单层级。工具集还提供 SQL 还原、XML 格式化、日志扫描和 PDF 处理。

![内网工具集格式化业务接口返回的三项导航菜单](img/readme/toolkit-json.png)

</details>

### 从请求追到操作人

`sauth-demo` 默认关闭两类数据库日志。停止首个示例，在仓库根目录加上日志开关重新启动。

```bash
java -jar ej-texample/ej-console-example/target/ej-console-example.jar --spring.profiles.active=sauth-demo --easy4j.db-request-log-enable=true --easy4j.operate-log-enable=true
```

另开 PowerShell 窗口，发起两次探活和一次模拟下单。[/example/order](ej-texample/ej-console-example/src/main/java/example/console/ExampleController.java) 特意等待约 3 秒，方便观察幂等记录。它返回模拟结果，不会新增真实订单。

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

进入[日志中心](http://127.0.0.1:9091/e4j/console/index.html#/logs)，在「请求日志」按标签 `example-order` 查找 Trace ID 和耗时，再在「操作日志」按模块 `example`、动作 `create` 核对操作人和响应状态。日志异步写入，暂未出现时稍后重新查询。

| 请求日志 · 路由、参数和耗时 | 操作日志 · 动作、操作人和结果 |
| --- | --- |
| [![请求日志记录 POST example/order 和 HTTP 状态](img/readme/request-log.png)](img/readme/request-log.png) | [![创建示例订单的操作人、请求地址与响应码](img/readme/order-log.png)](img/readme/order-log.png) |

### 让监控页面产生真实流量

继续使用 `ej-console-example.jar`。准备一个独立测试 Redis，推荐使用本机 `16379` 端口。已有 Redis 时可直接跳过 Docker 命令。示例会写入临时键并主动模拟缓存读取错误，请勿连接业务实例。

```bash
docker run --rm -d --name easy4j-readme-redis -p 127.0.0.1:16379:6379 redis:7.4
java -jar ej-texample/ej-console-example/target/ej-console-example.jar --spring.profiles.active=redis-demo,rpc --easy4j.rpc.server.bind-address=127.0.0.1
```

`redis-demo` 提供 H2 和每 2 秒一次的 Redis 采样。`rpc` 补齐演示任务所需的 RPC 端口 `19088`，将注册信息和监控数据写入同一 H2。两项需要一起启用。使用其他 Redis 地址时，在启动命令后追加 `--easy4j.redis-server-url=127.0.0.1:实际端口`。

用 `example` 和 `example-password` 登录 [9089 运维工作台](http://127.0.0.1:9089/e4j/console/index.html)。等待首个 15 秒的 RPC 统计窗口结束，再打开监控。体验结束后按 `Ctrl+C` 停止应用。若使用了上面的容器，运行 `docker stop easy4j-readme-redis`。

> 为了让图上同时出现正常和异常数据，示例会周期性触发 `Wait response in 220/ms timeout` 和 Redis `WRONGTYPE`。前者对应库存 RPC 超时，后者来自专用的缓存测试键。若服务没有启动，请先检查 `9089`、`19088` 是否被占用，以及测试 Redis 是否可达。

#### RPC 调用与超时定位

在 [RPC 监控](http://127.0.0.1:9089/e4j/console/tools/rpc-monitor.html)中进入「调用趋势」，目标服务选 `inventory-demo`，统计口径选「客户端调用」，指标选「平均耗时」。

[演示客户端](ej-texample/ej-console-example/src/main/java/example/console/rpc/DemoTraffic.java)为库存查询设置了 220 毫秒超时。[库存服务](ej-texample/ej-console-example/src/main/java/example/console/rpc/InventoryDemo.java)每 12 次请求中有一次等待 450 毫秒。客户端会记录超时，服务端仍可能完成这次查询。切换统计口径即可对照两端结果。

下图记录了连续 15 分钟的 60 个采样点。1,800 次库存调用中有 150 次超时，客户端成功率为 91.67%，与演示设置吻合。

![库存查询的客户端调用趋势，包含平均耗时、成功率和响应超时分布](img/readme/rpc-latency.png)

<details>
<summary>查看 RPC 监控总览与 任务调度</summary>

监控总览展示服务实例状态、已完成的调用和近 15 分钟服务端 QPS。可从服务列表进入单个服务的趋势页。

![RPC 总览中的实例状态、QPS 和订单、库存、支付服务](img/readme/rpc-overview.png)

在 [任务调度](http://127.0.0.1:9089/e4j/console/index.html#/schedule)找到 `DemoTraffic`。它每 500 毫秒发起一轮订单、库存和支付调用。切换到「触发器定义」可核对固定间隔与 Cron，点击「查看计划」检查后续触发时间。

| 任务定义和执行入口 | 触发器和下次执行时间 |
| --- | --- |
| [![Quartz 任务类、方法、并发策略和手动触发入口](img/readme/quartz-jobs.png)](img/readme/quartz-jobs.png) | [![Quartz 触发器类型、表达式、时区与计划](img/readme/quartz-triggers.png)](img/readme/quartz-triggers.png) |

</details>

#### Redis 命中、回源与熔断恢复

打开 [Redis 监控](http://127.0.0.1:9089/e4j/console/index.html#/redis)，选择「最近 5 分钟」。在「业务缓存」中点开 `console-example:redis-demo:inventory`。[演示任务](ej-texample/ej-console-example/src/main/java/example/console/RedisMonitorDemo.java)每分钟制造一轮读取错误。观察熔断旁路数和探测成功次数，再回到总览核对 Redis 的 PING 延迟，就能区分单个业务缓存异常和实例失联。

| 实例与业务趋势 | 库存缓存的降级与恢复 |
| --- | --- |
| [![Redis 监控总览，展示命中率、回源、吞吐、延迟、内存和键空间](img/readme/redis-overview.png)](img/readme/redis-overview.png) | [![库存缓存的读异常、熔断旁路、探测和回源趋势](img/readme/redis-inventory.png)](img/readme/redis-inventory.png) |

### 验证订单提交与回滚

若要验证订单真正落库以及事务失败时的行为，运行独立的[本地消息表示例](ej-texample/ej-ltl-example/README.md)。它只使用 H2，不依赖消息中间件。

```bash
mvn -Pltl-example -pl :ej-ltl-example -am -DskipTests package
java -jar ej-texample/ej-ltl-example/target/ej-ltl-example.jar
```

[订单服务](ej-texample/ej-ltl-example/src/main/java/example/ltl/ExampleOrderService.java)在同一事务中写入订单和消息。[处理器](ej-texample/ej-ltl-example/src/main/java/example/ltl/OrderProjectionHandler.java)按消息 ID 幂等写入订单投影。示例会检查提交、重复消费和回滚三种结果，成功后打印「订单消息已投递」并自动退出。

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
