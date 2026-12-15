---
name: easy4j
description: 按项目实际依赖的 Easy4j 版本编写或维护 Java 应用。用于业务包分层、EasyResult 接口、ej-webmvc 全局异常处理与校验、中英文 i18n、Lombok 和 OpenAPI 3 模型、ej-db-access Mapper 与联表查询、MapStruct 对象映射，以及 ej-pure、缓存、RPC、Dubbo 3、Nacos 配置中心、Sentinel 和 ej-encryption 接口加解密与脱敏。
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

- 新增业务功能先按[应用包结构和接口模板](references/application.md)确定文件位置。根包下按职责分层，沿用目标项目已有包名。持久层接口放 `mapper`，对象映射放 `mapstruct`。
- 对外业务 HTTP 接口统一返回 `easy4j.infra.common.header.EasyResult<T>`。Controller 用 `EasyResult.ok(data)` 包装一次，成功无数据用 `EasyResult<Void>` 和 `EasyResult.ok(null)`。Service 返回业务结果，沿用统一异常处理。
- 新增、修改、删除接口的方法同时标注 `easy4j.module.idempotent.WebIdempotent` 和 `easy4j.infra.log.RequestLog`。查询接口按需记录日志。核对幂等存储和[自动建表开关](references/configuration.md#关闭自动建表和后台轮询)。关闭自动建表时，数据库幂等、请求日志和操作日志跳过，Redis 幂等仍生效。
- 使用 Sentinel 限流时，[增删改查接口](references/application.md#增删改查接口)都要加 `@SentinelResource(value = "接口最终名称")`，包括详情和分页。按接口定稿后的名称填写 `value`，和流控规则中的资源名保持一致。
- 普通 getter 和 setter 优先交给 Lombok 的 `@Getter`、`@Setter` 生成。`ControllerReq`、数据库实体和接口返回模型（含 DTO、VO、分页记录）必须各自使用独立文件中的顶层 `public class`，使用 Lombok，并在类和字段上标注 OpenAPI 3.0 的 `io.swagger.v3.oas.annotations.media.Schema`。这些模型禁用 `record` 和内部类，其他类型按用途选择。
- 面向用户的业务提示、异常和校验消息必须支持 [i18n](references/application.md#中英文国际化)。默认只维护简体中文 `zh_CN` 和美式英文 `en_US`。使用稳定的业务码或消息键，同步维护双语资源，避免在代码中写死提示语。
- 使用 `ej-db-access` 时优先通过 `@OrmMapperScan` 注册继承 `IDBAccessBase<实体>` 的 Mapper。目标构件支持时，业务接口继承 `easy4j.infra.dbaccess.orm.base.IService<T>`，实现继承同包的 `ServiceImpl<M, T>`，通过构造器传入具体 Mapper。复杂联表必须用 `SqlWrapper` 配合 `queryJoin`、`queryPageJoin` 或 `queryMapJoin`。不要用普通 `query`、`@OrmQuery` 手写联表 SQL 或逐行查库替代。签名及旧版本接入见[数据库访问](references/database.md)。
- 类之间的拷贝优先使用 MapStruct。[MapperStruct](references/application.md#对象映射) 使用 `@Mapper(uses = {TransferMapper.class})`，复用 `ej-mapstruct` 的 `easy4j.module.mapstruct.TransferMapper` 预置转换。只有 MapStruct 无法表达所需映射时，才使用 `io.github.lbkones.pure.bean.BeanUtil`，并说明具体限制。
- 通用工具优先使用 `ej-pure` 中语义相符的实现，业务逻辑沿用应用已有的服务、校验、错误码和持久层。核对空值、顺序、重复键、可变性、异常和线程安全。新代码使用目标版本可用的首选包名。
- 业务失败沿用应用的异常类型及错误码。Servlet MVC 接口按[全局异常处理与校验](references/webmvc.md)使用 `CheckUtils` 或 `EasyException.wrap` 传递消息键和可公开参数。核对条件触发方向和对象判空规则。正常可继续执行的分支使用普通条件判断。避免将带堆栈的 `EasyResult.error(Throwable)` 直接返回给客户端。
- 应用自行创建线程、执行器和停机钩子时，使用当前版本的 `Easy4jThreads`。第三方组件接管生命周期时，从它的扩展点传入线程工厂，保留池容量、线程属性和关闭语义。
- 框架 `easy4j.*` 配置查同版本 `EjSysProperties`、绑定逻辑和默认值。应用自有配置使用应用前缀及类型化绑定。认证、加密、凭证来源及协议沿用应用约定。
- 沿用目标模块的 Java 版本、命名、分层、异常、事务和编码约定。新写或修改的类、构造器和方法使用中文多行 Javadoc，逐项说明参数、返回值和调用方需要了解的异常。关键逻辑用中文多行块注释说明执行顺序、边界和资源责任。长参数列表及复杂链式调用换行。保留现有版权声明，按代码阅读和复用需要拆分方法。

## 按任务读取示例

示例以本仓 Easy4j 2.1.7 源码和 Java 17 为参考，选用前按上面的步骤核对目标模块。

| 任务 | 阅读 |
| --- | --- |
| 从控制台新建工程、选择 Starter 和模板、独立启动项目初始化器 | [项目初始化器](../../../ej-modules/ej-initializr/README.md) |
| 编写 AppApplication、选择启动注解、启用可选组件 | [应用启动](references/startup.md) |
| 新建业务包、编写增删改查接口、使用 ControllerReq、幂等和请求日志、MapStruct 或 i18n | [应用包结构和接口模板](references/application.md) |
| 接入 ej-webmvc 全局异常处理、定位业务码丢失、处理参数校验或排查语言回退 | [全局异常处理与校验](references/webmvc.md) |
| 编写 ORM Mapper、单表读写、复杂联表或数据库事务 | [数据库访问](references/database.md) |
| 选集合、字符串、时间、校验等工具，或处理运行期动态属性拷贝 | [常用工具](references/utilities.md) |
| 接入登录、OAuth2 资源服务器、租户 RBAC 或权限管理界面 | [身份认证与授权](references/sauth.md) |
| 在业务事务中发布本地消息 | [本地消息表](references/local-message.md) |
| 读写或失效应用缓存，配置 `RedisCacheWithFallback` 降级查询 | [Redis 缓存](references/cache.md) |
| 导出接口或调用远端服务 | [RPC](references/rpc.md) |
| 注册或查询跨模块组件，处理请求线程数据与 TTL 传递 | [ej-context 上下文](../../../ej-modules/ej-context/README.md) |
| 接入 ej-encryption、配置 RSA、排除接口或使用 `@MaskField` | [接口加解密与字段脱敏](references/encryption.md) |
| 接入 Dubbo 3、Nacos 注册发现、配置订阅或 Sentinel | [DNS 体系](../../../ej-modules/ej-dns/README.md) · [Dubbo Starter](../../../ej-starter/dubbo3-spring-boot-starter/README.md) |
| 在 Dubbo 3 调用中接入 Seata、传递 XID 或验证 TCC | [手动引入 ej-seata-dubbo3](../../../ej-modules/ej-dns/ej-seata-dubbo3/README.md) |
| 配置定时任务初始化延时、分片算法与批次治理、S3 全桶分片与断点续扫、单片补跑、动态拆分、启动读表、按 Handler 分发、Worker 节点和任务历史 | [Job Skill](../job/SKILL.md) |
| 新增配置、读取框架配置或调整生效顺序 | [配置](references/configuration.md) |

## 验证和交付

- 运行目标模块的编译和相关测试。结合改动验证空值、失败场景和运行配置，例如事务回滚、缓存过期及失效、RPC 版本匹配或配置覆盖顺序。
- 说明实际复用的 Easy4j API、版本依据和验证结果。经团队确认的应用约定和已验证的应用示例放回应用仓库，供后续任务引用。
