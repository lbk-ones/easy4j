# Servlet MVC 全局异常处理与校验

适用于本仓 Easy4j 2.1.7 源码、Java 17、Spring Boot 4.2.0 和 Spring MVC 7.1。先按 [Skill 的版本核对步骤](../SKILL.md#先确定可用的-api)确认目标构件。旧版可能仅支持下划线语言标识、直接拼接中文字段说明或在失败响应中附带堆栈。

## 先确认接入范围

- Servlet 应用通过 `ej-webmvc` 的 `easy4j.infra.webmvc.Config` 注册 `GlobalExceptionHandler` 和名为 `localeResolver` 的 `EasyLocaleResolver`。`ej-common` 的 `easy4j.infra.common.i18n.Config` 提供消息源、`I18nBean`、`I18nUtils` 和语言拦截器。沿用自动配置即可，避免在应用中重复注册。
- 全局处理器处理交给 Spring MVC 异常解析器的异常。过滤器、网关、独立后台任务及已提交的响应需要按各自入口处理。控制器自己的 `@ExceptionHandler` 或优先级更高的 Advice 也可能先处理异常。
- 框架沿用 `EasyResult` 协议。常规失败响应仍可能是 HTTP 200，调用方应检查 `isSuccess()` 或业务码，避免依赖翻译后的提示文案判断失败类型。

- MVC 前置检查拒绝或中止时，框架在当前线程执行已通过检查的扩展的完成回调，清除请求身份、令牌和链路 MDC。嵌套转发保留外层状态，异步重新分发时恢复链路。扩展在自身前置检查成功前持有的资源需自行处理失败释放。

## JSON 与接口文档

- 当前分支的 Servlet MVC 通过 Spring 7 的 `HttpMessageConverters.ServerBuilder` 注册转换器。Easy4j 的 JSON 转换器继续使用 Jackson 2 的 `JacksonUtil.getMapper2()`，保留空字段。它与 Boot 提供的 Jackson 3 映射器配置相互独立。不要在旧版列表回调中提前添加转换器，否则 Spring 可能跳过默认转换器。
- `long`、`Long` 和 `BigInteger` 输出为字符串。`BigDecimal` 作为十进制数字写出，避免科学计数法。日期和时间默认格式为 `yyyy-MM-dd`、`HH:mm:ss`、`yyyy-MM-dd HH:mm:ss`。JSON 内的 `byte[]` 字段按 UTF-8 文本处理，任意二进制文件请显式使用 `application/octet-stream`。
- Springdoc 默认和分组文档均支持 JSON 和 YAML。验证 `/v3/api-docs` 与 `/v3/api-docs.yaml` 时检查响应类型、解析结果和 `paths`，并按照应用配置认证。HTTP 200 也可能包含业务错误。
- WebFlux 网关处理未匹配路由时仍通过 `A00061` 表示失败，未预设状态的请求外层保持 HTTP 200。非业务异常仅返回标准状态说明，不向客户端回传堆栈。已提交的响应不会再次写入。

## 业务异常

服务层保留错误码和占位参数，让请求边界按当前语言翻译。沿用[订单示例的双语资源](application.md#中英文国际化)，在已完成查询且持有 `order`、`id` 的方法中使用下面的校验。

```java
CheckUtils.checkTrue(order == null, "ORDER_NOT_FOUND", String.valueOf(id));
```

- `easy4j.infra.common.header.CheckUtils.checkTrue` 在条件为真时抛出异常。需要显式抛出时可用 `throw EasyException.wrap("ORDER_NOT_FOUND", String.valueOf(id));`，类型为 `easy4j.infra.common.exception.EasyException`。两种写法选一种。
- 当订单号为 7，英文请求返回业务码 `ORDER_NOT_FOUND` 和 `Order 7 was not found.`。直接包装此业务异常的 `CompletionException`、`ExecutionException`、`InvocationTargetException` 也按业务异常处理。
- `EasyResult.toI18n` 兼容无参数的消息码和历史纯文本异常。消息键在所有候选资源中都找不到时，响应使用 `A00003` 并保留业务异常原文。**异常文本及参数必须可以公开**，不要传密码、令牌、堆栈、SQL 或下游原始报错。不要在抛出前先翻译消息，否则会丢失业务码。
- 必须由应用主动转换时，使用 `EasyResult.toI18n(businessException, locale)` 指定语言，传入 null 语言使用当前线程语言。直接构造业务失败可用 `EasyResult.parseFromI18n`，先确认资源存在。非业务异常交给全局处理器，`EasyResult.error(Throwable)` 和非业务异常的 `toI18n` 结果可能包含内部堆栈。

## 请求语言与资源

1. 按请求参数 `lang`、请求头 `lang`、配置 `easy4j.default-i18n` 的顺序取值。空白或格式错误的值跳过，默认配置为 `zh_CN`。JSON 字段和 `Accept-Language` 不参与这条选择链。
2. 默认维护 `zh_CN`、`en_US`。例如 `?lang=en_US`、`?lang=en-US` 和请求头 `lang: en` 都选择美式英文。中文对应 `zh_CN`、`zh-CN` 和 `zh`。兼容旧版客户端时优先用下划线形式。
3. 框架优先查找 `classpath:/i18n/sys`，随后查找应用的 `classpath:/i18n/messages`。请求默认语言与缺少翻译时的回退语言是两项独立规则。消息源缺少目标翻译时可以回退到简体中文。因此英文请求出现中文时先检查两份 UTF-8 资源的键名、占位参数和打包结果。

## 字段与校验提示

在 `@Valid @RequestBody` 对应的请求模型中，对字段使用 Jakarta Validation 默认约束或 `{消息键}`。例如下面的字段使用 `jakarta.validation.constraints.NotBlank` 和 OpenAPI 3 的 `Schema`。

```java
@Schema(description = "{order.customer}")
@NotBlank(message = "{order.required}")
private String customer;
```

在 `src/main/resources/i18n/messages_zh_CN.properties` 添加

```properties
order.customer=客户
order.required=请填写客户
```

在 `src/main/resources/i18n/messages_en_US.properties` 添加

```properties
order.customer=Customer
order.required=Please enter a customer.
```

- 校验失败分别显示 `【customer-客户】请填写客户` 和 `【customer-Customer】Please enter a customer.`。保留字段路径，字段说明优先使用 `@Schema.description`，为空时读取 `easy4j.infra.common.annotations.Desc`。固定说明只在中文请求中追加。希望文档保留可读标题时，可用 `@Schema(title = "客户")` 并将字段名消息键放入 `@Desc("{order.customer}")`。
- 校验器已经插值的文案直接使用。仍为完整 `{消息键}` 的提示由处理器查询消息源，找不到时使用通用校验提示。自定义 Spring Validator 可通过 `errors.reject("order.required")` 登记无参数消息码。没有默认提示时，处理器按 Spring 提供的候选码顺序查询资源。自定义校验消息避免包含被拒绝的值。不要按多条约束的返回顺序或分隔符解析字段。
- 方法参数约束可直接标在 `@RequestParam("page")` 等参数上。显式声明公开名称，避免依赖编译器保留的 Java 参数名。返回值违反约束属于服务端故障，客户端只看到系统错误。

## 核对失败响应

以下是处理器使用的系统消息键。为兼容既有接口，这些 MVC 失败的响应业务码统一为 `A00003`。业务层主动抛出的已注册业务码仍保留。

| 场景 | 消息来源 |
| --- | --- |
| 必填参数、Cookie 或上传分段缺失 | `A00004`，带参数名 |
| 请求头缺失 | `A00029`，带请求头名 |
| 请求体缺失或无法解析、参数类型转换失败 | 分别为 `A00067`、`A00068` |
| 不支持请求媒体类型、HTTP 方法 | 分别为 `A00006`、`A00007` |
| 对象、方法参数或 Jakarta 约束校验失败 | 合并校验提示，缺少提示时用 `A00069` |
| 找不到路由或静态资源、上传超限 | 分别为 `A00070`、`A00071` |
| 未预期异常、返回值校验失败 | `A00003`，堆栈仅在服务端记录 |

用 MockMvc 验证默认中文、英文请求头、参数覆盖请求头和非法语言回退。请求设置 `Accept: application/json`，核对响应只有一层 `EasyResult`，业务码不随语言变化，参数已插值且没有内部 `errorInfo`。优先使用实际 MVC 上下文，单独设置解析器会漏掉公共语言拦截器。日志组件异常不应替换原始响应。
