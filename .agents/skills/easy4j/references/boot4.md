# 从 Spring Boot 3.5 升级 Easy4j 应用

适用于 Easy4j 2.1.7 迁移分支、Spring Boot 4.2.0、Spring Framework 7.1.0 和 Java 17。生成工程内可直接使用本页和[启动参考](startup.md)。迁移分支与原 Boot 3.5.16 基线暂时使用相同 Maven 版本号，不能仅通过 `2.1.7` 判断实际版本。

## 先保留可回退版本

1. 留存线上应用的完整可执行 JAR、SHA-256、配置快照、镜像、数据库迁移记录和对应依赖树。保存数据库备份，确定恢复点。密钥留在原密钥管理系统。
2. 框架源码用 JDK 17 和 Maven 3.9 构建。建立独立的候选仓库，在框架源码根目录运行 `mvn -Dmaven.repo.local=/absolute/path/boot4-repo -DskipTests install`。应用编译和依赖检查都传同一绝对路径。旧版使用单独仓库。正式发布时分配新版本，不覆盖已有坐标。
3. 应用父 POM 使用 `org.springframework.boot:spring-boot-starter-parent:4.2.0`，设置 `java.version=17`。Easy4j 组名为 `io.github.lbk-ones`。Starter、模块及 BOM 取同一次构建。使用 Cloud 时导入同版本的 `ej-bom-springboot`，检查 Cloud 2026.0.0、Alibaba 2025.1.0.0。移除对旧 Boot、Spring、Commons Lang 3.18.0 和 Druid 1.2.27 的覆盖。编译器开启参数名，MapStruct 1.6.3 搭配父 POM 的 Lombok 和 lombok-mapstruct-binding 0.2.0。
4. 在应用根目录执行下列命令，替换绝对路径和文件名。检查依赖树及可执行包里的实际版本，特别是同名构件来源、传递依赖和注解处理器。使用部署时的启动参数在隔离环境验证。

```shell
mvn -Dmaven.repo.local=/absolute/path/boot4-repo clean verify
mvn -Dmaven.repo.local=/absolute/path/boot4-repo dependency:tree -Dscope=runtime
jar tf target/app.jar
java -jar target/app.jar --server.address=127.0.0.1 --server.port=0
```

## 选择一个应用入口

| Starter | 迁移和验证要点 |
| --- | --- |
| ej-spring-boot-starter | 使用 `@Easy4JStarter`。验证接口、事务和数据库初始化。启用控制台前通过环境变量提供口令 |
| ej-spring-nd-boot-starter | 使用 `@Easy4JStarterNd`。检查运行包不含 Spring JDBC 和 H2，检查无库接口 |
| jpa-spring-boot-starter | 核对 Hibernate 7 方言、实体和事务。先在副本执行 Flyway，再执行结构校验 |
| dubbo3-spring-boot-starter | 本地模式可用 `N/A`。注册模式确认 Nacos 地址、接口版本、序列化和两代消费者互通 |
| sca-spring-boot-starter | 检查注册信息、配置刷新、Feign 降级和限流。需要全局事务时另加 `ej-spring-cloud-seata` |
| sca-gateway-spring-boot-starter | 使用响应式入口。静态路由和服务发现分别使用 `spring.cloud.gateway.server.webflux.routes` 和 `spring.cloud.gateway.server.webflux.discovery.locator.enabled`。同步迁移配置中心内的路由 |
| knife4j-nacos-aggregation-starter | 先准备配置中心 YAML 和已注册的文档服务。验证下文的目录、文档和权限边界 |
| ej-rpc-monitor-spring-boot-starter | 独立查询应用，使用已有监控表、只读账号和控制台认证。验证匿名拒绝与授权查询，不附加 RPC 采集端 |
| ej-initializr-spring-boot-starter | 独立生成工具使用 `-exec.jar`，普通 JAR 留作依赖。其他八个入口可在初始化器中选择 |

## 迁移应用代码和配置

- 替换旧 Servlet、校验和持久化 API 的 `javax` 导入为相应的 `jakarta` 类型。JDK 的 `javax.sql` 保持不变。检查 `spring.autoconfigure.exclude`，Boot 4 的数据源自动配置是 `org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration`。启动注解的 `excludeName` 会替换默认列表。
- Web 使用 Jackson 3，核对自定义模块、序列化器和消息转换器的类型。现有 JacksonUtil、XML 与部分缓存链路仍使用 Jackson 2。两者允许并存，分别验证日期、长整数、小数、空值和错误响应。检查 OpenAPI 中的字段类型与真实响应。
- 使用 MyBatis-Plus 和 Druid 时检查 Boot 4 对应 Starter。Druid Starter 和核心均为 1.2.28。H2 示例遇到 WallFilter 拒绝标准 identity 语法时，先复核 SQL 和方言，隔离样例可配置 `easy4j.druid-enable=false` 使用 HikariCP。生产保留已审核的 SQL 安全策略。
- `easy4j.disabled.db.autoddl=true` 关闭内部建表，不会停用独立开启的 Flyway。验证迁移历史、动态切库、异常回滚和旧程序读取新记录。沿用 Redis 键前缀、序列化和 TTL。检查新旧节点互读、会话、权限、锁和定时任务注册。
- 对齐 Nacos 的配置与发现地址、命名空间、分组、Data ID 和权限。检查 HTTP 与 gRPC 连通。Dubbo 3 使用 Seata 时显式添加 `ej-seata-dubbo3`。两端启用 `easy4j.seata-enable=true`，配置可用 TC。AT 还需 `seata.enable-auto-data-source-proxy=true` 和各业务库的回滚表。验证 XID 透传和故障回滚。

### 文档聚合

去掉旧的 `knife4j-aggregation-spring-boot-starter`。使用 `easy4j.nacos-url` 及 `easy4j.data-ids` 指定配置。单服务模板读取应用同名 YAML，多服务模板分别读取 `orders.yaml`、`users.yaml`。在 orders.yaml 中填写如下内容，另一个文件改用实际服务名和展示名。

```yaml
easy4j:
  knife4j-nacos-routers:
    - path: 'orders?displayName::Orders&locationUrl::/v3/api-docs'
```

如果下游要求 Basic 认证，在聚合应用中按实际路由编号设置下列属性。对每个受保护的服务单独配置。外层聚合入口可使用 `knife4j.basic-auth.enable`、`username` 和 `password`，也可在反向代理统一保护整个文档站点及静态资源。请覆盖示例账号，凭据通过密钥管理服务注入。

```properties
knife4j.nacos.routes[0].route-auth.enable=true
knife4j.nacos.routes[0].route-auth.username=${ORDERS_DOC_USER}
knife4j.nacos.routes[0].route-auth.password=${ORDERS_DOC_PASSWORD}
```

模板在启动时读取路由，修改后重启。检查 `/doc.html`、`/swagger-resources` 和 `/v3/api-docs/swagger-config`。按目录返回的地址读取 `/swagger-instance?group=0`，编号随配置变化。仅支持 GET 读取已配置服务的文档，不转发任意业务请求或来访者的凭据。需要在线调试时使用业务网关和业务认证。仅允许可信配置和注册实例，限制管理网络的访问范围。

## 灰度与回退

先切少量流量，核对状态码、错误率、延时、序列化、数据库读写、消息和后台任务。发现不兼容时停止放量，摘除新实例，暂停重复调度与写入并处理在途事务。复核旧应用能否使用当前表结构和缓存。若存在破坏性变更，先执行已演练的逆向迁移或按恢复点恢复和核对增量数据。切回保存的配置及原始 JAR 或镜像，复核哈希，重新验证登录、权限、读写、注册发现及任务唯一性，再恢复流量。避免原地替换嵌套依赖或只降级父 POM。
