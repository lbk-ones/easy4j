# 中间件连接简写

Easy4j 3.0.4 支持把地址和凭据写在同一配置项中。各模块仍需单独引入并启用。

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

- 凭据放在路径和查询串之后，以首个冒号分隔账号和密码。后续冒号、空格和 `@` 都属于密码。仅传密码时用 `@:${PASSWORD}`，用户名含分隔符时用分项配置。
- Oracle Thin、OCI 和 `jdbc:zenith:@` 保留首个 `@`，如 `jdbc:oracle:thin:@//db:1521/service@reader:${DB_PASSWORD}`。其他地址中的字面量 `@` 按协议写成 `%40`，解析器不做 URL 解码。
- IPv6 带端口写作 `[2001:db8::1]:6379`。Redis 单机默认端口 6379，多节点须逐个写端口。
- YAML 值建议加双引号，尤其是冒号结尾的空密码。Spring 绑定时解析 `${...}`，Java 调用须先取值。密钥由环境变量或密钥配置源注入，勿记录或提交含凭据的连接串。

## 各模块的配置入口

| 组件 | 配置键 | 示例值 |
| --- | --- | --- |
| 主数据源、Flyway、ORM | `easy4j.data-source-url` | `jdbc:mysql://db:3306/orders?useSSL=true@app:${DB_PASSWORD}` |
| 内置 H2 | `easy4j.h2-url` | `jdbc:h2:mem:orders;DB_CLOSE_DELAY=-1@sa:` |
| [动态数据源](../ej-modules/ej-datasource/readme.md)及迁移 | `easy4j.dynamic-data-source.datasource.report.url` | `jdbc:postgresql://db:5432/report@reader:${READ_PASSWORD}` |
| Redis 单机、集群 | `easy4j.redis-server-url` | `cache1:6379,cache2:6379@orders:${REDIS_PASSWORD}` |
| Redis Sentinel | `easy4j.redis-server-url` | `s1:26379,s2:26379@mymaster:${REDIS_PASSWORD}` |
| Nacos 公共地址 | `easy4j.nacos-url` | `n1:8848,n2:8848@nacos:${NACOS_PASSWORD}` |
| Nacos 配置、注册 | `easy4j.nacos-config-url`、`easy4j.nacos-discovery-url` | `config:8848@reader:${NACOS_PASSWORD}` |
| Seata 的 Nacos 注册中心，含[可选 Dubbo 3 模块](../ej-modules/ej-dns/ej-seata-dubbo3/README.md) | `easy4j.seata-nacos-url` | `tc:8848@seata:${TC_PASSWORD}` |
| Spring Boot Admin | `easy4j.admin-server-url` | `https://admin:8443/ui@client:${ADMIN_PASSWORD}` |
| [文件存储](../ej-modules/ej-storage/README.md) | `easy4j.storage.url` 或 `easy4j.storage.locations.<实例名>` | `local:/srv/files`、`nfs:/mnt/files` 或 `s3:https://store.example.org/archive?region=us-east-1@${AK}:${SK}` |
| 原 MinIO 工具 | `easy4j.minio-url` | `https://store:9000@${MINIO_ACCESS_KEY}:${MINIO_SECRET_KEY}` |
| Elasticsearch | `easy4j.elasticsearch-url` | `https://es1:9200,https://es2:9200@reader:${ES_PASSWORD}` |
| XXL-JOB | `easy4j.xxl-job-admin-url` | `https://jobs/xxl-job-admin@:${XXL_JOB_TOKEN}` |
| RPC 注册库 | `easy4j.rpc.registry-jdbc-url` | `jdbc:mysql://db:3306/registry@rpc:${RPC_PASSWORD}` |
| RPC Nacos | `easy4j.rpc.registry-nacos.server-addr` | `nacos:8848@rpc:${NACOS_PASSWORD}` |
| RPC 监控写入库 | `easy4j.rpc.monitor.storage.url` | `jdbc:postgresql://db:5432/metrics@writer:${WRITE_PASSWORD}` |
| RPC 监控查询库 | `easy4j.rpc-monitor.query.datasource.url` | `jdbc:postgresql://db:5432/metrics@reader:${READ_PASSWORD}` |
| Jaeger HTTP 采集端（需 `opentracing.jaeger.enabled=true`） | `opentracing.jaeger.http-sender.url` | `https://trace/api/traces@agent:${TRACE_PASSWORD}` 或 `https://trace/api/traces@:${TRACE_TOKEN}` |
| 独立 Nacos 配置模块 | `spring.cloud.nacos.server-addr`、`spring.cloud.nacos.config.server-addr` | `nacos:8848@nacos:${NACOS_PASSWORD}` |
| [DNS 配置与注册](../ej-modules/ej-dns/README.md) | `easy4j.nacos-url`、`easy4j.nacos-config-url`、`easy4j.nacos-discovery-url`，旧配置中心兼容 `config.url` | `nacos:8848@nacos:${NACOS_PASSWORD}` |
| Dubbo 原生 Nacos 地址 | `dubbo.registry.address`、`dubbo.registries.<id>.address`、`dubbo.config-center.address`、`dubbo.metadata-report.address` | `nacos://nacos:8848@nacos:${NACOS_PASSWORD}` |

## 数据库方言与连接池选择

`ej-datasource` 默认使用 Druid。若其无法解析特定方言的 SQL，设置 `easy4j.druid-enable=false` 并重启，主库和全部动态库一起切换到 HikariCP。连接串和路由标识保持不变，单库可省略下例的动态库配置。

**先迁移密码。** 使用 Druid ConfigFilter 解密的应用须改用密钥配置源。[禁用配置](../ej-modules/ej-datasource/src/main/resources/easy4j-module-datasource-hikari.properties)会覆盖旧的 `spring.datasource.type` 和 Druid 开关，清空连接属性、AOP 规则和过滤器，停用防火墙、统计、慢 SQL、日志、解密和 Web 监控等功能。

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

- 关闭或省略 `easy4j.dynamic-data-source.enabled` 时，框架忽略 `@DataSource`，单库环境只需配置主库，原有 Spring 事务规则保持生效。
- 开启动态路由后，`@DataSource("report")` 中的 `report` 须与上例的动态库标识精确匹配。缺少 URL、用户名或密码的条目会跳过，显式空密码（如 `@sa:`）有效。目标库未注册时，代理调用在业务执行前抛出 `IllegalStateException`。切回主库用 `@DataSource` 或 `@DataSource("")`。
- 动态库 `max-active`、`min-idle`、`max-wait` 分别覆盖 `spring.datasource.hikari` 下的 `maximum-pool-size`、`minimum-idle`、`connection-timeout`。缺省时先取全局配置，再用 HikariCP 默认值。等待时间以毫秒计，正数须满足 HikariCP 下限。
- `initial-size` 和 `spring.datasource.druid.*` 仅适用于 Druid。驱动识别失败时，主库设 `spring.datasource.driver-class-name`，动态库逐库设 `driver-class-name`。需引入 JDBC 驱动并确认 ORM、自动建表支持该方言。

## 迁移和覆盖规则

- **数据库** 可把 `spring.datasource` 的 `url`、`username`、`password` 合为 `easy4j.data-source-url`，也可保留原配置。H2 沿用原开关。动态库开启 `easy4j.dynamic-data-source.enabled=true`，将 `report` 换成库名。动态库和 Flyway 优先使用非空分项。
- **[Redis](../ej-modules/ej-redis/README.md)** 设 `easy4j.redis-enable=true`。`easy4j.redis-connection-type` 可选 `Single`（默认）、`Cluster`、`Sentinel`。前两者支持 ACL。哨兵模式下 `mymaster` 是主节点组名，密码用于数据节点，哨兵密码另设 `easy4j.redis-sentinel-password`。
- **[Nacos](../ej-modules/ej-spring-cloud/readme.md)** 配置和注册各按本组简写 → 本组分项 → 公共连接补齐。Data ID、分组、命名空间另配。`seata.registry.type=nacos` 时先取独立连接，再取公共连接。仅 `ej-spring-cloud-pure-nacos` 直接解析表中两个 Spring Cloud 原生键。
- **[RPC](../ej-modules/ej-rpc/readme.md)** 注册库、Nacos、监控读写库均优先使用简写凭据。缺省地址沿用原选库规则。复用整条连接写 `url: "${easy4j.rpc.registry-jdbc-url}"`，不要依赖自动生成的账号密码占位符。
- **文件存储** 显式引入 `io.github.lbk-ones:ej-storage:3.0.4`。`storage.default-store` 选择默认实例。`storage.stores.<实例名>` 可分项配置端点、桶、区域和凭据。云端简写支持 `minio/oss/cos/qiniu/unicom/ks3`。旧工具 `EasyMinio` 仍识别 `easy4j.minio-access-key` 和 `easy4j.minio-secret-key`。
- **其他** XXL-JOB 保留 `easy4j.xxl-job-access-token`，Jaeger 保留 HTTP 账号和令牌分项。`ej-elasticsearch` 映射至 `spring.elasticsearch` 下的 `uris`、`username`、`password`。

## Java 中直接使用

```java
import io.github.lbkones.pure.net.ConnectionString;

ConnectionString connection = ConnectionString.parse("cache:6379@reader:p@ss:word");
String host = connection.host();
int port = connection.port(6379);
String username = connection.username();
String password = connection.password();
```

`ConnectionString.parse(value).withDefaults(user, password)` 只补缺失凭据，保留显式空密码。结果不可变，不发起连接。对 `host@token`，旧版 `AbstractEasy4jResolve.getUsername` 返回 `token`，新版 `username()` 返回 `null`。

`new TempDataSource("jdbc:h2:mem:demo@sa:")`、`DbGenSetting.setUrl(...)`、`EasyMinio`、`NacosConfigClient` 均接受简写。JDBC 连接由调用方关闭。

## 代码生成与测试环境

- MyBatis-Plus 生成器支持简写和分项。选择“生成前端界面”会把含凭据的连接串原样带入弹窗。
- `DBAccessImplTest` 的 `MYSQL_DB_URL`、`PG_DB_URL`、`MS_DB_URL` 支持完整 JDBC 简写。只填 `主机:端口` 时沿用测试库名和参数，从 `*_DB_USERNAME`、`*_DB_PASSWORD` 补齐凭据。环境变量需提供实际值。
