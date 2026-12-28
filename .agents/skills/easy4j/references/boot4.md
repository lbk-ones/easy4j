# 从 Spring Boot 3.5 升级 Easy4j 应用

适用 Easy4j 3.0.1、Spring Boot 4.2.0、Spring Framework 7.1.0、Java 17。生成工程另见[启动参考](startup.md)。 本版为破坏性升级，应用与 RPC 两端使用同批构件重新编译。

## 先保留可回退版本

1. 保存线上可执行 JAR、SHA-256、配置快照、镜像、迁移记录和依赖树。备份数据库并确定恢复点，密钥留在原管理系统。
2. 用 JDK 17、Maven 3.9 在框架根目录执行 `mvn -Dmaven.repo.local=/absolute/path/boot4-repo -DskipTests install`。应用编译和依赖检查使用同一绝对路径，旧版另用独立仓库。发布用新版本，勿覆盖旧坐标。
3. 应用父 POM 使用 `org.springframework.boot:spring-boot-starter-parent:4.2.0`，设置 `java.version=17`。Easy4j 组名为 `io.github.lbk-ones`。Starter、模块及 BOM 取同一次构建。使用 Cloud 时导入同版本的 `ej-bom-springboot`，检查 Cloud 2026.0.0、Alibaba 2025.1.0.0。移除对旧 Boot、Spring、Commons Lang 3.18.0 和 Druid 1.2.27 的覆盖。编译器开启参数名，MapStruct 1.6.3 搭配父 POM 的 Lombok 和 lombok-mapstruct-binding 0.2.0。
4. 替换路径和文件名，在应用根目录执行以下命令。核对依赖树和包内版本，重点查同名构件来源、传递依赖和注解处理器。在隔离环境用部署参数验证。

```shell
mvn -Dmaven.repo.local=/absolute/path/boot4-repo clean verify
mvn -Dmaven.repo.local=/absolute/path/boot4-repo dependency:tree -Dscope=runtime
jar tf target/app.jar
java -jar target/app.jar --server.address=127.0.0.1 --server.port=0
```

## 精简 Spring Boot 4 应用的运行依赖

初始化器在 `dependencyManagement.dependencies` 中先导入下列 BOM，再按需导入 `ej-bom-springboot`。现有工程可沿用顺序，选同批 Easy4j 3.0.1 构件。部分构建须安装 `-pl :ej-bom-slim`。它只管理 `ej-common`、`ej-datasource` 传递依赖，保留 Boot 和 Cloud 版本清单。

```xml
<dependency>
    <groupId>io.github.lbk-ones</groupId>
    <artifactId>ej-bom-slim</artifactId>
    <version>${easy4j.version}</version>
    <type>pom</type>
    <scope>import</scope>
</dependency>
```

- **数据库**　精简 BOM 排除预置 JDBC 驱动。切库时将模板的 `com.h2database:h2` 换成 `org.postgresql:postgresql`、`com.mysql:mysql-connector-j`、`com.oracle.database.jdbc:ojdbc8`、`com.microsoft.sqlserver:mssql-jdbc` 或 `com.ibm.db2:jcc`，版本由 Boot 父 POM 管理。普通 Starter 保留默认驱动，不使用 PostgreSQL 时可单独排除 `org.postgresql:postgresql`。
- **PostgreSQL**　已有精简工程若依赖传递引入的驱动，升级时需显式声明 `org.postgresql:postgresql`。仅通过 JDBC 或框架绑定参数时可用 `runtime` 作用域。ORM 的 `PGHelper.wrap` 和 MyBatis-Plus 的 `JsonbTypeHandler` 在写入 PostgreSQL 专用参数时使用驱动提供的 `PGobject`。其他数据库的 SQL 日志无需此驱动。
- **Excel**　精简 BOM 排除 EasyExcel 和 POI。使用 `EasyExcelUtils` 时移除该 BOM，或依次声明 `org.apache.poi:poi-ooxml:5.4.0` 和 `com.alibaba:easyexcel:4.0.3`，确认依赖树中 POI 版本一致。
- **文件存储**　显式引入 `io.github.lbk-ones:ej-storage:3.0.1`，多实例与固定地址见[文件存储](configuration.md#文件存储)。Servlet 应用配置 `easy4j.minio-url`、`easy4j.minio-access-key`、`easy4j.minio-secret-key` 后注入 `EasyMinio`，容器负责关闭客户端。两项凭据也可写入端点简写。
- **接口文档**　公共模块保留 Swagger 注解，MVC 自动文档另需 `ej-knife4j`。聚合界面有独立依赖。WebFlux 网关默认不加载 MVC 文档组件。
- **通信**　Easy4j RPC 使用 Netty HTTP、基础编解码和 Linux epoll，其他平台回退 NIO。Dubbo Starter 不再通过 DNS 引入 HTTP/3 和 QUIC。直接使用时须声明 Netty 模块和平台原生库。网关保留 Reactor Netty 协议依赖。
- **Jaeger**　`ej-jaeger` 使用 Boot 的 `AutoConfiguration.imports`。`opentracing.jaeger.enabled=true` 启用追踪，默认开启 Servlet 过滤器。仅在需要时设 `opentracing.jaeger.enable-datasource-filter=true` 包装主库。

多 BOM 顺序影响排除项。核对运行依赖树和 `BOOT-INF/lib` 并实测启动。

## 选择一个应用入口

| Starter | 迁移和验证要点 |
| --- | --- |
| ej-spring-boot-starter | 使用 `@Easy4JStarter`。验证接口、事务和数据库初始化。启用控制台前通过环境变量提供口令 |
| ej-spring-nd-boot-starter | 使用 `@Easy4JStarterNd`。检查运行包不含 Spring JDBC 和 H2，检查无库接口 |
| jpa-spring-boot-starter | Hibernate 7 默认从 JDBC 元数据识别方言。自定义方言用 `spring.jpa.database-platform`。审计字段用 `LocalDateTime`。验证实体映射、事务和迁移脚本 |
| dubbo3-spring-boot-starter | 本地模式可用 `N/A`。注册模式确认 Nacos 地址、接口版本、序列化和两端契约一致性 |
| sca-spring-boot-starter | 检查注册信息、配置刷新、Feign 降级和限流。需要全局事务时另加 `ej-spring-cloud-seata` |
| sca-gateway-spring-boot-starter | 使用响应式入口。静态路由和服务发现分别使用 `spring.cloud.gateway.server.webflux.routes` 和 `spring.cloud.gateway.server.webflux.discovery.locator.enabled`。同步迁移配置中心内的路由 |
| knife4j-nacos-aggregation-starter | 先准备配置中心 YAML 和已注册的文档服务。验证下文的目录、文档和权限边界 |
| ej-rpc-monitor-spring-boot-starter | 独立查询应用，使用已有监控表、只读账号和控制台认证。验证匿名拒绝与授权查询，不附加 RPC 采集端 |
| ej-initializr-spring-boot-starter | 独立生成工具使用 `-exec.jar`，普通 JAR 留作依赖。其他八个入口可在初始化器中选择 |

## 迁移应用代码和配置

- Servlet、校验和持久化 API 从 `javax` 改为 `jakarta`，保留 JDK `javax.sql`。核对 `spring.autoconfigure.exclude`，Boot 4 数据源自动配置为 `org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration`。启动注解 `excludeName` 替换默认列表。
- JSON、XML、MVC、缓存和 RPC 统一使用 Jackson 3。类型用 `tools.jackson.*`，注解保留 `com.fasterxml.jackson.annotation.*`。共享映射器构建后不可变，扩展用 `rebuild()`。核对日期、长整数、小数、空字段和 RPC 的 Base64 二进制值。
- MVC 直接依赖用 `spring-boot-starter-webmvc`。SCA 同步 HTTP 调用注入 `@Qualifier("easy4jRestClient") RestClient`。小响应广播用 `@FeignClient(name = "orders", configuration = BroadcastFeign.class)`，广播与同步调用共用 HC5。转发头配置改用 `server.request.header.forwarded.strategy`，原 `native` 值改成 `web-server`。
- 使用 MyBatis-Plus 和 Druid 时检查 Boot 4 对应 Starter。Druid Starter 和核心均为 1.2.28。H2 示例遇到 WallFilter 拒绝标准 identity 语法时，先复核 SQL 和方言，隔离样例可配置 `easy4j.druid-enable=false` 使用 HikariCP。生产保留已审核的 SQL 安全策略。
- `easy4j.disabled.db.autoddl=true` 关闭内部建表，独立启用的 Flyway 仍生效。验证数据库迁移和事务回滚。缓存请使用隔离的键空间，核对 TTL、会话、权限、锁和定时任务注册。
- 对齐 Nacos 的配置与发现地址、命名空间、分组、Data ID 和权限。检查 HTTP 与 gRPC 连通。Dubbo 3 使用 Seata 时显式添加 `ej-seata-dubbo3`。两端启用 `easy4j.seata-enable=true`，配置可用 TC。AT 还需 `seata.enable-auto-data-source-proxy=true` 和各业务库的回滚表。验证 XID 透传和故障回滚。

### 文档聚合

移除 `knife4j-aggregation-spring-boot-starter`，配置 `easy4j.nacos-url` 和 `easy4j.data-ids`。单服务读应用同名 YAML，多服务读 `orders.yaml`、`users.yaml`。以下为 orders.yaml，另一份替换服务名和展示名。

```yaml
easy4j:
  knife4j-nacos-routers:
    - path: 'orders?displayName::Orders&locationUrl::/v3/api-docs'
```

下游 Basic 认证按受保护服务的路由编号分别配置。外层用 `knife4j.basic-auth.enable`、`username` 和 `password`，或由反向代理保护全站及静态资源。替换示例账号，通过密钥管理服务注入凭据。

```properties
knife4j.nacos.routes[0].route-auth.enable=true
knife4j.nacos.routes[0].route-auth.username=${ORDERS_DOC_USER}
knife4j.nacos.routes[0].route-auth.password=${ORDERS_DOC_PASSWORD}
```

路由变更后重启。检查 `/doc.html`、`/swagger-resources`、`/v3/api-docs/swagger-config`，按目录地址读取 `/swagger-instance?group=0`，编号以配置为准。仅支持 GET 已配置服务的文档，不转发业务请求或来访凭据。在线调试走业务网关和业务认证。仅接入可信配置和注册实例，限制管理网络访问。

### JVM 启动优化

Java 17 标准 API 样例已在 Boot 4.2.0 验证以下可选方式。普通 JAR 保持默认打包与启动。按实际版本重新生成并验证，勿复用其他构建产物。

- 应用类数据共享（CDS）使用 `java -Djarmode=tools -jar app.jar extract --destination extracted` 解包。在解包目录，以相同 JDK、类路径和业务配置运行 `java -XX:ArchiveClassesAtExit=app.jsa -Dspring.context.exit=onRefresh -jar app.jar` 训练，再用 `java -Xshare:on -XX:SharedArchiveFile=app.jsa -jar app.jar` 验证。将文件名替换为实际文件名。训练会创建 Spring 上下文，使用独立测试资源并核对启动副作用。
- JVM AOT 在独立构建目录用 `mvn clean compile spring-boot:process-aot package` 生成，再以 `java -Dspring.aot.enabled=true -jar target/app.jar` 启动。构建与运行环境的组件选择和条件装配应一致。保留 `ej-db-access` 的 `META-INF/spring/aot.factories`，核对 Mapper 按类型注入、会话存储的初始化与关闭，以及文档认证和普通接口的会话行为。当前验证范围是 JVM 模式，原生镜像需单独验证。

## 灰度与回退

1. 小流量核对状态码、错误率、延时、序列化、数据库读写、消息和后台任务。
2. 不兼容时停止放量、摘除新实例、暂停重复调度与写入，处理在途事务。确认旧应用兼容当前表结构和缓存。破坏性变更先执行已演练的逆向迁移，或按恢复点恢复并核对增量数据。
3. 切回原配置及 JAR 或镜像，复核哈希。验证登录、权限、读写、注册发现和任务唯一性后恢复流量。勿原地替换嵌套依赖或仅降级父 POM。
