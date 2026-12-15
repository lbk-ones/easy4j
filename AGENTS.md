# Easy4j 编码规范

本规范适用于仓库中的生产代码和测试代码。修改现有实现时，沿用所在模块的命名、排版和设计习惯，集中处理本次需求相关的代码。

涉及 Easy4j API 选用、应用集成或示例时，先读取 [Easy4j Skill](.agents/skills/easy4j/SKILL.md)。在应用模块中调用框架 API，以目标模块实际解析的版本和可用的组件为准。

## Easy4j Skill 同步维护

- **功能变更交付前必须检查对 Easy4j Skill 的影响。** 新增、变更或废弃公开 API，调整调用行为、配置键及默认值、模块启用方式或版本兼容规则时，核对 Skill 中的选用规则、版本说明和示例是否仍然准确。新增需要应用主动接入的常用能力时，检查是否应补充用法。
- 需要同步时，在同一次改动中更新 `.agents/skills/easy4j/` 内受影响的 `SKILL.md` 或 `references/`。修改示例后，按示例标注的版本核对 API，并验证涉及的编译或运行行为。内部重构等未影响应用使用方式和现有示例的改动可跳过 Skill 更新。

## 项目初始化器同步维护

- **功能变更交付前必须检查对 [项目初始化器](ej-modules/ej-initializr/README.md) 的影响。** 新增、调整或移除 Starter、模块依赖、功能开关、启动注解、配置默认值、兼容规则或示例 API 时，同步核对初始化器目录、模板、生成的 POM、配置和示例。涉及使用方式变化时在同一次改动中更新相关文件，生成受影响的项目并验证编译或启动。仅内部实现调整且生成结果不受影响时可跳过修改。

## 中文注释

- **类、方法、参数和关键逻辑必须有详细的中文多行注释。** 类、接口、构造器和方法使用多行 Javadoc（`/** ... */`），方法体内的说明使用多行块注释（`/* ... */`）。分行书写开头、正文和结束标记。简短说明同样采用多行格式，统一使用块注释形式。
- **类和接口**说明职责、典型使用场景和职责边界。涉及状态、并发或资源时，写清生命周期、线程使用方式和资源释放责任。
- **方法和构造器**说明用途、调用条件、主要行为及副作用。公开方法和私有方法都应补齐。覆写方法说明本实现的行为及与通用契约相关的差异。
- **参数**逐项使用 `@param` 说明含义和用途，包括泛型参数。按实际行为说明可空性、默认值、单位、取值范围或关联约束。有返回值的方法用 `@return` 说明结果及特殊值，使用 `@throws` 说明调用方需要了解的异常触发条件。
- **关键逻辑**就近说明规则来源、执行顺序和边界条件。重点覆盖复杂分支、兼容处理、事务和并发边界、失败恢复及资源释放。测试注释说明要复现的场景和要验证的行为。
- 修改代码时同步更新相关注释，把受影响的英文说明改为中文多行注释。说明代码背后的原因和约束，省略逐行复述。保留许可证和版权声明原文。
- 代码要换行格式化，如果参数很多或者链式参数赋值很多则需要换行，好阅读

## 复用项目已有实现

- 编写工具方法或引入工具依赖前，先检查 `ej-pure` 中的实现和仓库内的调用示例。模型、业务校验、SPI 和方言按职责查找并复用已有实现。
- 复用前核对空值、集合顺序、异常、可变性和线程安全等行为。已有实现需要补充能力时，评估对原有调用方的影响，再决定扩展原实现还是在当前模块内实现。
- 公共能力放在能被相关模块自然依赖的位置。仅服务于当前功能的逻辑就近保留，公共工具类和新依赖应有明确用途。

## 线程与配置

- 项目自行创建线程、线程工厂、执行器、定时执行器和 JVM 停机钩子时，统一使用 `ej-pure` 的 `Easy4jThreads`。第三方组件需要接管线程生命周期时，应通过其扩展接口传入统一工具提供的线程工厂。迁移时保留适用的平台线程约束、守护属性和关闭语义。
- 所有 `easy4j.*` 配置统一由 `ej-base` 的 `EjSysProperties` 及其配置子对象定义、绑定并提供默认值。模块从统一配置读取属性，按需要转换成运行时模型。已有配置键、兼容别名以及启动阶段的生效行为应随配置一起维护。

## 数据库访问与自动建表

- **内部模块涉及数据库操作或自动建表时，必须引入 `ej-db-access`。** 数据库读写使用该模块提供的 ORM 框架，自动建表使用 `DynamicDDL`。

## 公共工具

- **新增或修改的代码需要公共工具时，统一使用 `ej-pure` 中行为相符的工具类。** 选用前核对空值、顺序、重复键、可变性、异常和线程安全约定。对 `ej-pure` 中已有的等价能力，直接调用对应方法。
- 模块源码与代码生成模板从 `io.github.lbkones.pure` 的职责子包导入通用工具，从 `io.github.lbkones.pure.crypto` 导入密码学工具。Hutool 和 Jodd 的版本仅在 Maven `dependencyManagement` 中维护。
- 有新旧包名入口的工具使用新包名导入。旧包名入口用于已有源码兼容。`TypeUtil` 和 `TypeUtils` 的转换与泛型解析使用 `Convert`，`RegexEscapeUtils` 的正则转义使用 `StrUtil.escapeRegex`，常用字符串常量使用 `SP`。
- **按可读性决定是否提取常量。** 含义和单位能从当前代码直接看懂的字面量可以就地使用，例如集合判空中的 `0`、计数递增的 `1`，以及测试中的示例数据。固定值的业务含义难以从上下文判断，或同一规则需要在多处同步维护时，提取具名常量。常量优先定义在使用处附近，模块内共用的留在所属模块，确需跨模块共用的定义在 `io.github.lbkones.pure.system.SysConstant` 中。
- 现有工具需要补充能力时，在 `ej-pure` 中扩展职责相符的工具类，并保持原有调用行为。确有跨模块复用需求的新通用工具也放在 `ej-pure`，框架适配和模块特有的业务规则由所属模块维护。
- 需要 Easy4j 业务错误码、异常类型或对象字段校验时，复用 `easy4j.infra.common.header.CheckUtils`。按语义选用 `notNull`、`checkParamNotNull`、`checkByLambda`、`checkTrue` 等方法，并提供能定位问题的参数名或业务错误码。允许继续执行的正常分支沿用普通条件判断。

### 常用工具

通用工具的包名以 `io.github.lbkones.pure` 开头，按子包职责导入。集合使用 `collection`，Bean、反射和类型转换使用 `bean`，日期时间使用 `time`，树工具使用 `tree`，系统与 SPI 使用 `system`，Spring 容器使用 `spring`。完整包列表见 [ej-pure 模块说明](ej-modules/ej-pure/readme.md)。

| 用途 | 工具类 | 常用入口 |
| --- | --- | --- |
| 集合与 Stream | `ListTs`、`Lists` | `asStream`、`filter`、`groupBy`、`toMap`、`distinct`、`splitCollection`。从 Guava 迁移时可使用 `Lists` 的原方法名 |
| 映射 | `MapUtil`、`Maps` | `newHashMap`、`get`、`filter`、`difference`。从 Guava 迁移时可使用 `Maps` 的工厂、索引、筛选及转换方法 |
| 集合运算 | `SetUtil`、`Sets` | `SetUtil` 提供可修改集合与运算副本，`Sets` 提供 Guava 风格的工厂、实时运算和筛选视图 |
| 树构建与查询 | `TreeUtil`、`TreeNodeConfig` | `build`、`buildSingle`、`getNode`、`walk`、`filter`、`toMap` |
| 对象判空与比较 | `ObjectUtil` | `isEmpty`、`defaultIfNull`、`defaultIfBlank`、`equal`、`deepEquals` |
| 数值校验与运算 | `NumberUtil` | `isInteger`、`isLong`、`isNumber`、`toBigDecimal`、`add`、`div`、`round` |
| 日期、时间与时钟 | `DateUtil`、`LocalDateTimeUtil`、`SystemClock` | 传统日期及 Java 时间类型的解析、格式化和边界计算，墙钟时间使用 `now`，计算耗时使用 `nanoTime` |
| 参数断言与数组 | `core.Assert`、`ArrayUtil` | 通用状态与参数断言，数组判空、查找、追加及拼接 |
| Spring 容器 | `SpringUtil` | 注册后按名称或类型查找 Bean、读取属性及发布事件 |
| SQL 标识符 | `Wrapper` | 按方言定界限定名称，查询值继续使用参数绑定 |
| 弱引用缓存与多值模型 | `WeakKeyValueConcurrentMap`、`TupleUtil` | 自动清理可重建缓存条目，创建只读异构元组 |
| 方法引用元数据 | `LambdaUtil` | `resolve`、`getMethodName`、`getFieldName` |
| 网络和运行环境 | `NetUtil`、`SystemUtil` | 本机地址、IPv4 与 CIDR 运算，读取 JVM 和系统信息 |
| 字符串 | `StrUtil`、`NamingCase` | 空白判断、`splitLiteral` 字面拆分、`joinNonNull` 跳过空元素拼接、`escapeRegex` 正则转义、驼峰与下划线命名转换 |
| Bean 拷贝与映射 | `BeanUtil` | `copyProperties`、`copyList`、`beanToMap`。空值、覆盖和排除规则通过 `BeanUtil.CopyOptions` 指定 |
| 类型转换、编码与泛型解析 | `Convert`、`TypeReference` | 目标类型优先的 `convert`、`convertQuietly`、`toList`、`toMap`、`getClassFromType`、`hexToBytes` 及中文金额转换 |
| 反射 | `ReflectUtil` | `getField`、`getFieldValue`、`setFieldValue`、`getMethod`、`invoke`、`newInstance` |
| HTTP 请求 | `HttpUtil` | `get`、`post`、`createRequest`、`downloadFile`、`toParams`、`decodeParams` |
| 输入输出与 JDBC | `IoUtil`、`JdbcResultUtil`、`JdbcUrlUtil` | 读取 UTF-8、复制字节流、按行映射结果集、识别 JDBC 驱动 |
| 日志与 SPI | `LogUtil`、`ExceptionUtil`、`ServiceLoaderUtil` | `compact` 格式化日志、`getStackTraceInfo` 输出异常堆栈、`loadList` 复用 SPI 发现结果、`clearCache` 清除发现缓存 |
| 密码学 | `io.github.lbkones.pure.crypto.SecureUtil`、`DigestUtil`、`KeyUtil`、`SmUtil`（同属 `io.github.lbkones.pure.crypto`） | AES-GCM、ChaCha20-Poly1305、RSA-OAEP、签名、HMAC、摘要、密钥导入导出及可选 BC 国密算法 |
| 常量 | `SP`、`SysConstant` | 分隔符、字符集名称、文件后缀、已有配置键名和请求头名称。配置绑定及默认值由 `EjSysProperties` 维护 |
| 线程、队列与延时任务 | `Easy4jThreads`、`NamedThreadFactory`、`MonitoredBlockingQueue`、`easy4j.infra.common.utils.delay.DelayExecutor` | 创建线程和执行器、提供命名平台线程工厂、登记 JVM 停机钩子、读取队列指标、提交延时任务 |
| 配置格式与包扫描 | `ConfigFormatDetector`、`PackageScanner` | `detect` 推断配置格式、`scanPackage` 扫描类型、`scanPackageForClassName` 只收集类名 |
| 计时与对象注册 | `EStopWatch`、`ObjectHolder` | `startTask`、`step`、`prettyPrint`、按键或类型注册和查找对象 |
| 进程与类型识别 | `easy4j.infra.common.shell.ShellExecutor`、`easy4j.infra.common.enums.DbType`、`easy4j.infra.common.utils.servletmvc.MimeType` | 执行本地命令、识别数据库类型、按文件后缀或 Content-Type 查找 MIME 类型 |

## 方法拆分与抽象

- **方法拆分必须有实际收益。** 拆分应当消除重复业务规则、降低复杂分支的阅读成本、隔离明确的职责或副作用，或者让独立逻辑能被直接验证。
- 优先保留连续且容易理解的主流程。抽取的方法应能用具体名称概括一段完整行为，输入和输出清晰。拆分后如果需要多次跳转、传递大量临时变量或回头查找状态变化，重新评估拆分方式。
- 避免为了缩短方法行数、满足形式上的单一职责或预留未来扩展而增加转发方法、通用工具类或抽象层。实现存在明确复用或变化需求时，再选择适合的接口和扩展点。

## 命名与流程

- 类、方法、字段和变量使用能表达业务含义的名称。布尔值表达明确条件，状态与选项较多时使用已有枚举或有意义的类型。
- 主流程按实际执行顺序组织。边界条件适合提前返回时就近处理，减少嵌套。复杂判断可以使用可读的命名变量，避免堆叠三元表达式、过长的链式调用或难以定位副作用的表达式。
- 在操作入口明确输入、空值和错误处理规则。保持异常上下文，明确连接、流等资源的持有者和释放时机。修改写入逻辑时按需要检查事务、异常中断、重试和并发情况下的数据一致性。

## 兼容性与验证

- 保持现有公开接口、配置默认值和调用行为，按需求处理明确的兼容性变更。改动前检查调用方，改动后通过正常调用入口验证。
- 遵循模块的 Java 版本和编码配置，以仓库的 Java 17 和 UTF-8 基线为准。将修改控制在相关代码范围内。
- 修复缺陷时补充能复现原问题的回归用例，优先复用现有测试环境和夹具。验证与改动相关的正常、边界及失败场景，记录实际测试结果。
