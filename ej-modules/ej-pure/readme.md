# ej-pure

工具主要基于 JDK，使用 SLF4J API，日志实现由应用选择。

## 工具包

3.0.0 仅提供 `io.github.lbkones.pure` 下的工具。泛型提取直接使用 `bean.Convert`，正则转义使用 `text.StrUtil.escapeRegex`。

| 子包 | 常用工具 |
| --- | --- |
| `bean` | `BeanUtil`、`ReflectUtil`、`Convert`、`LambdaUtil` |
| `collection` | `ListTs`、`Lists`、`MapUtil`、`Maps`、`SetUtil`、`Sets`、`ArrayUtil`、`TupleUtil` |
| `concurrent` | `Easy4jThreads`、`NamedThreadFactory`、`DelayExecutor`、`DelayTaskExecutor`、`TaskRunner`、`ObjectHolder`、`MonitoredBlockingQueue` |
| `core` | `Assert`、`ObjectUtil`、`ExceptionUtil`、`LogUtil`、`BusCode`、`Desc`、`ExceptionList` |
| `io` | `IoUtil`、`ConfigFormatDetector`、`MimeType` |
| `jdbc` | `DbType`、`SqlType`、`JdbcResultUtil`、`Wrapper` |
| `math` | `NumberUtil`、`RandomUtil`、`Snowflake` |
| `net` | `ConnectionString`、`HttpUtil`、`NetUtil` |
| `shell` | `ShellExecutor`、`AbstractShell` |
| `spring` | `SpringUtil`、`EnableSpringUtil` |
| `system` | `SystemUtil`、`ServiceLoaderUtil`、`PackageScanner` |
| `text` | `StrUtil`、`NamingCase`、`PinyinUtil`、`SP` |
| `time` | `DateUtil`、`LocalDateTimeUtil`、`SystemClock`、`EStopWatch` |
| `tree` | `TreeUtil`、`Tree`、`TreeNode`、`TreeNodeConfig` |

`TreeUtil.build` 构建森林，`buildSingle` 添加虚拟根，`Tree.toMap` 输出层级映射。同权重保留顺序，重复 ID 或环报错，缺父节点的分支不进入森林。

`ServiceLoaderUtil.loadList` 按类型与类加载器缓存发现结果，按 JDK 规则实例化，每次返回独立列表。插件更新后用 `clearCache` 触发下次重新发现。

## 连接字符串

`io.github.lbkones.pure.net.ConnectionString` 可脱离 Spring 使用。结果含 `url()`、`username()`、`password()`。`host()` 与 `port(默认端口)` 返回首个节点信息。

```java
ConnectionString db = ConnectionString.parse("jdbc:h2:mem:demo@sa:");
ConnectionString cache = ConnectionString.parse("cache:6379@:p@ss:word");
```

上例数据库密码是空串，缓存没有用户名，密码为 `p@ss:word`。省略密码时返回 `null`。可用 `withDefaults(username, password)` 补齐缺失的分项。详见[中间件连接简写指南](../../docs/connections.md)。

## JDBC 数据库识别

`io.github.lbkones.pure.jdbc.SqlType.resolve` 仅依赖 JDK 与本模块，离线解析产品、驱动和校验语句。实际连接须引入 JDBC 驱动。

```java
import io.github.lbkones.pure.jdbc.SqlType;

SqlType database = SqlType.resolve("jdbc:as400://db");
String product = database.dbType().getDb();
String driver = database.driverClassName();
String query = database.validationQuery();
```

上例识别为 `db2` 和 `com.ibm.as400.access.AS400JDBCDriver`。按产品名反查只能得到默认驱动。`tc`、`aws-wrapper`、`jtds` 保留外层驱动，产品与校验语句取内层协议。

覆盖 `DbType` 全部具体类型。空值或未知协议返回 `DbType.OTHER`，未知驱动和校验语句为 `null`。共用 MySQL 协议的 Doris、StarRocks 和共用 PostgreSQL 协议的 openGauss 由 `ej-db-access` 连接后识别，分页与 DDL 取决于已注册方言。

Oracle 驱动统一解析为 `oracle.jdbc.OracleDriver`。

## 密码学工具

从 `io.github.lbkones.pure.crypto` 导入工具。密钥可通过 `KeyUtil` 生成或从 DER、PEM 导入。

- `SecureUtil.aes(key)` 和 `SecureUtil.chaCha20Poly1305(key)` 提供认证加密。普通加密输出为 12 字节 nonce、密文和 16 字节标签。需要分开传输 nonce 时，使用 `encryptWithNonce` 和 `decryptWithNonce`，并确保同一密钥下每次加密使用不同的 nonce。解密时使用相同的附加认证数据。
- `SecureUtil.rsa()` 使用 SHA-256 OAEP 和 SHA-256 MGF1 封装短数据。与指定使用 PKCS#1 v1.5 的既有协议通信时，使用 `RSA.pkcs1`。数字签名使用 `Sign`。
- `DigestUtil` 提供摘要，`HMac` 提供带密钥的认证码，`PBKDF2` 提供基于 JDK HMAC-SHA256 的口令派生。
- `SmUtil` 提供 SM2、SM3 和 SM4-GCM。使用这些算法的应用需显式引入 `org.bouncycastle:bcprov-jdk18on`。该依赖在 `ej-pure` 标记为 optional，Provider 仅传给对应 JCA 运算。
