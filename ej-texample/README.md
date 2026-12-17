# Spring Boot 4.2 示例

本目录使用 JDK 17，独立构建共 14 个 Maven 项目，包括 9 个可运行应用、`template-api` 普通接口库和 4 个聚合或父 POM。仓库根目录的默认构建不包含这些应用。

## 构建并验证

在 Windows 上使用 Maven 3.9、PowerShell 7.4 或更高版本。将 `JAVA_HOME` 和命令行 `java` 指向 JDK 17，从仓库根目录执行。当前分支和旧版框架可能使用相同的 Easy4j 版本号，建议分开保存 Maven 制品。

```powershell
$repo = "-Dmaven.repo.local=$PWD/target/phase2-repo"
mvn -B -ntp $repo -DskipTests install
if ($LASTEXITCODE) { throw '框架安装失败' }
mvn -B -ntp $repo -f ej-texample/pom.xml clean package
if ($LASTEXITCODE) { throw '示例构建失败' }
./ej-texample/verify.ps1
```

若已按[根目录改造方案](../SPRING_BOOT_4_MIGRATION.md)安装本次框架，可直接使用同一仓库和 Maven 配置构建示例。切换分支时同步切换仓库并重新打包，避免旧 `target` 隐藏源码错误。独立 SCA 工程使用 [template-service/pom.xml](ej-example-sca/template-service/pom.xml) 的 Boot 父项目和 `easy4j.version`，升级时需要与根 POM 对齐。

[验证脚本](verify.ps1)检查可执行 JAR 中的 Boot、Easy4j 版本和接口库的打包形式，逐个启动应用。HTTP 及 RPC 使用回环地址与临时端口，内存数据库随进程退出释放。日志在 `ej-texample/target/verification-*/`。脚本遇到失败立即停止并关闭当前示例进程。

| 示例 | 启动后验证的行为 |
| --- | --- |
| template-auth | 匿名查询在线状态返回缺少令牌的业务码 |
| template-account、template-order、template-storage | 在 H2 中运行迁移并查询列表，检查账户和库存初始数据 |
| template-gateway | 从 [gateway-common.yaml](ej-example-sca/template-service/config/config/gateway-common.yaml) 加载 WebFlux 路由，订单请求匹配路由后返回无上游实例的错误 |
| template-monitor | Spring Boot Admin 登录页可访问，匿名查询实例跳转登录 |
| [控制台](ej-console-example/README.md) | `sauth-demo` 使用 H2，匿名访问返回 401，认证后返回 200 |
| [RPC 监控](ej-rpc-example/README.md) | 验证控制台权限，读取首次落库的成功调用统计 |
| [本地消息表](ej-ltl-example/README.md) | 应用自行检查事务提交、回滚和重复消费，成功后正常退出 |

## 接入外部组件

隔离验证关闭了外部注册发现、配置中心、Redis 和 Seata。要进行 SCA 联调，请先核对 [Nacos 配置示例](ej-example-sca/template-service/config/config) 的服务地址、凭据及 `template-service` 分组，使用专用测试实例。网关路由已迁移至 `spring.cloud.gateway.server.webflux.routes`，已有配置中心也需更新。订单示例显式引入 `ej-spring-cloud-seata` 用于 TCC。

权限示例的 H2 标识列语句会被 Druid 1.2.28 的 SQL 检查拒绝，因此相关 H2 演示配置使用 HikariCP。其他数据库保留原有连接池配置。监控端的 HSQLDB 会话库由应用单独初始化。示例凭据、路径传递口令的演示接口及本地数据库仅限隔离开发环境使用。
