# ej-base 参数系统

业务代码注入 [EjSysProperties](src/main/java/io/github/lbkones/base/properties/EjSysProperties.java)。启动期显式传入当前环境，兼容 Spring 原生键时用 [Easy4j](src/main/java/io/github/lbkones/base/starter/env/Easy4j.java) 单键读取。

## 配置和读取

```yaml
easy4j:
  server-name: order-service
  schedule:
    retention-days: 7
```

注入 `EjSysProperties properties` 后，`properties.getServerName()` 返回 `order-service`，`properties.getSchedule().getRetentionDays()` 返回 `7`。省略 `retention-days` 时取 [ScheduleProperties](src/main/java/io/github/lbkones/base/properties/ScheduleProperties.java) 的默认值 30 天。

## 读取方式

下表中 `env` 是当前应用的 Spring `Environment`，`key` 是完整配置键。除第一行和最后一行外，方法均由 `Easy4j` 提供。

| 场景 | 推荐入口 | 读取行为 |
| --- | --- | --- |
| Spring 组件读取一组参数、嵌套对象或集合 | 注入 `EjSysProperties` | 使用容器已绑定的对象和字段默认值 |
| 启动期尚无 Bean，或需要完整配置 | `getEjSysPropertiesFromEnv(env)` | 通过 Binder 绑定当时可见的 `easy4j.*`，属性源直接提供根对象时沿用该实例 |
| 请求中读取当前模块的配置 | [按模块读取](#按模块读取运行时配置) | 只绑定所需的配置，下一次调用读取更新后的环境 |
| 已有环境，只取一个值 | `getEnvProperty(key, Integer.class, env)` | 可选值可能为 `null`，需要兜底时在 `env` 前传默认值 |
| 缺值必须中止 | `getRequiredEnvProperty(key, String.class, env)` | 框架回退后仍为空才抛出 `EasyException` |
| 没有显式环境且当前应用明确 | `getEjSysProperties()`、`getProperty(key, Integer.class)`、`getRequiredProperty(key)` | 使用当前环境，省略类型的单键方法返回字符串 |
| 只查 Spring 环境中已存在的键 | `env.getProperty(key, Integer.class)` | 不额外执行 Easy4j 的别名和字段默认值回退 |

## 按模块读取运行时配置

以下入口适用于 3.0.2 标签之后的源码。除特别标注外均为 `Easy4j` 的静态方法。`env` 为所属应用的 Spring `Environment`，传入 `null` 时使用当前环境。

| 配置范围 | 读取入口 |
| --- | --- |
| 认证、登录、固定账号 | `getSauthProperties()`、`getSauthPropertiesFromEnv(env)` |
| 控制台和代码生成 | `getConsoleProperties()`、`getCodeGenProperties()` |
| 请求日志 | `getRequestLogProperties()` 或 `EjLogProperties.current()` |
| 接口加解密 | `getEncryptionPropertiesFromEnv(env)` |
| ORM 覆盖项 | `getOrmProperties()`，未设置时返回 `null` |
| RPC、功能禁用项、主库地址 | `getRpcPropertiesFromEnv(env)`、`getDisabledPropertiesFromEnv(env)`、`getDataSourceUrlFromEnv(env)` |

同一次查询或鉴权可把结果保存在局部变量中。后续调用重新读取应用环境，保留 Spring 的属性源顺序、宽松命名和占位符解析。直接提供配置对象时沿用该对象的优先级，调用方应只读使用。绑定失败时，模块读取入口抛出绑定异常。读取其他模块不会触发本模块的绑定和校验。

刷新生效的前提是配置已经写入应用环境。读取入口不订阅配置中心，启动时创建的组件和已建立的连接仍由各模块管理。RPC 运行时通过 `NacosPropetiesParse.forRegistryFromEnv(env, overrides)` 合并注册连接，沿用启动时的分组和凭据继承规则。

## 回退与隔离

- 单键依次读取原键 → 顶层 `@SpringVs.vs` 的首个映射键 → 顶层默认值 → 调用方默认值。中间两步仅适用于 `easy4j.*`。空值才回退，转换失败不回退。
- 只配 `spring.application.name` 时，`Easy4j.getEnvProperty("easy4j.server-name", String.class, env)` 可读到服务名。Binder 只绑定 `easy4j.*`，不反查别名。
- 嵌套默认值通过子对象读取。必填方法接受框架默认值，要求显式配置时检查配置源。
- Profile、导入和远程配置须加载后才能读取。启动注解提供低优先级默认值，`getExtProperties()` 只返回该来源的副本。多环境下，线程未绑定环境且调用时未传环境可能抛出 `IllegalStateException`。

## 扩展参数

1. 业务配置用独立前缀和 `@ConfigurationProperties`。框架参数放入 `EjSysProperties` 或其子对象，注明用途、单位、范围和默认值。
2. 例如在 `ScheduleProperties` 增加 `int batchSize = 100` 和访问器，对应 `easy4j.schedule.batch-size`。新分组在根对象初始化并标注 `@NestedConfigurationProperty`。
3. 顶层简写用 `@SpringVs(desc = ..., vs = ...)` 映射原生键，确保[解析器](src/main/java/io/github/lbkones/base/resolve/AbstractEasy4jResolve.java)在第三方组件初始化前写入。共享键放入 `SysConstant`。
4. 参考 [EnvironmentChainTest](src/test/java/io/github/lbkones/base/starter/env/EnvironmentChainTest.java) 验证缺省、覆盖、非法值和别名回退。涉及启动顺序时从实际入口验证。
