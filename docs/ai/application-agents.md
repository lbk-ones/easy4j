# Easy4j 应用编码约定

适用于应用源码、测试和自有生成模板。先查相邻实现、调用方和测试，沿用包结构、契约、命名与排版，只改需求涉及的内容。

## 开始前确认应用环境

1. 涉及 Easy4j 时先读 `.agents/skills/easy4j/SKILL.md` 及相关示例。
2. 按应用的构建命令、Profile 和参数，逐模块确认 Java、编码、实际解析的 Easy4j 构件和已启用组件。父 POM、BOM 与示例版本只供定位。
3. 用目标源码、JAR 或已编译调用核对 API。检查 Spring 入口、扫描范围、Bean 条件和配置来源。缺功能先找同版本等价 API 或应用封装，改依赖时说明原因与兼容影响。

## 中文注释与排版

- 新增或修改的类、接口、构造器和方法（含私有和覆写）写中文多行 Javadoc。关键逻辑用中文多行块注释。起止标记各占一行。
- 类写职责、场景与边界。有共享状态、并发或资源时说明生命周期、线程和释放责任。
- 方法写调用条件、行为、副作用与覆写差异。`@param` 逐项说明参数和泛型，按需标注可空性、默认值、单位、范围和约束。`@return` 写返回值及特殊结果，`@throws` 写异常和触发条件。
- 关键处解释规则来源、顺序、兼容、事务边界和失败恢复。测试写复现场景与预期。受影响的英文说明同步改为中文多行注释，保留版权和许可证原文。
- 长参数、复杂条件和链式调用按逻辑换行并对齐。

## 命名、流程与方法拆分

- 名称体现业务含义，布尔值表达明确条件，多状态优先用已有枚举或领域类型。
- 入口说明必填项、空值和失败处理。主流程按业务顺序组织，边界尽早返回。用具名变量替代深层嵌套和连续三元表达式。
- 仅为去重、简化分支、隔离副作用或独立验证拆分方法。避免纯转发和跨方法传递大量临时状态。

## 应用分层与接口

- Controller 接收、校验并响应。Service 管业务、权限和事务。Mapper 管持久化与查询。数据库接口放 `mapper`，转换器放 `mapstruct`。
- HTTP 业务接口返回 `EasyResult<T>`。Service 返回业务结果，Controller 只包装一次 `EasyResult.ok(data)`。无数据用 `EasyResult<Void>` 和 `EasyResult.ok(null)`。文件流与已有外部协议沿用原契约。
- 增删改同时加 `@WebIdempotent`、`@RequestLog`，核对拦截器、键、存储与日志开关。完成后仍须防重时校验业务唯一键并加唯一约束。Easy4j 3.0.0 关闭自动建表（`easy4j.disabled.db.autoddl=true`）会跳过数据库幂等、请求和操作日志，Redis 幂等仍生效。
- 启用 Sentinel 时，所有增删改查（含详情、分页）加 `@SentinelResource`。`value` 用接口最终名称，与流控规则一致。
- `ControllerReq`、实体和返回模型（DTO、VO、分页记录）各用独立文件的顶层 `public class`，禁用 `record` 和内部类。使用 Lombok，优先 `@Getter`、`@Setter`，保留只读和自定义逻辑。类和字段加 OpenAPI 3 的 `@Schema`。
- `MapperStruct` 用 `@Mapper(uses = {TransferMapper.class})` 复用 `io.github.lbkones.mapstruct.TransferMapper`。MapStruct 无法表达时才用 `BeanUtil`。限制读写字段，区分未传与清空，禁止请求覆盖主键、租户、版本和审计字段。
- 沿用应用异常与业务码。核对 `CheckUtils` 的断言方向，`checkTrue` 接收失败条件。正常分支用普通判断。提示、异常和校验使用稳定消息键，默认维护 `zh_CN`、`en_US`，键和参数一致。

## 持久化与事务

- 先确认持久层与数据源。`ej-db-access` 优先用 `@OrmMapperScan` 注册继承 `IDBAccessBase<T>` 的 Mapper。版本支持时接口继承 `io.github.lbkones.dbaccess.orm.base.IService<T>`，实现继承同包 `ServiceImpl<M, T>`，构造器注入 Mapper。旧版沿用可用入口。
- 复杂联表用 `SqlWrapper` 配合 `queryJoin`、`queryPageJoin` 或 `queryMapJoin`。值用参数绑定，动态字段和排序用服务端白名单。逐表核对租户、权限、逻辑删除，分页确保排序稳定和计数正确。
- 原子操作在业务入口声明事务，确保经过 Spring 代理，事务管理器与 Mapper 共用数据源。更新、删除前查范围，写后查行数。覆盖并发、回滚和重试，防止重复写入或覆盖他人修改。

## 复用与公共工具

先查应用现有实现和目标版本 `ej-pure`。核对空值、顺序、重复键、可变性、异常和线程安全，等价时直接复用。专用逻辑就近保留，有复用需求再提取。源码与模板使用目标版本首选包，`io.github.lbkones.pure` 按职责导入子包。

| 用途 | 优先选用 |
| --- | --- |
| 集合、分组、索引与去重 | `ListTs`、`Lists`、`MapUtil`、`Maps`、`SetUtil`、`Sets` |
| 字符串、命名转换与常量 | `StrUtil`、`NamingCase`、`SP`，正则转义用 `StrUtil.escapeRegex` |
| 判空、比较与数值处理 | `ObjectUtil`、`NumberUtil`、`ArrayUtil` |
| 类型转换、泛型与反射 | `Convert`、`TypeReference`、`ReflectUtil`、`LambdaUtil` |
| 日期、时间与耗时 | `DateUtil`、`LocalDateTimeUtil`、`SystemClock`，计算耗时使用单调时钟 |
| 输入输出、网络与日志 | `IoUtil`、`NetUtil`、`HttpUtil`、`LogUtil`、`ExceptionUtil` |

## 线程、资源与配置

- 自建线程、线程工厂、执行器、定时执行器和 JVM 停机钩子统一用 `Easy4jThreads`。第三方托管时通过扩展点传入线程工厂，保留平台线程、守护属性、容量和关闭语义。
- 创建方在正常和异常路径释放资源，共享资源由容器关闭。保留异常原因和业务上下文，日志不得泄露凭据与敏感数据。
- `easy4j.*` 核对 `EjSysProperties`、绑定、默认值和生效时机。应用配置用业务前缀与类型化绑定，沿用配置来源、覆盖顺序和凭据管理方式。

## 兼容性与验证

- 保持接口、响应字段、错误码、默认值和行为。明确变更契约时核对调用方并说明影响。
- 复用测试环境和夹具，修复缺陷补回归。走正常入口覆盖成功、边界和失败场景，按需验证中英文、权限、防重、回滚、分页与配置覆盖。
- 按项目命令编译并测试受影响模块，说明结果、未测项和原因。团队确认的约定、入口、命令和示例位置写入对应 `AGENTS.md`。
