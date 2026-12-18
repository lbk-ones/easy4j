# ej-dns

Dubbo 3 导出和引用接口，Nacos 提供服务发现与配置，Sentinel 控制调用流量。配置中心复用 `ej-config-api` 按键订阅，无需 Spring Cloud 或 SCA Starter。

## 选择依赖

| 构件 | 类型 | 用途 |
| --- | --- | --- |
| `ej-dns` | pom | 仓库内聚合和统一管理五个子模块的版本 |
| `ej-dnspom` | pom | 默认引入 Dubbo、Nacos、Sentinel 三个构件 |
| `ej-dubbo3` | jar | Dubbo Boot Starter、服务名默认值、语言、业务异常、可选链路追踪 |
| `ej-nacos-dubbo3` | jar | Nacos 注册配置映射、远端 Data ID 加载和热更新 |
| `ej-sentinel-dubbo3` | pom | Dubbo 3 Sentinel 适配器和 HTTP 传输组件 |
| [`ej-seata-dubbo3`](ej-seata-dubbo3/README.md) | jar | 参与分布式事务时在两端手动引入，设置 `easy4j.seata-enable=true` 后传递 XID。支持直连 TC 与 Nacos 发现 |

原四个构件坐标不变。需要 Web MVC 和数据源时，使用 [dubbo3-spring-boot-starter](../../ej-starter/dubbo3-spring-boot-starter/README.md)。

```xml
<dependency>
    <groupId>io.github.lbk-ones</groupId>
    <artifactId>ej-dnspom</artifactId>
    <version>3.0.0</version>
    <type>pom</type>
</dependency>
```

本仓用 Java 17、Spring Boot 4.2.0、Dubbo 3.3.1、Nacos Client 3.1.1 和测试 Server 3.2.2。已有 Dubbo 应用可单独引入 `ej-nacos-dubbo3`。服务扫描、版本和超时沿用 Dubbo 语法。

## 启用 Nacos 配置中心

先在 Nacos 的 `public` 命名空间、`ORDER_CONFIG` 分组发布应用配置 `orders.properties`。

```properties
orders.banner=orders-v1
orders.timeout=${defaults.timeout}
```

`common.yaml` 保存公共值。

```yaml
orders:
  banner: shared
defaults:
  timeout: 1500
```

本地 `application.properties` 填写命名空间 ID。账号需有目标分组的配置读取与发现权限。免认证实例只填 `127.0.0.1:8848`。

```properties
easy4j.server-name=orders-provider
easy4j.nacos-url=127.0.0.1:8848@${NACOS_USERNAME}:${NACOS_PASSWORD}
easy4j.nacos-namespace=public
easy4j.nacos-config-group=ORDER_CONFIG
easy4j.nacos-discovery-group=ORDER_SERVICES
easy4j.data-ids=orders.properties,common.yaml
easy4j.nacos-config-strict=true
dubbo.application.qos-enable=false
dubbo.protocol.port=-1
```

YAML 的 `data-ids` 支持列表或 `"orders.properties,common.yaml"`。无 Data ID 时不创建应用配置客户端。

- 只用配置中心填 `easy4j.nacos-config-url`，设 `dubbo.registry.address=N/A` 禁止 Dubbo 注册。
- 只用服务发现填 `easy4j.nacos-discovery-url`，省略 Data ID。

## 连接、分组和优先级

| 配置 | 处理方式 |
| --- | --- |
| `easy4j.nacos-url` | 配置和发现共用。支持 `host:8848@user:password`、`host:8848@:password` 和 `n1:8848,n2:8848@user:password` |
| `easy4j.nacos-config-url`、`easy4j.nacos-discovery-url` | 分别覆盖配置和注册地址。各自的简写凭据优先，再补同组 `-username`、`-password`，最后继承公共凭据 |
| `easy4j.nacos-username`、`easy4j.nacos-password` | 公共简写未提供相应字段时生效，密码可以包含后续的冒号和 @ |
| `easy4j.nacos-group`、`easy4j.nacos-namespace` | 公共分组和命名空间，默认 `DEFAULT_GROUP` 和 `public` |
| `easy4j.nacos-config-group`、`easy4j.nacos-config-namespace` | 配置中心独立分组和命名空间，缺省继承公共设置 |
| `easy4j.nacos-discovery-group`、`easy4j.nacos-discovery-namespace` | 服务发现独立分组和命名空间，缺省继承公共设置 |
| `easy4j.data-ids` | 按声明顺序，靠前文件覆盖后面文件。`common.yaml?group=SHARED` 单独指定分组。相同分组和 Data ID 只订阅一次 |
| `easy4j.nacos-config-file-extension` | 默认 `properties`。远端 `.yaml`、`.yml`、`.properties` 按后缀解析，其他名称可指定 `yaml`。Data ID 使用原名，不自动拼接后缀 |
| `easy4j.nacos-config-strict` | 默认 `false`。缺失文件保留监听位置，首次发布可生效。设为 `true` 时初始文件缺失、空白、读取或解析失败会终止启动 |
| `config.app-config-file`、`config.config-file` | 未写 `easy4j.data-ids` 时使用原应用文件和公共文件，应用优先，两者可只填一个。旧 `config.url`、`config.namespace`、`config.group` 优先用于配置客户端 |
| `spring.cloud.nacos.*` | 可沿用公共和 `config`、`discovery` 子项的 `server-addr`、`username`、`password` 及子项的 `namespace`、`group`。对应 Easy4j 键优先，不引入 SCA 依赖 |

连接和订阅清单放本地。优先级为本地显式值、远端值、启动注解默认值。同一远端快照内原生键优先于[连接简写](../../docs/connections.md)。远端同样支持 `easy4j.server-name`、`easy4j.server-port`、`easy4j.data-source-url`、`easy4j.redis-server-url` 和 `easy4j.admin-server-url`。Redis 另开 `easy4j.redis-enable`。

### Dubbo 原生参数

显式设置 `dubbo.registry.address` 或 `dubbo.registries.<id>.address` 后不再追加公共凭据。可按地址指定凭据，禁止记录含密码的地址。

```properties
dubbo.registry.address=nacos://registry:8848@${NACOS_USERNAME}:${NACOS_PASSWORD}
dubbo.config-center.address=nacos://rules:8848@${RULE_USER}:${RULE_PASSWORD}
dubbo.metadata-report.address=nacos://meta:8848@${META_USER}:${META_PASSWORD}
```

当 `@` 前后两段都可以解析为主机和端口时，原生 Dubbo 地址优先保留 `nacos://用户名:密码@主机:端口` 的语义。密码为短数字时，使用 `easy4j.nacos-url` 简写或显式填写 Dubbo 的 `username`、`password` 分项，避免歧义。

`dubbo.config-center` 交给 Dubbo 管理其自身治理配置。应用的业务配置文件由 `easy4j.data-ids` 选择。显式的 `dubbo.application.name` 优先于 Spring 应用名。

## 关闭系统表初始化

在 `application.properties`、`bootstrap.properties` 或首批 Nacos 文档中设置 `easy4j.disabled.db.autoddl=true`，重启生效。依赖远端开关时建议本地设置 `easy4j.nacos-config-strict=true`。

同目录下 `application` 优先于 `bootstrap`。显式 `spring.config.name` 或文件路径按 Boot 规则加载。参见[建表与轮询范围](../../ej-starter/ej-spring-boot-starter/README.md#关闭系统表初始化和数据库轮询)。

## 接收热更新

1. `environment.getProperty("orders.banner")` 初值为 `orders-v1`。删除 `orders.properties` 后回退到 `shared`，重发后恢复。
2. 把 `common.yaml` 的 `defaults.timeout` 改成 `3000`，检查 `orders.timeout`。无效更新保留旧快照，缺失或空白推送按删除处理。
3. 单键用 `io.github.lbkones.configapi.ConfigCenterFactory`，每个应用订阅一次。`subscribe` 返回初值，后续回调在配置中心线程执行。删除且无回退值时收到 `null`。

```java
String initial = ConfigCenterFactory.get(environment).subscribe("orders.banner",
        (key, value, kind) -> banner.set(value));
```

其中 `banner` 可用 `AtomicReference<String>` 保存，初始化时也要处理返回值。多键联动时使用 Spring 的 `@EventListener` 监听 `io.github.lbkones.nacosdubbo3.NacosConfigChangedEvent`，从 `dataId()`、`group()` 和 `keys()` 判断变更，再从当前环境重读最终值。参见[提供方监听实例](../../ej-starter/dubbo3-spring-boot-starter/src/test/java/io/github/lbkones/dubbo3starter/dns/provider/EchoProvider.java)。

普通单例中的 `@Value` 字段不会自行重新注入。端口、注册中心地址、协议、连接池和已导出的 Dubbo 服务需要重启或由组件明确重建。启动时如未成功创建配置客户端，非严格模式保留本地配置，需要在连接恢复后重启。关闭 Spring 容器将释放该环境的监听、按键订阅和配置客户端。

## 验证

```text
mvn -pl :ej-dnspom -am test "-Dtest=NacosEnvironmentTest,DubboFilterTest" "-Dsurefire.failIfNoSpecifiedTests=false"
```

这组测试无需中间件。带真实注册、配置推送、限流和服务注销的验证见 [Starter 双进程测试](../../ej-starter/dubbo3-spring-boot-starter/README.md#双进程验证)。
