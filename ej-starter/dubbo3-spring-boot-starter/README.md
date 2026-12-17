# dubbo3-spring-boot-starter

为 Easy4j Servlet 应用接入 Dubbo 3、Nacos 注册发现、Nacos 应用配置和 Sentinel。Starter 保留 DNS 和 Jaeger，并包含标准应用的功能模块，包括数据源、MyBatis-Plus、Flyway、控制台、加密、Redis、缓存、认证、Quartz 和本地消息事务。使用这些功能时按模块配置开关。已经有业务基础设施、只需要服务治理的项目可以单独使用 [ej-dnspom](../../ej-modules/ej-dns/README.md)。

## 1. 引入依赖

提供端和消费端都使用 Java 17、同一版本的共享接口和以下依赖。Starter 已通过 `ej-dnspom` 引入 DNS 组件。应用只需要选择所用数据库的 JDBC 驱动，按环境提供连接参数。下文用 H2 演示，本地重启后数据会消失。

```xml
<dependency>
    <groupId>io.github.lbk-ones</groupId>
    <artifactId>dubbo3-spring-boot-starter</artifactId>
    <version>2.1.7</version>
</dependency>
<dependency>
    <groupId>com.h2database</groupId>
    <artifactId>h2</artifactId>
    <scope>runtime</scope>
</dependency>
```

这里假设应用已通过 Boot BOM 管理 H2 版本。仓库自带的 H2 是 Starter 的测试依赖，不会随 Starter 传递给应用。

## 2. 准备两个进程

示例直接使用[可运行的测试源码](src/test/java/easy4j/dns)。自己的应用按以下职责组织。

| 位置 | 入口和作用 |
| --- | --- |
| [共享接口](src/test/java/easy4j/dns/EchoService.java) | 两端使用同一全限定名、方法签名、参数和返回模型。将接口放入共享契约包 |
| [提供端启动类](src/test/java/easy4j/dns/provider/ProviderApplication.java) | 在应用根包组合 `@Easy4JStarter` 和 `@EnableDubbo`，扫描本包及子包。测试里的就绪文件和标准输入只用于进程协调 |
| [提供端实现](src/test/java/easy4j/dns/provider/EchoProvider.java) | `@DubboService(version = "1.0.0")` 导出接口。启动时注入 `probe.message`，订阅变更后从环境重读 |
| [消费端](src/test/java/easy4j/dns/consumer/ConsumerApplication.java) | 在 Spring Bean 上用 `@DubboReference(version = "1.0.0", retries = 0, timeout = 3000)` 注入代理。超时单位为毫秒，通过 Nacos 发现提供者 |

两个应用只扫描各自实现包。启动类使用 `easy4j.infra.base.starter.Easy4JStarter`、`org.apache.dubbo.config.spring.context.annotation.EnableDubbo`。服务注解位于 `org.apache.dubbo.config.annotation`。生产应用正常调用 `SpringApplication.run`，不需要测试中的进程等待逻辑。

## 3. 配置注册发现和配置中心

先在测试 Nacos 的 `public` 命名空间、`DNS_DEMO` 分组发布两份文件。

| Data ID | 内容 | 用途 |
| --- | --- | --- |
| `provider.properties` | `probe.message=initial` | 应用值 |
| `common.yaml` | `probe.message: shared` | 公共回退值 |

以下两种配置任选其一。示例使用本机 Nacos 的服务端口 8848，客户端还要能访问 gRPC 端口 9848。使用外部映射时保留 1000 的端口差。启用认证时将地址写成 `127.0.0.1:8848@${NACOS_USERNAME}:${NACOS_PASSWORD}`。

### 提供端 application.properties

```properties
easy4j.server-name=dns-provider
server.port=8081
easy4j.data-source-url=jdbc:h2:mem:provider@sa:
easy4j.disabled.db.autoddl=true
spring.flyway.enabled=false
easy4j.nacos-url=127.0.0.1:8848
easy4j.nacos-group=DNS_DEMO
easy4j.data-ids=provider.properties,common.yaml
easy4j.nacos-config-strict=true
dubbo.application.qos-enable=false
dubbo.protocol.port=-1
```

### 提供端 application.yml

```yaml
easy4j:
  server-name: dns-provider
  data-source-url: "jdbc:h2:mem:provider@sa:"
  disabled:
    db:
      autoddl: true
  nacos-url: "127.0.0.1:8848"
  nacos-group: DNS_DEMO
  data-ids:
    - provider.properties
    - common.yaml
  nacos-config-strict: true
server:
  port: 8081
spring:
  flyway:
    enabled: false
dubbo:
  application:
    qos-enable: false
  protocol:
    port: -1
```

### 消费端 application.properties

```properties
easy4j.server-name=dns-consumer
server.port=8082
easy4j.data-source-url=jdbc:h2:mem:consumer@sa:
easy4j.disabled.db.autoddl=true
spring.flyway.enabled=false
easy4j.nacos-discovery-url=127.0.0.1:8848
easy4j.nacos-discovery-group=DNS_DEMO
dubbo.application.qos-enable=false
dubbo.protocol.port=-1
```

### 消费端 application.yml

```yaml
easy4j:
  server-name: dns-consumer
  data-source-url: "jdbc:h2:mem:consumer@sa:"
  disabled:
    db:
      autoddl: true
  nacos-discovery-url: "127.0.0.1:8848"
  nacos-discovery-group: DNS_DEMO
server:
  port: 8082
spring:
  flyway:
    enabled: false
dubbo:
  application:
    qos-enable: false
  protocol:
    port: -1
```

这里消费端只做服务发现。`server.port` 是 HTTP 端口，`dubbo.protocol.port=-1` 由 Dubbo 选择可用的 RPC 端口。部署时让消费端能访问提供端实际注册的地址和端口。示例中的关闭建表和迁移设置仅用于隔离演示数据源。

## 4. 调用、热更新和限流

1. 先启动提供端，在 Nacos 的 `DNS_DEMO` 中确认 `dns-provider` 上线，再启动消费端。调用 `echoService.echo()` 可得到 `initial`。
2. 删除应用 Data ID，下一次通知后调用返回 `shared`。重新发布 `probe.message=updated` 后返回 `updated`。提供者使用 `@EventListener` 处理 `NacosConfigChangedEvent`，也可以通过 `ConfigCenterFactory.get(environment).subscribe(...)` 订阅单键。普通 `@Value` 只提供初值。分组、配置格式、简写和优先级见 [DNS 配置中心](../../ej-modules/ej-dns/README.md#启用-nacos-配置中心)。
3. 远程 `EasyResult` 契约返回失败或抛出 `EasyException` 时，消费端收到业务类 `RpcException`，可用 `isBiz()` 判断。网络和超时异常继续由 Dubbo 处理。非幂等写入显式设置重试策略。
4. Sentinel 适配器通过 Dubbo SPI 加载。默认方法资源名形如 `easy4j.dns.EchoService:echo()`。测试在消费端给这个资源设置零 QPS，断言 `BlockException.isBlockException` 成立，恢复原规则后再次成功调用。生产环境由业务配置策略维护规则，应用 Data ID 的普通键值不会自动变成 Sentinel 规则。
5. 关闭提供端后确认注册实例消失。若查不到服务，先核对接口版本、分组、命名空间、双方网络和扫描包。若配置更新无效，检查 Data ID、配置分组、同名本地属性和监听回调。

## 可选的 Seata 分布式事务

Starter 默认不引入 Seata。需要分布式事务时，在参与事务的两端手动增加 `io.github.lbk-ones:ej-seata-dubbo3`，配置 `easy4j.seata-enable=true`。直连、Nacos 注册中心简写、AT 代理和 TCC 提交回滚示例见 [Seata 模块](../../ej-modules/ej-dns/ej-seata-dubbo3/README.md)。

## 双进程验证

使用专用的本机测试 Nacos，避免向共享环境发布测试配置。在仓库根目录执行以下命令，端口按本机实例调整。

```text
mvn -pl :dubbo3-spring-boot-starter -am test "-Dtest=DnsIntegrationTest" "-Ddns.nacos=127.0.0.1:18848" "-Dsurefire.failIfNoSpecifiedTests=false"
```

[DnsIntegrationTest](src/test/java/easy4j/dns/DnsIntegrationTest.java) 使用本机免认证实例、随机分组和进程内 H2。提供进程读取 YAML，消费容器读取 properties。独立的 Naming 客户端检查上线和注销。测试用同一个 Dubbo 引用验证下列配置变化，并检查业务错误、限流及恢复。

| 操作 | `echo()` 预期值 |
| --- | --- |
| 启动并首次调用 | `initial` |
| 修改应用 properties | `changed` |
| 删除应用 properties | `shared` |
| 修改公共 YAML | `公共配置更新` |
| 重新发布应用 properties | `updated` |

提供端从 `bootstrap.yaml` 读取 Nacos 入口，仅由远端 `common.yaml` 提供 `easy4j.disabled.db.autoddl=true`。消费端从本地 properties 读取同一开关。测试还会检查两端 H2 的系统表和 SQL 记录。配置优先级见[系统表初始化](../../ej-modules/ej-dns/README.md#关闭系统表初始化)。

结束时删除两份测试文件。未传入本机测试地址时跳过该测试。提供进程日志位于本模块的 `target/dns-provider.log`。

### Spring Boot 新旧进程互通

测试还对同一个接口启用 `@EnableEasy4jRpc`、`@RpcService` 和 `@RpcProxy`，独立于 Dubbo 的服务发现。提供端在回环地址绑定随机 RPC 端口，消费端只启用客户端。Dubbo 和 Easy4j RPC 的 Kryo、Jackson 二进制及 HTTP 调用都需返回提供进程的真实 Spring Boot 版本、中文标记和大于 JavaScript 安全整数范围的原始 ID。各条连接还需在收到远端异常后读到更新后的配置。仅使用 Dubbo 的应用无需添加这些 RPC 注解。

在 Java 17、PowerShell 7 和 Git 仓库根目录运行。准备一个本机免认证的独立 Nacos，并确保其 gRPC 端口的映射保持与服务端口相差 1000。以下命令在旧源码副本中只更新测试夹具。两代应用都通过各自的 Maven reactor 解析依赖，`dns.provider.classpath` 只接受来自自己可信构建的纯文本类路径。提供端在独立 JVM 运行，消费端使用当前一次 Maven 测试进程。

```powershell
$nacos = '127.0.0.1:18848'
$work = New-Item -ItemType Directory "target/wire-$([guid]::NewGuid())"
$module = 'ej-starter/dubbo3-spring-boot-starter'
git archive -o "$work/source.zip" 08ee487b pom.xml ej-modules ej-starter .agents docs/ai/application-agents.md
if ($LASTEXITCODE) { throw '导出旧版源码失败' }
[IO.Compression.ZipFile]::ExtractToDirectory("$work/source.zip", "$work/old")
Copy-Item -LiteralPath "$module/src/test/java/easy4j/dns" -Destination "$work/old/$module/src/test/java/easy4j" -Recurse -Force
$options = @('-B', '-ntp', '-am', '-pl', ':dubbo3-spring-boot-starter', 'test',
    '-Dtest=DnsIntegrationTest', '-Dsurefire.failIfNoSpecifiedTests=false', "-Ddns.nacos=$nacos")
$report = "$module/target/surefire-reports/TEST-easy4j.dns.DnsIntegrationTest.xml"
function Save-DnsClasspath([string]$source, [string]$file) {
    if ($LASTEXITCODE) { throw "构建失败 $source" }
    $suite = ([xml](Get-Content -LiteralPath $source -Raw)).testsuite
    $cp = ($suite.properties.property | Where-Object name -eq 'surefire.test.class.path').value
    if (!$cp -or $suite.skipped -ne '0') { throw "未执行完整的双进程测试 $source" }
    $cp | Set-Content -Encoding utf8NoBOM -LiteralPath $file
}
mvn @options
Save-DnsClasspath $report "$work/new.cp"
mvn -f "$work/old/pom.xml" @options "-Ddns.provider.classpath=$work/new.cp" '-Ddns.provider.boot=4.2.0'
Save-DnsClasspath "$work/old/$report" "$work/old.cp"
mvn @options "-Ddns.provider.classpath=$work/old.cp" '-Ddns.provider.boot=3.5.16'
if ($LASTEXITCODE) { throw '新版消费端与旧版提供端互通失败' }
```

本次使用 Boot 3.5.16、Nacos Client 3.0.3 与 Boot 4.2.0、Nacos Client 3.1.1，两端 Dubbo 均为 3.3.1，服务契约版本均为 1.0.0。更改接口签名、序列化方式或服务契约版本后需要重新核对。
