# Spring Boot 4.2 示例

示例单独构建，含 9 个应用、`template-api` 接口库和 4 个父或聚合 POM。

## 构建并验证

示例父 POM 和独立 SCA 工程优先导入 [ej-bom-slim](../ej-modules/ej-bom-slim/pom.xml)。控制台显式引入 MySQL 与 H2，RPC 显式引入 H2。更换驱动或启用 Excel 见[精简依赖](../.agents/skills/easy4j/references/boot4.md#精简-spring-boot-4-应用的运行依赖)。

Windows 使用 Maven 3.9、PowerShell 7.4+，`JAVA_HOME` 与 `java` 均指向 JDK 17。在仓库根目录执行以下命令。

```powershell
$repo = "-Dmaven.repo.local=$PWD/target/phase2-repo"
mvn -B -ntp $repo -DskipTests install
if ($LASTEXITCODE) { throw '框架安装失败' }
mvn -B -ntp $repo -f ej-texample/pom.xml clean package
if ($LASTEXITCODE) { throw '示例构建失败' }
./ej-texample/verify.ps1
```

已按[迁移指南](../SPRING_BOOT_4_MIGRATION.md)安装同批框架可跳过安装。切分支时换仓库并重新打包。[SCA 父 POM](ej-example-sca/template-service/pom.xml) 的 Boot 和 `easy4j.version` 与根 POM 保持一致。

[验证脚本](verify.ps1)核对版本与打包形式，使用回环地址、临时端口和内存库逐个启动。失败时关闭当前进程并中止，日志见 `ej-texample/target/verification-*/`。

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

隔离验证关闭外部注册发现、配置中心、Redis 和 Seata。联调前核对专用 [Nacos](ej-example-sca/template-service/config/config) 地址、凭据和 `template-service` 分组。已有网关路由也需迁至 `spring.cloud.gateway.server.webflux.routes`。订单 TCC 显式引入 `ej-spring-cloud-seata`。

权限示例用 HikariCP 避开 Druid 1.2.28 对 H2 标识列语法的拦截，其他数据库沿用原连接池。监控端独立初始化 HSQLDB 会话库。示例凭据、路径传密接口和本地库仅限隔离开发环境。
