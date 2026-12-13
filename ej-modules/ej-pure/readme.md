# ej-pure

工具以 JDK 实现为主，日志使用 SLF4J API，由应用选择日志实现。

## 工具包

在 `io.github.lbkones.pure` 下按职责导入工具。

| 子包 | 常用工具 |
| --- | --- |
| `bean` | `BeanUtil`、`ReflectUtil`、`Convert`、`LambdaUtil` |
| `collection` | `ListTs`、`Lists`、`MapUtil`、`Maps`、`SetUtil`、`Sets`、`ArrayUtil`、`TupleUtil` |
| `concurrent` | `Easy4jThreads`、`NamedThreadFactory`、`TaskRunner` |
| `core` | `Assert`、`ObjectUtil`、`ExceptionUtil`、`LogUtil` |
| `io` | `IoUtil`、`ConfigFormatDetector` |
| `jdbc` | `JdbcResultUtil`、`JdbcUrlUtil`、`Wrapper` |
| `math` | `NumberUtil`、`RandomUtil`、`Snowflake` |
| `net` | `ConnectionString`、`HttpUtil`、`NetUtil` |
| `spring` | `SpringUtil`、`EnableSpringUtil` |
| `system` | `SystemUtil`、`ServiceLoaderUtil`、`PackageScanner` |
| `text` | `StrUtil`、`NamingCase`、`PinyinUtil`、`SP` |
| `time` | `DateUtil`、`LocalDateTimeUtil`、`SystemClock`、`EStopWatch` |
| `tree` | `TreeUtil`、`Tree`、`TreeNode`、`TreeNodeConfig` |

使用 `TreeUtil.build` 构建森林，或用 `buildSingle` 获取带虚拟根的树。相同权重保持输入顺序，重复标识及环会报错，缺少父节点的分支不会进入森林。输出层级映射可调用 `Tree.toMap`。

`ServiceLoaderUtil.loadList` 按服务类型和类加载器复用发现结果。每次调用返回独立列表，并按 JDK 提供者的实例化规则取得服务。插件更新后可用 `clearCache` 让下一次调用重新发现。

## 连接字符串

`io.github.lbkones.pure.net.ConnectionString` 可在没有 Spring 容器的代码中直接使用。解析结果包含 `url()`、`username()` 和 `password()`。服务地址可用 `host()` 和 `port(默认端口)` 读取首个节点。

```java
ConnectionString db = ConnectionString.parse("jdbc:h2:mem:demo@sa:");
ConnectionString cache = ConnectionString.parse("cache:6379@:p@ss:word");
```

上例数据库密码是空串，缓存没有用户名，密码为 `p@ss:word`。省略密码时返回 `null`。可用 `withDefaults(username, password)` 补齐缺失的分项。详见[中间件连接简写指南](../../docs/connections.md)。

## 密码学工具

从 `io.github.lbkones.pure.crypto` 导入工具。密钥可通过 `KeyUtil` 生成或从 DER、PEM 导入。

- `SecureUtil.aes(key)` 和 `SecureUtil.chaCha20Poly1305(key)` 提供认证加密。普通加密输出为 12 字节 nonce、密文和 16 字节标签。需要分开传输 nonce 时，使用 `encryptWithNonce` 和 `decryptWithNonce`，并确保同一密钥下每次加密使用不同的 nonce。解密时使用相同的附加认证数据。
- `SecureUtil.rsa()` 使用 SHA-256 OAEP 和 SHA-256 MGF1 封装短数据。与指定使用 PKCS#1 v1.5 的既有协议通信时，使用 `RSA.pkcs1`。数字签名使用 `Sign`。
- `DigestUtil` 提供摘要，`HMac` 提供带密钥的认证码，`PBKDF2` 提供基于 JDK HMAC-SHA256 的口令派生。
- `SmUtil` 提供 SM2、SM3 和 SM4-GCM。使用这些算法的应用需显式引入 `org.bouncycastle:bcprov-jdk18on`。该依赖在 `ej-pure` 标记为 optional，Provider 仅传给对应 JCA 运算。
