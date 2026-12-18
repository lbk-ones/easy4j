---
name: easy4j
description: 按项目实际依赖的 Easy4j 版本编写或维护 Java 应用。用于业务包分层、EasyResult 接口、ej-webmvc 全局异常处理与校验、中英文 i18n、Lombok 和 OpenAPI 3 模型、ej-db-access Mapper 与联表查询、MapStruct 对象映射，以及 ej-pure、缓存、RPC、Dubbo 3、Nacos 配置中心、Sentinel 和 ej-encryption 接口加解密与脱敏。
---

# Easy4j 应用开发

## 先确定可用的 API

1. 查看目标模块的目录约定、构建文件、同类调用和测试。沿用实际 Java 版本、Wrapper、Profile 和构建参数，逐个核对所用构件的解析版本。父 POM、BOM 和 Starter 版本仅供定位。
2. Maven 查看目标模块的依赖树，Gradle 按编译、测试或运行场景选对应配置。替换模块名和构件名，Windows 使用 mvnw.cmd 或 gradlew.bat。

   ```text
   ./mvnw -pl :app-module -am dependency:tree "-Dincludes=io.github.lbk-ones:*"
   ./gradlew :app-module:dependencyInsight --dependency ej-pure --configuration compileClasspath
   ```

3. 以编译实际加载的构件为准。查对应源码、测试或 Javadoc，必要时用 javap -public 核实签名。沿启动路径确认 Bean、配置绑定和默认值。缺少能力时依次查同版本等价 API、应用封装和 JDK 组合。解析失败时查本地构件与已有调用，说明未确认项。确需变更依赖时说明构件、版本和影响。

## 按改动应用约束

- 业务包沿用项目分层，持久层放 mapper，对象映射放 mapstruct。普通访问器优先用 Lombok。ControllerReq、实体和返回模型（含 DTO、VO、分页记录）各用独立文件的顶层 public class，使用 Lombok，类和字段加 OpenAPI 3 的 @Schema，禁用 record 和内部类。
- Controller 只包装一次 EasyResult.ok(data)，无数据用 `EasyResult<Void>` 和 EasyResult.ok(null)。Service 返回业务结果。增删改同时加 @WebIdempotent 和 @RequestLog，查询按需记日志。核对幂等存储，关闭自动建表时数据库幂等、请求日志和操作日志跳过，Redis 幂等仍生效。
- 启用 Sentinel 时，所有增删改查（含详情、分页）加 @SentinelResource，value 使用接口最终名称，与流控规则一致。
- 用户提示、异常和校验使用稳定业务码或消息键，同步维护 zh_CN 和 en_US。沿用应用异常与错误码。Servlet MVC 用 CheckUtils 或 EasyException.wrap 传递消息键和可公开参数，核对断言方向和空值语义。正常分支用条件判断，避免向客户端返回含堆栈的 EasyResult.error(Throwable)。
- ej-db-access 优先用 @OrmMapperScan 和继承 `IDBAccessBase<T>` 的 Mapper。版本支持时接口继承 `IService<T>`，实现继承 `ServiceImpl<M, T>`，构造器注入 Mapper。复杂联表必须用 SqlWrapper 配合 queryJoin、queryPageJoin 或 queryMapJoin，禁止普通 query、@OrmQuery 手写联表或逐行查库替代。
- 类间映射用 MapStruct 的 @Mapper(uses = {TransferMapper.class}) 复用 ej-mapstruct 转换。只有映射无法表达时才用 BeanUtil，并说明限制。
- 3.0.0 源码的 Java 包按模块坐标生成，`io.github.lbk-ones:ej-db-access` 对应 `io.github.lbkones.dbaccess`。长模块按[包名约定](../../../README.md#java-包名)缩写。工具类只从 `io.github.lbkones.pure` 的职责子包导入。
- 优先复用目标版本 ej-pure 首选包，核对空值、顺序、重复键、可变性、异常和线程安全。用 Easy4jThreads 创建线程、执行器和停机钩子，第三方通过扩展点接入线程工厂，保留容量、属性和关闭语义。
- easy4j.* 查对应版本 EjSysProperties。应用配置用自有前缀和类型化绑定。认证、加密、凭据和协议沿用应用约定。
- 沿用模块命名、事务、编码与版权声明。类型在顶部 import，必要时才用全限定名。类、构造器和方法用中文多行 Javadoc 说明参数、返回值和异常。关键逻辑用中文多行块注释说明顺序、边界与资源责任。长参数和复杂链式调用换行。

## 按任务读取示例

示例以本仓 Easy4j 3.0.0 迁移分支、Spring Boot 4.2.0 和 Java 17 为参考，选用前按上面的步骤核对目标模块。

| 任务 | 阅读 |
| --- | --- |
| 升级 Boot 3.5 应用、核对九个 Starter、生成包依赖和回退 | [Spring Boot 4 升级指南](references/boot4.md) |
| 从控制台新建工程、选择 Starter 和模板、独立启动项目初始化器 | [项目初始化器](../../../ej-modules/ej-initializr/README.md) |
| 编写 AppApplication、选择启动注解、启用可选组件 | [应用启动](references/startup.md) |
| 新建业务包、编写增删改查接口、使用 ControllerReq、幂等和请求日志、MapStruct 或 i18n | [应用包结构和接口模板](references/application.md) |
| 接入 ej-webmvc 全局异常处理、定位业务码丢失、处理参数校验或排查语言回退 | [全局异常处理与校验](references/webmvc.md) |
| 编写 ORM Mapper、单表读写、复杂联表或数据库事务 | [数据库访问](references/database.md) |
| 选集合、字符串、时间、校验等工具，或处理运行期动态属性拷贝 | [工具速查](references/tool-index.md) · [用法](references/utilities.md) |
| 多存储、托管文件、固定地址或 MinIO | [文件存储](references/configuration.md#文件存储) |
| 接入登录、OAuth2 单点登录与内省、租户 RBAC 或权限管理界面 | [身份认证与授权](references/sauth.md) |
| 在业务事务中发布本地消息 | [本地消息表](references/local-message.md) |
| 读写或失效应用缓存，配置 `RedisCacheWithFallback` 降级查询 | [Redis 缓存](references/cache.md) |
| 导出接口或调用远端服务 | [RPC](references/rpc.md) |
| 注册或查询跨模块组件，处理请求线程数据与 TTL 传递 | [ej-context 上下文](../../../ej-modules/ej-context/README.md) |
| 接入 ej-encryption、配置 RSA、排除接口或使用 `@MaskField` | [接口加解密与字段脱敏](references/encryption.md) |
| 接入 Dubbo 3、Nacos 注册发现、配置订阅或 Sentinel | [DNS 体系](../../../ej-modules/ej-dns/README.md) · [Dubbo Starter](../../../ej-starter/dubbo3-spring-boot-starter/README.md) |
| 在 Dubbo 3 调用中接入 Seata、传递 XID 或验证 TCC | [手动引入 ej-seata-dubbo3](../../../ej-modules/ej-dns/ej-seata-dubbo3/README.md) |
| 定时任务、分片、补跑、Worker 与执行历史 | [Job Skill](../job/SKILL.md) |
| 新增配置、读取框架配置或调整生效顺序 | [配置](references/configuration.md) |

## 验证和交付

编译目标模块并运行相关测试，覆盖边界、失败路径和实际配置。说明复用的 API、版本依据和验证结果。团队确认的应用约定与已验证示例放回应用仓库。
