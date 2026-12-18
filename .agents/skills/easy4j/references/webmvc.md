# Servlet MVC 全局异常处理与校验

适用 Easy4j 3.0.0、Java 17、Spring Boot 4.2.0、Spring MVC 7.1。按 [Skill 的版本核对步骤](../SKILL.md#先确定可用的-api)确认构件。旧版可能仅支持下划线语言标识、直接拼接中文字段说明或返回堆栈。

## 先确认接入范围

- 沿用自动配置。`ej-webmvc` 的 `io.github.lbkones.webmvc.Config` 注册 `GlobalExceptionHandler` 和名为 `localeResolver` 的 `EasyLocaleResolver`。`ej-common` 的 `io.github.lbkones.common.i18n.Config` 提供消息源、`I18nBean`、`I18nUtils` 和语言拦截器。
- 仅处理进入 Spring MVC 异常解析器的异常。控制器 `@ExceptionHandler` 或高优先级 Advice 可能先处理。过滤器、网关、后台任务和已提交响应须另行处理。
- `EasyResult` 失败时也可能返回 HTTP 200，按 `isSuccess()` 或业务码判断，勿依赖译文。
- MVC 前置检查拒绝或中止时，当前线程执行已通过扩展的完成回调，清理身份、令牌和链路 MDC。嵌套转发保留外层状态，异步重分发恢复链路。扩展自身检查失败时须自行释放资源。

## JSON 与接口文档

- 用 Spring 7 `HttpMessageConverters.ServerBuilder` 注册转换器。Easy4j 的 `JacksonJsonHttpMessageConverter` 使用 Jackson 3 的 `JacksonUtil.getMapperWithNulls()`，保留空字段。普通工具调用 `getMapper()` 忽略空字段。二进制和纯文本交给 Spring 的原生转换器，XML 按需用 `JacksonXmlUtil`。
- `long`、`Long`、`BigInteger` 输出字符串，`BigDecimal` 用十进制数字。日期时间默认 `yyyy-MM-dd`、`HH:mm:ss`、`yyyy-MM-dd HH:mm:ss`。JSON `byte[]` 按 UTF-8 文本处理，二进制文件用 `application/octet-stream`。
- `ej-knife4j` 仅对内置路径和 `knife4j.basic.include` 正则匹配项执行文档 Basic 认证。普通请求须按需创建会话，勿依赖插件下发 `JSESSIONID`。已有会话及自定义过滤器不受影响。
- Springdoc 默认和分组文档均支持 JSON、YAML。按配置认证后检查 `/v3/api-docs`、`/v3/api-docs.yaml` 的响应类型、解析结果和 `paths`。HTTP 200 也可能是业务错误。
- WebFlux 网关未匹配路由返回 `A00061`，未预设状态时保持 HTTP 200。非业务异常只返回标准状态说明，隐藏堆栈。已提交响应不再写入。

## 业务异常

服务层保留错误码和参数，在请求边界翻译。沿用[订单示例的双语资源](application.md#中英文国际化)，查询后用 `order`、`id` 校验。

```java
CheckUtils.checkTrue(order == null, "ORDER_NOT_FOUND", String.valueOf(id));
```

- `io.github.lbkones.common.header.CheckUtils.checkTrue` 条件为真时抛异常。也可直接 `throw EasyException.wrap("ORDER_NOT_FOUND", String.valueOf(id));`，类型为 `io.github.lbkones.common.exception.EasyException`。
- 订单 7 的英文响应为 `ORDER_NOT_FOUND` 和 `Order 7 was not found.`。直接包装业务异常的 `CompletionException`、`ExecutionException`、`InvocationTargetException` 同样处理。
- `EasyResult.toI18n` 兼容无参消息码和历史纯文本。所有资源均缺键时返回 `A00003` 和异常原文。**异常文本及参数必须可以公开**，禁传密码、令牌、堆栈、SQL 或下游原始报错。提前翻译会丢失业务码。
- 手动转换用 `EasyResult.toI18n(businessException, locale)`，null 取当前线程语言。确认资源存在后可用 `EasyResult.parseFromI18n` 构造失败响应。非业务异常交全局处理器，`EasyResult.error(Throwable)` 和非业务异常的 `toI18n` 可能泄露堆栈。

## 请求语言与资源

1. 依次取参数 `lang`、请求头 `lang`、`easy4j.default-i18n`（默认 `zh_CN`）。跳过空白及格式错误值，忽略 JSON 字段和 `Accept-Language`。
2. 默认支持 `zh_CN`、`en_US`。`?lang=en_US`、`?lang=en-US`、请求头 `lang: en` 均选美式英文。中文支持 `zh_CN`、`zh-CN`、`zh`。旧客户端优先用下划线。
3. 先查 `classpath:/i18n/sys` 再查 `classpath:/i18n/messages`。缺译时可回退到简体中文，与请求默认语言无关。英文请求出现中文时，核对两份 UTF-8 资源的键、占位参数和打包结果。

## 字段与校验提示

`@Valid @RequestBody` 字段可用 Jakarta Validation 默认约束或 `{消息键}`。示例用 `jakarta.validation.constraints.NotBlank` 和 OpenAPI 3 `Schema`。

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

- 校验失败分别显示 `【customer-客户】请填写客户` 和 `【customer-Customer】Please enter a customer.`。保留字段路径，字段说明优先使用 `@Schema.description`，为空时读取 `io.github.lbkones.pure.core.Desc`。固定说明只在中文请求中追加。希望文档保留可读标题时，可用 `@Schema(title = "客户")` 并将字段名消息键放入 `@Desc("{order.customer}")`。
- 已插值提示直接使用。完整 `{消息键}` 查消息源，缺失时用通用提示。Spring Validator 用 `errors.reject("order.required")` 登记无参消息码。无默认提示时按 Spring 候选码顺序查找。提示勿含被拒值，勿依赖约束顺序或分隔符解析字段。
- 约束直接标在 `@RequestParam("page")` 等参数上，显式指定公开名称，避免依赖编译器保留参数名。返回值违规属服务端故障，仅返回系统错误。

## 核对失败响应

下表为系统消息键，MVC 失败统一返回业务码 `A00003`。业务层抛出的已注册业务码保持原值。

| 场景 | 消息来源 |
| --- | --- |
| 必填参数、Cookie 或上传分段缺失 | `A00004`，带参数名 |
| 请求头缺失 | `A00029`，带请求头名 |
| 请求体缺失或无法解析、参数类型转换失败 | 分别为 `A00067`、`A00068` |
| 不支持请求媒体类型、HTTP 方法 | 分别为 `A00006`、`A00007` |
| 对象、方法参数或 Jakarta 约束校验失败 | 合并校验提示，缺少提示时用 `A00069` |
| 找不到路由或静态资源、上传超限 | 分别为 `A00070`、`A00071` |
| 未预期异常、返回值校验失败 | `A00003`，堆栈仅在服务端记录 |

用实际 MVC 上下文和 MockMvc 验证默认中文、英文头、参数优先和非法语言回退，避免漏掉语言拦截器。设置 `Accept: application/json`，检查单层 `EasyResult`、跨语言业务码一致、参数已插值且无 `errorInfo`。日志异常不得替换原响应。
