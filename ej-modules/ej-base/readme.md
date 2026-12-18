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
| 启动期尚无 Bean，或需要按指定环境重新绑定 | `getEjSysPropertiesFromEnv(env)` | 通过 Binder 绑定当时可见的 `easy4j.*`，每次返回新对象 |
| 已有环境，只取一个值 | `getEnvProperty(key, Integer.class, env)` | 可选值可能为 `null`，需要兜底时在 `env` 前传默认值 |
| 缺值必须中止 | `getRequiredEnvProperty(key, String.class, env)` | 框架回退后仍为空才抛出 `EasyException` |
| 没有显式环境且当前应用明确 | `getEjSysProperties()`、`getProperty(key, Integer.class)`、`getRequiredProperty(key)` | 使用当前环境，省略类型的单键方法返回字符串 |
| 只查 Spring 环境中已存在的键 | `env.getProperty(key, Integer.class)` | 不额外执行 Easy4j 的别名和字段默认值回退 |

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
