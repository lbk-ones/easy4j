# dubbo3-spring-boot-starter

在[标准 Starter](../ej-spring-boot-starter/README.md)的 Servlet 功能基础上集成 Dubbo 3、Nacos 注册与配置、Sentinel 和 Jaeger。链路上报默认关闭，设置 `opentracing.jaeger.enabled=true` 后启用，采集地址见[连接说明](../../docs/connections.md)。仅需服务治理时可单用 [ej-dnspom](../../ej-modules/ej-dns/README.md)。

## 1. 引入依赖

两端使用 Java 17、同一版共享契约和实际 JDBC 驱动。示例由 Boot BOM 管理内存 H2 版本，重启丢失数据。

```xml
<dependency>
    <groupId>io.github.lbk-ones</groupId>
    <artifactId>dubbo3-spring-boot-starter</artifactId>
    <version>3.0.0</version>
</dependency>
<dependency>
    <groupId>com.h2database</groupId>
    <artifactId>h2</artifactId>
    <scope>runtime</scope>
</dependency>
```

Starter 只在测试时依赖 H2，应用需显式声明。

## 2. 准备两个进程

[双进程测试源码](src/test/java/io/github/lbkones/dubbo3starter/dns)中，两端各自只扫描自己的实现包。

| 位置 | 入口和作用 |
| --- | --- |
| [共享接口](src/test/java/io/github/lbkones/dubbo3starter/dns/EchoService.java) | 两端使用同一全限定名、方法签名、参数和返回模型。将接口放入共享契约包 |
| [提供端启动类](src/test/java/io/github/lbkones/dubbo3starter/dns/provider/ProviderApplication.java) | 在应用根包组合 `@Easy4JStarter` 和 `@EnableDubbo`，扫描本包及子包。测试里的就绪文件和标准输入只用于进程协调 |
| [提供端实现](src/test/java/io/github/lbkones/dubbo3starter/dns/provider/EchoProvider.java) | `@DubboService(version = "1.0.0")` 导出接口。启动时注入 `probe.message`，订阅变更后从环境重读 |
| [消费端](src/test/java/io/github/lbkones/dubbo3starter/dns/consumer/ConsumerApplication.java) | 在 Spring Bean 上用 `@DubboReference(version = "1.0.0", retries = 0, timeout = 3000)` 注入代理。超时单位为毫秒，通过 Nacos 发现提供者 |

启动注解来自 `io.github.lbkones.base.starter`、`org.apache.dubbo.config.spring.context.annotation`，服务注解来自 `org.apache.dubbo.config.annotation`。应用直接调用 `SpringApplication.run`。

## 3. 配置注册发现和配置中心

先在测试 Nacos 的 `public` 命名空间、`DNS_DEMO` 分组发布两份文件。

| Data ID | 内容 | 用途 |
| --- | --- | --- |
| `provider.properties` | `probe.message=initial` | 应用值 |
| `common.yaml` | `probe.message: shared` | 公共回退值 |

开放 Nacos 8848 和 gRPC 9848，映射后保持端口差 1000。启用认证时用 `127.0.0.1:8848@${NACOS_USERNAME}:${NACOS_PASSWORD}`。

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

消费端只做发现。`server.port` 是 HTTP 端口，`dubbo.protocol.port=-1` 自动选 RPC 端口，两端须能互通。关闭建表和迁移仅用于隔离演示库。

## 4. 调用、热更新和限流

1. 提供端在 `DNS_DEMO` 上线后启动消费端，`echoService.echo()` 应返回 `initial`。
2. `@Value` 只读初值。热更新用 `@EventListener` 监听 `NacosConfigChangedEvent` 或 `ConfigCenterFactory.get(environment).subscribe(...)` 订阅单键。检查 [Data ID、分组和覆盖顺序](../../ej-modules/ej-dns/README.md#启用-nacos-配置中心)。
3. `EasyResult` 失败或 `EasyException` 对应 `RpcException.isBiz()`。网络和超时异常由 Dubbo 处理，非幂等写入显式设置重试策略。
4. Sentinel 由 Dubbo SPI 加载。消费端为 `io.github.lbkones.dubbo3starter.dns.EchoService:echo()` 配置零 QPS，检查 `BlockException.isBlockException`，恢复规则后再调用。应用配置不会自动转成规则。
5. 停止提供端，确认实例注销。服务发现异常时核对接口版本、分组、命名空间、网络和扫描包。

## 可选的 Seata 分布式事务

两端显式引入 `io.github.lbk-ones:ej-seata-dubbo3`，设 `easy4j.seata-enable=true`。见 [TC 连接、AT 与 TCC](../../ej-modules/ej-dns/ej-seata-dubbo3/README.md)。

## 双进程验证

在仓库根目录指定本机独立、免认证的测试 Nacos。省略地址将跳过测试。

```text
mvn -pl :dubbo3-spring-boot-starter -am test "-Dtest=DnsIntegrationTest" "-Ddns.nacos=127.0.0.1:18848" "-Dsurefire.failIfNoSpecifiedTests=false"
```

[DnsIntegrationTest](src/test/java/io/github/lbkones/dubbo3starter/dns/DnsIntegrationTest.java) 使用随机分组和内存 H2，验证上下线、业务错误、限流恢复及同一 Dubbo 引用的配置变化。

| 操作 | `echo()` 预期值 |
| --- | --- |
| 启动并首次调用 | `initial` |
| 修改应用 properties | `changed` |
| 删除应用 properties | `shared` |
| 修改公共 YAML | `公共配置更新` |
| 重新发布应用 properties | `updated` |

提供端从 `bootstrap.yaml` 读取 Nacos 入口，由远端 `common.yaml` 设置 `easy4j.disabled.db.autoddl=true`。消费端从本地 properties 读取。核对两端 [H2 系统表与 SQL](../../ej-modules/ej-dns/README.md#关闭系统表初始化)，结束后删除测试文件。日志见 `target/dns-provider.log`。

### Spring Boot 新旧进程互通

以下为切换 Jackson 3 之前的历史验证。Easy4j 3.0.0 不承诺跨版本互通，请同步升级两端。

测试另用 `@EnableEasy4jRpc`、`@RpcService`、`@RpcProxy` 验证独立的 Easy4j RPC。仅用 Dubbo 无需这些注解。两端核对 Boot 版本、中文标记、大整数 ID 和异常后配置更新，覆盖 Kryo、Jackson 二进制与 HTTP。

用 Java 17、PowerShell 7 在仓库根目录运行。下列命令仅向旧源码副本复制测试夹具。两代应用独立解析依赖，提供端使用独立 JVM。只向 `dns.provider.classpath` 传入可信构建的纯文本类路径。

```powershell
$nacos = '127.0.0.1:18848'
$work = New-Item -ItemType Directory "target/wire-$([guid]::NewGuid())"
$module = 'ej-starter/dubbo3-spring-boot-starter'
git archive -o "$work/source.zip" 08ee487b pom.xml ej-modules ej-starter .agents docs/ai/application-agents.md
if ($LASTEXITCODE) { throw '导出旧版源码失败' }
[IO.Compression.ZipFile]::ExtractToDirectory("$work/source.zip", "$work/old")
Copy-Item -LiteralPath "$module/src/test/java/io/github/lbkones/dubbo3starter/dns" -Destination "$work/old/$module/src/test/java/easy4j" -Recurse -Force
$options = @('-B', '-ntp', '-am', '-pl', ':dubbo3-spring-boot-starter', 'test',
    '-Dtest=DnsIntegrationTest', '-Dsurefire.failIfNoSpecifiedTests=false', "-Ddns.nacos=$nacos")
$report = "$module/target/surefire-reports/TEST-io.github.lbkones.dubbo3starter.dns.DnsIntegrationTest.xml"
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
