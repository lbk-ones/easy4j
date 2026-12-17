# ej-base 参数系统

`ej-base` 负责启动期配置处理和 `easy4j.*` 参数绑定。**业务组件优先注入 [EjSysProperties](src/main/java/easy4j/infra/base/properties/EjSysProperties.java)，启动期显式传入所属环境，需要兼容 Spring 原生键时用 [Easy4j](src/main/java/easy4j/infra/base/starter/env/Easy4j.java) 单键读取。**

## 配置和读取

在 `application.yml` 中使用小写短横线命名，嵌套对象按层级展开。

```yaml
easy4j:
  server-name: order-service
  schedule:
    retention-days: 7
```

通过构造器注入 `EjSysProperties properties` 后，`properties.getServerName()` 返回 `order-service`，`properties.getSchedule().getRetentionDays()` 返回 `7`。省略 `retention-days` 时使用 [ScheduleProperties](src/main/java/easy4j/infra/base/properties/ScheduleProperties.java) 定义的默认值 `30` 天。

## 获取参数怎么选

下表中 `env` 是当前应用的 Spring `Environment`，`key` 是完整配置键。除第一行和最后一行外，方法均由 `Easy4j` 提供。

| 场景 | 推荐入口 | 读取行为 |
| --- | --- | --- |
| Spring 组件读取一组参数、嵌套对象或集合 | 注入 `EjSysProperties` | 使用容器已绑定的对象和字段默认值 |
| 启动期尚无 Bean，或需要按指定环境重新绑定 | `getEjSysPropertiesFromEnv(env)` | 通过 Binder 绑定当时可见的 `easy4j.*`，每次返回新对象 |
| 已有环境，只取一个值 | `getEnvProperty(key, Integer.class, env)` | 可选值可能为 `null`，需要兜底时在 `env` 前传默认值 |
| 缺值必须中止 | `getRequiredEnvProperty(key, String.class, env)` | 框架回退后仍为空才抛出 `EasyException` |
| 没有显式环境且当前应用明确 | `getEjSysProperties()`、`getProperty(key, Integer.class)`、`getRequiredProperty(key)` | 使用当前环境，省略类型的单键方法返回字符串 |
| 只查 Spring 环境中已存在的键 | `env.getProperty(key, Integer.class)` | 不额外执行 Easy4j 的别名和字段默认值回退 |

## 读取时注意

- **单键回退顺序**：环境中的原键 → 顶层字段 `@SpringVs.vs` 的第一个映射键 → 顶层字段默认值 → 调用方传入的默认值。中间值为空才继续，类型转换失败不会触发兜底。中间两步仅适用于 `easy4j.*`。
- **别名与绑定**：仅配置 `spring.application.name` 时，`Easy4j.getEnvProperty("easy4j.server-name", String.class, env)` 能读到服务名。Binder 只绑定 `easy4j.*`，不会按 `@SpringVs` 反查。相同含义的键只配一个。
- **嵌套默认值**：单键读取不会展开子对象的默认值。要取得上例的默认 30 天，应读 `getSchedule().getRetentionDays()`。必填方法允许框架默认值，若要求显式提供，应检查对应配置源。
- **启动与多应用**：Profile、导入或远程配置加载前读取不到后续值。启动注解提供低优先级默认值，`getExtProperties()` 仅返回该来源的副本。多个独立环境并存时，未绑定环境的线程调用无环境参数的方法可能抛出 `IllegalStateException`。

## 如何扩展参数

1. **确定归属**。应用私有配置用业务前缀和独立的 `@ConfigurationProperties`。框架参数统一在 `EjSysProperties` 或已有子对象中定义，模块直接消费绑定结果。
2. **定义键和默认值**。例如在 `ScheduleProperties` 中增加 `int batchSize = 100` 并提供访问器，对应 `easy4j.schedule.batch-size`。新分组参照 `schedule`，在根对象中用 `@NestedConfigurationProperty` 标注并初始化子对象。注明用途、单位、范围和默认值。
3. **按需接入启动流程**。顶层简写可用 `@SpringVs(desc = ..., vs = ...)` 声明原生键映射。若第三方组件需要在启动时读取原生键，确认[解析器](src/main/java/easy4j/infra/base/resolve/AbstractEasy4jResolve.java)在组件初始化前完成写入。跨模块共享的键放入 `SysConstant`。
4. **验证行为**。参考 [EnvironmentChainTest](src/test/java/easy4j/infra/base/starter/env/EnvironmentChainTest.java)，覆盖缺省、显式覆盖、非法值和适用的别名回退。影响启动时再通过实际启动入口验证生效顺序。
