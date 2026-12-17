# Java 17 集成测试

8 个 Maven 项目独立构建。用 JDK 17、Maven 3.9 在仓库根目录运行 PowerShell。按[升级指南](../.agents/skills/easy4j/references/boot4.md)隔离 Boot 3.5.16 同版本制品。已执行[主工程回归](../docs/boot42/phase4.ps1)的 `-Install` 可跳过安装。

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
| ej-nacos-server | 替换下载和启动组件，仅测入口。真实注册、配置和鉴权由主工程及生成工程联调 |

默认使用内存库与本机端口。手动联调前检查外部连接，独立应用见 [ej-texample](../ej-texample/README.md)。
