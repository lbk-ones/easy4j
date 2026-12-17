# Java 17 集成测试

本目录独立构建，包含 8 个 Maven 项目。请先使用 JDK 17 和 Maven 3.9 把当前分支的框架安装到隔离仓库。不要与 Boot 3.5.16 的同版本 Easy4j 制品混用。详见[升级指南](../.agents/skills/easy4j/references/boot4.md)。

在仓库根目录使用 PowerShell 执行以下命令。若已运行过[主工程回归](../docs/boot42/phase4.ps1)的 `-Install` 模式，可跳过安装。

```powershell
$repo = "-Dmaven.repo.local=$PWD/target/phase2-repo"
mvn $repo -DskipTests install
mvn $repo -f ej-test/pom.xml -T 2 -fae verify
mvn $repo -f ej-test/pom.xml dependency:tree "-Dscope=runtime"
```

| 模块 | 默认验证范围 |
| --- | --- |
| ej-spring-boot-starter-test | H2、ORM、MyBatis XML、事务、异常及 MVC |
| ej-sca-spring-boot-starter-test | 经三个服务入口分别启动订单、库存、账户，检查账户页面 |
| ej-spring-boot-admin | 登录页、实例接口拒绝匿名访问、Basic 认证 |
| ej-nacos-server | 替换会下载并启动程序的组件，验证入口调用。实际的注册发现、配置加载及鉴权由主工程和生成工程联调覆盖 |

默认测试使用独立内存库和本机端口。手工入口可能连接外部服务，联调前先检查各自配置。示例工程和独立启动验证见 [ej-texample](../ej-texample/README.md)。
