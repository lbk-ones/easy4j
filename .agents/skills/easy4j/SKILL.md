---
name: easy4j
description: 按项目实际依赖的 Easy4j 版本编写或维护 Java 应用代码。在选用 ej-pure 工具，或接入 Easy4j 数据库、缓存、RPC、配置时使用。
---

# Easy4j 应用开发

## 先确定可用的 API

1. 定位任务涉及的应用模块，查看该模块的构建文件、目录级约定、同类实现和测试。记录运行这项功能的构建 Profile、Java 版本和实际启用的组件。
2. 使用与应用日常构建一致的 Wrapper、Profile 和构建参数查看**目标模块解析后的版本**。版本以每个实际使用的构件为单位，Starter、BOM、父 POM 或文档示例中的版本只能帮助定位。在 Maven 多模块仓库可从根目录执行下面的命令。Gradle 按项目实际的子项目路径和配置执行，测试或运行时模块分别核对 `testCompileClasspath` 或 `runtimeClasspath`。

   ```text
   ./mvnw -pl :app-module -am dependency:tree "-Dincludes=io.github.lbk-ones:*"
   ./gradlew :app-module:dependencyInsight --dependency ej-pure --configuration compileClasspath
   ```

   将 `app-module`、`ej-pure` 替换为实际模块和构件。Windows 使用项目的 `mvnw.cmd` 或 `gradlew.bat`。Maven 输出包含多个模块时，查目标模块对应的依赖树。功能依赖由 Profile 控制时，沿用对应的 `-P` 参数。
3. 核对这次要调用的包名、签名、配置键和必要的运行条件。优先查目标应用已有且能编译的调用，以及实际构件对应的源码或 Javadoc。可用 `javap -public -classpath <构件JAR> <全限定类名>` 核对签名，再用对应源码、测试或调用点确认行为。同版本号的 JAR 与工作树内容有差异时，以目标模块编译实际加载的构件为准。Bean、自动配置和配置属性还要检查实际启动路径。
4. 按真实能力选实现。应用版本已有相同能力时，复用该版本的入口。缺少所需方法时，查同版本的等价 API、应用已有封装或 JDK 组合。确需依赖变更时，按任务范围说明所需构件、版本和影响。解析失败时优先核对已有调用及本地构件，交付时写明尚无法确认的版本或行为。

## 实现规则

- 通用工具优先使用 `ej-pure` 中语义相符的实现，业务逻辑沿用应用已有的服务、校验、错误码和持久层。核对空值、顺序、重复键、可变性、异常和线程安全。新代码使用目标版本可用的首选包名。
- 业务失败沿用应用的异常类型及错误码。使用 `CheckUtils` 时核对条件触发方向和对象判空规则。正常可继续执行的分支使用普通条件判断。
- 应用自行创建线程、执行器和停机钩子时，使用当前版本的 `Easy4jThreads`。第三方组件接管生命周期时，从它的扩展点传入线程工厂，保留池容量、线程属性和关闭语义。
- 框架 `easy4j.*` 配置查同版本 `EjSysProperties`、绑定逻辑和默认值。应用自有配置使用应用前缀及类型化绑定。认证、加密、凭证来源及协议沿用应用约定。
- 沿用目标模块的 Java 版本、命名、分层、异常、事务和编码约定。新写或修改的类、构造器和方法使用中文多行 Javadoc，逐项说明参数、返回值和调用方需要了解的异常。关键逻辑用中文多行块注释说明执行顺序、边界和资源责任。长参数列表及复杂链式调用换行。保留现有版权声明，按代码阅读和复用需要拆分方法。

## 按任务读取示例

示例以本仓 Easy4j 2.1.7 源码和 Java 17 为参考，选用前按上面的步骤核对目标模块。

| 任务 | 阅读 |
| --- | --- |
| 选集合、字符串、Bean、时间、校验等工具 | [常用工具](references/utilities.md) |
| 写查询、映射或数据库事务 | [数据库访问](references/database.md) |
| 接入登录、OAuth2 资源服务器、租户 RBAC 或权限管理界面 | [身份认证与授权](references/sauth.md) |
| 在业务事务中发布本地消息 | [本地消息表](references/local-message.md) |
| 读写或失效应用缓存，配置 `RedisCacheWithFallback` 降级查询 | [Redis 缓存](references/cache.md) |
| 导出接口或调用远端服务 | [RPC](references/rpc.md) |
| 注册、配置或排查 Quartz 定时任务 | [Job Skill](../job/SKILL.md) |
| 新增配置、读取框架配置或调整生效顺序 | [配置](references/configuration.md) |

## 验证和交付

- 运行目标模块的编译和相关测试。结合改动验证空值、失败场景和运行配置，例如事务回滚、缓存过期及失效、RPC 版本匹配或配置覆盖顺序。
- 说明实际复用的 Easy4j API、版本依据和验证结果。经团队确认的应用约定和已验证的应用示例放回应用仓库，供后续任务引用。
