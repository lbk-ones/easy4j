# ej-dns

DNS 在这里指 Dubbo 3、Nacos 和 Sentinel。应用用 Dubbo 导出与引用接口，Nacos 提供服务发现和应用配置，Sentinel 在 Dubbo 调用链上执行流量规则。配置中心由 `ej-nacos-dubbo3` 实现，复用 `ej-config-api` 的按键订阅。无需 Spring Cloud 或 SCA Starter。

## 选择依赖

| 构件 | 类型 | 用途 |
| --- | --- | --- |
| `ej-dns` | pom | 仓库内聚合和统一管理五个子模块的版本 |
| `ej-dnspom` | pom | 默认引入 Dubbo、Nacos、Sentinel 三个构件 |
| `ej-dubbo3` | jar | Dubbo Boot Starter、服务名默认值、语言、业务异常、可选链路追踪 |
| `ej-nacos-dubbo3` | jar | Nacos 注册配置映射、远端 Data ID 加载和热更新 |
| `ej-sentinel-dubbo3` | pom | Dubbo 3 Sentinel 适配器和 HTTP 传输组件 |
| [`ej-seata-dubbo3`](ej-seata-dubbo3/README.md) | jar | 参与分布式事务时在两端手动引入，设置 `easy4j.seata-enable=true` 后传递 XID。支持直连 TC 与 Nacos 发现 |

原四个构件的 groupId 和 artifactId 不变。在已有 Spring Boot 应用中按需选择。需要同时带上 Web MVC、数据源等模块时，直接使用 [dubbo3-spring-boot-starter](../../ej-starter/dubbo3-spring-boot-starter/README.md)，其中有提供端、消费端和端到端测试步骤。

```xml
<dependency>
    <groupId>io.github.lbk-ones</groupId>
    <artifactId>ej-dnspom</artifactId>
    <version>2.1.7</version>
    <type>pom</type>
</dependency>
```

本仓 Java 17 构建使用 Spring Boot 3.5.16、Dubbo 3.3.1 和 Nacos Client 3.0.3。Nacos 集成测试使用 Nacos Server 3.2.2。只接入 Dubbo 时用 `ej-dubbo3`。已有 Dubbo 应用可单独引入 `ej-nacos-dubbo3`。原生 Dubbo 注册参数、服务扫描、接口版本和超时继续使用 Dubbo 语法。

## 启用 Nacos 配置中心

在测试 Nacos 的 `public` 命名空间和 `ORDER_CONFIG` 分组创建以下两份配置。先发布配置，再启动应用。配置中心与注册中心可共用连接，也能分开部署。

`orders.properties` 保存应用值。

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

在本地选用以下一种格式。示例以开启认证的 Nacos 为例，未启用认证的本地实例可将连接值改为 `127.0.0.1:8848`。命名空间使用 ID。账号需要有相应分组的配置读取和服务发现权限。

### application.properties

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

### application.yml

```yaml
easy4j:
  server-name: orders-provider
  nacos-url: "127.0.0.1:8848@${NACOS_USERNAME}:${NACOS_PASSWORD}"
  nacos-namespace: public
  nacos-config-group: ORDER_CONFIG
  nacos-discovery-group: ORDER_SERVICES
  data-ids:
    - orders.properties
    - common.yaml
  nacos-config-strict: true
dubbo:
  application:
    qos-enable: false
  protocol:
    port: -1
```

本地 YAML 也支持 `data-ids: "orders.properties,common.yaml"`。`easy4j.data-ids` 控制应用文件订阅。没有 Data ID 时不创建应用配置客户端。只使用配置中心时填 `easy4j.nacos-config-url`，如需禁止 Dubbo 注册可显式设 `dubbo.registry.address=N/A`。只用服务发现时填 `easy4j.nacos-discovery-url`，省略 Data ID。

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

应用本地显式属性优先于 DNS 远端同名属性，远端优先于启动注解默认值。填写简写与原生键时，同一远端快照中的原生键优先。远端也能使用 `easy4j.server-name`、`easy4j.server-port`、`easy4j.data-source-url`、`easy4j.redis-server-url`、`easy4j.admin-server-url` 等已有简写，规则见[连接指南](../../docs/connections.md)。Redis 需要同时打开 `easy4j.redis-enable`。把连接配置和订阅清单放在本地，避免依赖尚未加载的远端值。

### Dubbo 原生参数

应用已指定 `dubbo.registry.address` 或 `dubbo.registries.<id>.address` 时，不会将 Easy4j 公共凭据附到原生注册中心。下列地址可独立使用 Nacos 后置凭据简写。推荐优先使用上述 Easy4j 配置，原生地址中的密码不要写入日志。

```properties
dubbo.registry.address=nacos://registry:8848@${NACOS_USERNAME}:${NACOS_PASSWORD}
dubbo.config-center.address=nacos://rules:8848@${RULE_USER}:${RULE_PASSWORD}
dubbo.metadata-report.address=nacos://meta:8848@${META_USER}:${META_PASSWORD}
```

```yaml
dubbo:
  registry:
    address: "nacos://registry:8848@${NACOS_USERNAME}:${NACOS_PASSWORD}"
  config-center:
    address: "nacos://rules:8848@${RULE_USER}:${RULE_PASSWORD}"
  metadata-report:
    address: "nacos://meta:8848@${META_USER}:${META_PASSWORD}"
```

当 `@` 前后两段都可以解析为主机和端口时，原生 Dubbo 地址优先保留 `nacos://用户名:密码@主机:端口` 的语义。密码为短数字时，使用 `easy4j.nacos-url` 简写或显式填写 Dubbo 的 `username`、`password` 分项，避免歧义。

`dubbo.config-center` 交给 Dubbo 管理其自身治理配置。应用的业务配置文件由 `easy4j.data-ids` 选择。显式的 `dubbo.application.name` 优先于 Spring 应用名。

## 关闭系统表初始化

在 `application.properties`、`bootstrap.properties` 或首批订阅的 Nacos 文档中设置 `easy4j.disabled.db.autoddl=true`。YAML 按下列结构填写。

```yaml
easy4j:
  disabled:
    db:
      autoddl: true
```

默认搜索同目录的 `bootstrap` 和 `application`，后者同名键优先。指定 `spring.config.name` 或指定具体文件路径时按 Spring Boot 的显式选择加载。DNS 本地显式配置优先于远端同名值。依赖 Nacos 提供此开关的应用建议在本地开启 `easy4j.nacos-config-strict=true`，确保启动时能读到必需的文档。该开关控制启动期建表和后台任务注册，修改后重启。详见[单体应用中开关的作用范围](../../ej-starter/ej-spring-boot-starter/README.md#关闭系统表初始化和数据库轮询)。

## 接收热更新

1. 直接读取 `environment.getProperty("orders.banner")`，初始得到 `orders-v1`。删除 `orders.properties` 后读取 `shared`。重新发布应用文件后恢复应用优先级。
2. 在 `common.yaml` 中将 `defaults.timeout` 改成 `3000`，应用中的 `orders.timeout` 会同步变化。无效的更新保留上次有效快照。缺失或空白的推送按删除处理。
3. 只关心一个键时用 `io.github.lbkones.config.api.ConfigCenterFactory`。`subscribe` 返回当前值，此后回调在配置中心线程执行。删除且没有回退值时回调收到 null。每个应用只需在初始化时订阅一次。

```java
String initial = ConfigCenterFactory.get(environment).subscribe("orders.banner",
        (key, value, kind) -> banner.set(value));
```

其中 `banner` 可用 `AtomicReference<String>` 保存，初始化时也要处理返回值。多键联动时使用 Spring 的 `@EventListener` 监听 `easy4j.module.nacosdubbo3.NacosConfigChangedEvent`，从 `dataId()`、`group()` 和 `keys()` 判断变更，再从当前环境重读最终值。参见[提供方监听实例](../../ej-starter/dubbo3-spring-boot-starter/src/test/java/easy4j/dns/provider/EchoProvider.java)。

普通单例中的 `@Value` 字段不会自行重新注入。端口、注册中心地址、协议、连接池和已导出的 Dubbo 服务需要重启或由组件明确重建。启动时如未成功创建配置客户端，非严格模式保留本地配置，需要在连接恢复后重启。关闭 Spring 容器将释放该环境的监听、按键订阅和配置客户端。

## 验证

```text
mvn -pl :ej-dnspom -am test "-Dtest=NacosEnvironmentTest,DubboFilterTest" "-Dsurefire.failIfNoSpecifiedTests=false"
```

这组测试无需中间件。带真实注册、配置推送、限流和服务注销的验证见 [Starter 双进程测试](../../ej-starter/dubbo3-spring-boot-starter/README.md#双进程验证)。
