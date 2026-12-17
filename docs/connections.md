# 中间件连接简写

以下用法对应本仓库 Easy4j 2.1.7 源码。各模块仍按原来的依赖和开关启用。把地址和凭据放在同一个键中，客户端会分别收到原始地址和认证参数。

```yaml
easy4j:
  data-source-url: "jdbc:postgresql://db:5432/orders?sslmode=require@orders:${DB_PASSWORD}"
  redis-enable: true
  redis-server-url: "cache:6379@:${REDIS_PASSWORD}"
  nacos-url: "nacos:8848@${NACOS_USERNAME}:${NACOS_PASSWORD}"
  nacos-namespace: public
  data-ids: "orders.yaml?group=APP_GROUP"
```

## 写法与特殊字符

| 写法 | 含义 | 示例 |
| --- | --- | --- |
| `地址` | 匿名访问，或继续使用该模块的分项配置 | `cache:6379` |
| `地址@用户名:密码` | 账号密码或访问键密钥 | `https://store:9000@files:a:b@c` |
| `地址@密码` | 单段密码或令牌 | `cache:6379@secret` |
| `地址@:密码` | 明确省略用户名，密码可含冒号 | `cache:6379@:a:b@c` |
| `地址@用户名:` | 显式空密码，常用于本地 H2 | `jdbc:h2:mem:demo@sa:` |
| `节点1,节点2@用户名:密码` | 多个节点共用一组凭据，保持原顺序 | `n1:8848,n2:8848@nacos:secret` |

- 凭据写在完整地址末尾，位于路径、JDBC 参数和查询串之后。只按凭据里的第一个冒号拆分，之后的冒号、空格、`@` 都属于密码。没有用户名且密码来源不确定时，建议写 `@:${PASSWORD}`。
- Oracle Thin 和 OCI 地址保留第一个 `@`，例如 `jdbc:oracle:thin:@//db:1521/service@reader:${DB_PASSWORD}`。Gauss 的 `jdbc:zenith:@` 前缀也会完整保留。其余地址中的原始 `@` 会被视作凭据起点，URL 参数中的字面量 `@` 应按协议编码为 `%40`。解析器不负责 URL 解码。用户名含分隔符时使用分项配置。
- 使用 `[2001:db8::1]:6379` 表示带端口的 IPv6 节点。单机 Redis 省略端口时使用 6379。多节点模式要写全每个端口。
- YAML 建议对整个值加双引号，尤其是以冒号结尾的 H2 空密码。Spring 在绑定时解析 `${...}`，直接调用 Java 解析器时传入已取值的字符串。凭据应通过环境变量或密钥配置源注入，避免记录原始连接串或将真实密码提交到仓库。

## 各模块的配置入口

下表的键已包含完整前缀。示例各自独立，按需选用。

| 组件 | 配置键 | 示例值 |
| --- | --- | --- |
| 主数据源、Flyway、ORM | `easy4j.data-source-url` | `jdbc:mysql://db:3306/orders?useSSL=true@app:${DB_PASSWORD}` |
| 内置 H2 | `easy4j.h2-url` | `jdbc:h2:mem:orders;DB_CLOSE_DELAY=-1@sa:` |
| 动态数据源及迁移 | `easy4j.dynamic-data-source.datasource.report.url` | `jdbc:postgresql://db:5432/report@reader:${READ_PASSWORD}` |
| Redis 单机、集群 | `easy4j.redis-server-url` | `cache1:6379,cache2:6379@orders:${REDIS_PASSWORD}` |
| Redis Sentinel | `easy4j.redis-server-url` | `s1:26379,s2:26379@mymaster:${REDIS_PASSWORD}` |
| Nacos 公共地址 | `easy4j.nacos-url` | `n1:8848,n2:8848@nacos:${NACOS_PASSWORD}` |
| Nacos 配置、注册 | `easy4j.nacos-config-url`、`easy4j.nacos-discovery-url` | `config:8848@reader:${NACOS_PASSWORD}` |
| Seata 的 Nacos 注册中心，含[可选 Dubbo 3 模块](../ej-modules/ej-dns/ej-seata-dubbo3/README.md) | `easy4j.seata-nacos-url` | `tc:8848@seata:${TC_PASSWORD}` |
| Spring Boot Admin | `easy4j.admin-server-url` | `https://admin:8443/ui@client:${ADMIN_PASSWORD}` |
| MinIO | `easy4j.minio-url` | `https://store:9000@${MINIO_ACCESS_KEY}:${MINIO_SECRET_KEY}` |
| Elasticsearch | `easy4j.elasticsearch-url` | `https://es1:9200,https://es2:9200@reader:${ES_PASSWORD}` |
| XXL-JOB | `easy4j.xxl-job-admin-url` | `https://jobs/xxl-job-admin@:${XXL_JOB_TOKEN}` |
| RPC 注册库 | `easy4j.rpc.registry-jdbc-url` | `jdbc:mysql://db:3306/registry@rpc:${RPC_PASSWORD}` |
| RPC Nacos | `easy4j.rpc.registry-nacos.server-addr` | `nacos:8848@rpc:${NACOS_PASSWORD}` |
| RPC 监控写入库 | `easy4j.rpc.monitor.storage.url` | `jdbc:postgresql://db:5432/metrics@writer:${WRITE_PASSWORD}` |
| RPC 监控查询库 | `easy4j.rpc-monitor.query.datasource.url` | `jdbc:postgresql://db:5432/metrics@reader:${READ_PASSWORD}` |
| Jaeger HTTP 采集端 | `opentracing.jaeger.http-sender.url` | `https://trace/api/traces@agent:${TRACE_PASSWORD}` 或 `https://trace/api/traces@:${TRACE_TOKEN}` |
| 独立 Nacos 配置模块 | `spring.cloud.nacos.server-addr`、`spring.cloud.nacos.config.server-addr` | `nacos:8848@nacos:${NACOS_PASSWORD}` |
| [DNS 配置与注册](../ej-modules/ej-dns/README.md) | `easy4j.nacos-url`、`easy4j.nacos-config-url`、`easy4j.nacos-discovery-url`，旧配置中心兼容 `config.url` | `nacos:8848@nacos:${NACOS_PASSWORD}` |
| Dubbo 原生 Nacos 地址 | `dubbo.registry.address`、`dubbo.registries.<id>.address`、`dubbo.config-center.address`、`dubbo.metadata-report.address` | `nacos://nacos:8848@nacos:${NACOS_PASSWORD}` |

## 数据库方言与连接池选择

`ej-datasource` 默认使用 Druid。遇到数据库支持、Druid 无法解析的 SQL 时，在现有配置中加上 `easy4j.druid-enable=false` 并重启。主库和全部动态库会一起改用 HikariCP，原有的连接简写、原生 `spring.datasource.url` 和路由标识可以保留。

关闭时，[模块的禁用配置](../ej-modules/ej-datasource/src/main/resources/easy4j-module-datasource-hikari.properties)会覆盖遗留的 `spring.datasource.type` 和 Druid 开关。模块清空过滤器列表、连接属性和 AOP 匹配规则，关闭 SQL 防火墙、统计、慢 SQL 记录、SQL 合并、日志、编码转换、配置解密以及 Web 监控。若应用原先通过 Druid 的 ConfigFilter 解密密码，切换前请改由应用的密钥配置源提供可用凭据。

单库只需设置开关和主库连接。下面的多库示例还配置了独立的报表库。

```yaml
easy4j:
  druid-enable: false
  data-source-url: "jdbc:h2:mem:main@sa:"
  dynamic-data-source:
    enabled: true
    datasource:
      report:
        url: "jdbc:h2:mem:report@sa:"
        max-active: 2
        min-idle: 0
        max-wait: 1500
spring:
  datasource:
    hikari:
      maximum-pool-size: 5
      minimum-idle: 1
      connection-timeout: 5000
```

主库使用 `spring.datasource.hikari.*`。动态库的 `max-active`、`min-idle`、`max-wait` 分别覆盖上例的 `maximum-pool-size`、`minimum-idle`、`connection-timeout`。未指定时继承这三项全局设置，再回退到 HikariCP 默认值。等待时间单位为毫秒，正数需满足 HikariCP 的最小值要求。动态库的 `initial-size` 和 `spring.datasource.druid.*` 仅在 Druid 模式下生效。

无法自动识别驱动时，主库指定 `spring.datasource.driver-class-name`，动态库指定对应库的 `driver-class-name`。应用仍需引入目标 JDBC 驱动，并确认 ORM 和自动建表支持目标数据库的方言。

## 迁移和覆盖规则

1. 主库从原生 `spring.datasource.url`、`username`、`password` 迁移时，将三项合并到 `easy4j.data-source-url`。保留连接池等其他设置。未迁移的原生配置仍可用。H2 使用原有启用开关，动态库需要 `easy4j.dynamic-data-source.enabled=true`，表中的 `report` 可替换为实际数据源名。动态库和 Flyway 保留非空分项优先的旧规则。
2. [Redis](../ej-modules/ej-redis/README.md) 使用 `easy4j.redis-enable=true`，`easy4j.redis-connection-type` 可选 `Single`（默认）、`Cluster`、`Sentinel`。单机和集群支持 ACL 用户名。Sentinel 中的 `mymaster` 表示主节点组名，密码用于数据节点。哨兵独立密码仍写在 `easy4j.redis-sentinel-password`。
3. [Nacos](../ej-modules/ej-spring-cloud/readme.md) 配置中心和注册中心分别读取本组简写，再用本组分项和公共连接逐项补齐。Data ID、分组和命名空间单独配置。Seata 使用 `seata.registry.type=nacos` 时，可指定独立连接，省略时复用公共 Nacos。只有独立模块 `ej-spring-cloud-pure-nacos` 直接解析表中的两个原生地址键，其他 Spring Cloud 应用使用 Easy4j 键。
4. [RPC](../ej-modules/ej-rpc/readme.md) 独立注册库、Nacos、监控写入库和查询库仍接收原分项，简写中指定的凭据优先。同组地址省略时仍按原规则选择数据源。复用整条连接可直接写 `url: "${easy4j.rpc.registry-jdbc-url}"`。不要依赖原先的用户名、密码占位符自动生成。
5. MinIO 仍支持 `easy4j.minio-access-key` 和 `easy4j.minio-secret-key`。XXL-JOB 仍支持 `easy4j.xxl-job-access-token`。Elasticsearch 由 `ej-elasticsearch` 映射至 `spring.elasticsearch.uris`、`username`、`password`。Jaeger 保留 HTTP 用户名密码和令牌分项。每个 `EasyMinio` 实例单独复用自己的 SDK 客户端，不同端点和凭据彼此隔离。

## Java 中直接使用

```java
import io.github.lbkones.pure.net.ConnectionString;

ConnectionString connection = ConnectionString.parse("cache:6379@reader:p@ss:word");
String host = connection.host();
int port = connection.port(6379);
String username = connection.username();
String password = connection.password();
```

`ConnectionString.parse(value).withDefaults(user, password)` 从分项补齐缺失的凭据，显式空密码仍保留为空串。结果不可变，不连接服务器。原 `AbstractEasy4jResolve` 的辅助方法可继续调用，旧的 `getUsername("host@token")` 仍返回第二段，新的 `username()` 对这种单段写法返回 `null`。

在引入相应模块后，可直接用 `new TempDataSource("jdbc:h2:mem:demo@sa:")` 创建临时数据源，也可将简写交给 MyBatis-Plus 的 `DbGenSetting.setUrl(...)`、`EasyMinio`、`NacosConfigClient` 等入口。取得的 JDBC 连接仍由调用方关闭。

## 代码生成与测试环境

MyBatis-Plus 生成器的 JDBC 地址栏可直接粘贴完整简写，旧的用户名和密码输入框也可继续使用。打开“生成前端界面”时，已包含凭据的连接会原样带入弹窗。Oracle JDBC 地址自带的第一个 `@` 会保留。

在 `DBAccessImplTest` 中，`MYSQL_DB_URL`、`PG_DB_URL`、`MS_DB_URL` 都可填写完整 JDBC 简写，例如 `jdbc:postgresql://localhost:5432/ts_schema@reader:example`。只填写 `主机:端口` 时继续沿用原测试库名和参数，并从对应的 `*_DB_USERNAME`、`*_DB_PASSWORD` 补齐凭据。直接读取的环境变量需包含实际值。
