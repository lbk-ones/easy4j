# Easy4j 工具速查

通用工具的包名以 `io.github.lbkones.pure` 开头，按子包职责导入。集合使用 `collection`，Bean、反射和类型转换使用 `bean`，日期时间使用 `time`，树工具使用 `tree`，系统与 SPI 使用 `system`，Spring 容器使用 `spring`。完整包列表见 [ej-pure 模块说明](../../../../ej-modules/ej-pure/readme.md)。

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
