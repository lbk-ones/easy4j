# Servlet MVC

`ej-common` 的 `io.github.lbkones.common.utils.servletmvc` 用一个 Jakarta Servlet 提供注解路由、静态资源、JSON 和模板渲染。

## 快速开始

Spring Boot 中用 `ServletRegistrationBean` 挂载 `/demo/*`，资源放在 `src/main/resources/demo-ui`。

```java
import io.github.lbkones.common.utils.servletmvc.*;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration(proxyBeanMethods = false)
public class ServletMvcExample {

    @Bean
    public ServletRegistrationBean<Easy4jServlet> demoServlet() {
        Easy4jServlet servlet = new Easy4jServlet("demo-ui");
        servlet.setObtainClasses(new Class<?>[]{DemoController.class});
        servlet.setRedirectHome("index.html");
        return new ServletRegistrationBean<>(servlet, "/demo/*");
    }

    @UMapping(url = "/api")
    public static class DemoController {

        @UMapping(url = "/hello", method = MethodType.GET)
        public SRes hello(@UParam String name) {
            return SRes.success("你好，" + (name == null ? "Easy4j" : name));
        }

        @UMapping(url = "/echo", method = MethodType.POST)
        public SRes echo(@UBody List<Message> messages) {
            return SRes.success(messages);
        }

        @UMapping(url = "/preview", method = MethodType.GET)
        public ModalView preview() {
            return ModalView.of("preview", "message", "你好，Easy4j");
        }
    }

    public record Message(String text) {
    }
}
```

将首页 `index.html` 与 Thymeleaf 模板 `preview.html` 放入该目录。模板示例

```html
<!doctype html>
<html lang="zh-CN" xmlns:th="http://www.thymeleaf.org">
<head>
    <meta charset="UTF-8">
    <title>Servlet MVC 示例</title>
</head>
<body>
    <p th:text="${message}">消息</p>
</body>
</html>
```

默认端口、空上下文路径下，`GET /demo/` 跳转到首页。

```bash
curl 'http://localhost:8080/demo/api/hello?name=Ana'
curl -H 'Content-Type: application/json' \
  -d '[{"text":"hello"}]' 'http://localhost:8080/demo/api/echo'
curl 'http://localhost:8080/demo/api/preview'
```

## 路由

- 路径 = 上下文 + Servlet 前缀 + 类级与方法级 `@UMapping.url`，如 `/demo/api/hello`。
- `public` 实例方法默认返回 `APPLICATION_JSON`。`/users/{id}` 捕获一个完整路径段，精确路径优先，其次按固定段数从多到少匹配。
- `@UMapping` 默认 `MethodType.ANY`（GET、POST、PUT、PATCH、DELETE、OPTIONS）。HEAD 复用 GET。同等路径下显式方法优先。
- 控制器优先。已注册路径不匹配方法时返回 `405` 和 `Allow`，无显式处理的 OPTIONS 返回 `204` 和 `Allow`。
- `setObtainClasses(...)` 注册控制器，优先取 Spring Bean，回退到无参构造。实例复用，避免用字段保存请求数据。

[查看路由注解](UMapping.java) · [查看 Servlet 实现](Easy4jServlet.java)

## 参数绑定

| 方法参数 | 来源与行为 |
| --- | --- |
| `@URequestParam String name` | 默认按 Java 参数名读取查询或表单参数。可用 `@URequestParam("q")` 指定别名。基本类型参数缺失或参数值转换失败时返回 `400`。 |
| `@URequestParam("ids") List<Long> ids` | 数组和集合可以读取同名多值，例如 `?ids=1&ids=2`。 |
| `@UPath long id` | 读取路由模板中声明的 `{id}`。URL 百分号编码按路径段解码一次，`+` 保留原样。 |
| `@UCookie("locale") String locale` | 按名称读取 Cookie 值。参数类型可用 `Cookie` 获取完整的 Servlet Cookie 对象。 |
| `@URequestBody List<Message> messages` | 按声明类型解析 JSON，支持嵌套泛型。空请求体返回 `null`。 |
| `@URequestAttr("traceId") String traceId` | 读取同名请求属性，属性值需与参数类型兼容。 |
| `@USession("user") User user` | 读取现有会话的属性。没有会话时返回 `null`，读取过程不会创建会话。 |
| `ServletHandler handler` | 获取请求、响应、表单数据和 JSON 读写方法。 |
| `HttpServletRequest request` 或 `HttpServletResponse response` | 注入当前 Servlet 请求或响应。 |

省略绑定名称时依赖 Java 参数名。Easy4j Maven 父 POM 已保留，其他构建开启 `-parameters`。

每个参数限一个来源，可选值用 `Optional<T>`。基本类型、路径变量和 `required = true` 参数必填。路径变量名须在模板中声明。

```java
@UMapping(url = "/users/{id}", method = MethodType.GET)
public SRes user(@UPath long id, @UCookie("locale") Optional<String> locale) {
    return SRes.success(Map.of("id", id, "locale", locale.orElse("zh-CN")));
}
```

`ServletHandler.getPathVariables()` 返回本次路由捕获的路径变量。`getFormDataMap()` 为每个查询或表单参数名保留第一个值。`getFormOrQuery(Class<T>)` 将这些值转换为对象，`getBody(Type)` 可按指定类型解析 JSON。手动用 `responseJson(...)` 写回 JSON 时，控制器方法可声明为 `void`。[查看 ServletHandler](ServletHandler.java)

## 响应

| 控制器返回值 | 写入方式 |
| --- | --- |
| 普通对象、集合、`SRes` | 序列化为 JSON，使用 `@UMapping.returnContentType` 设置响应类型。 |
| `String` 或其他 `CharSequence` | 按原文本写入。如果返回纯文本，可设置 `returnContentType = MimeType.TEXT_PLAIN`。 |
| `byte[]` | 按原始字节写入。通用文件内容可使用 `MimeType.APPLICATION_OCTET_STREAM`。 |
| `ModalView` | 渲染模板，默认响应类型为 `text/html`。 |
| `void` 或 `null` | Servlet 不自动写入响应体。 |

`SRes.success(data)` 的业务状态为 `1`，`SRes.error(message)` 的业务状态为 `0`。需要自定义 HTTP 状态时，可通过 `HttpServletResponse.setStatus(...)` 设置。[查看 SRes](SRes.java)

缺少必填值、转换失败或非法 JSON 返回 `400` 和 `SRes`。Basic Auth 失败返回 `401`，GET 路由和资源都未命中返回 `404`。绑定声明无效或控制器异常时记录日志，未提交的响应返回 `500`。

## 静态资源和模板

`Easy4jServlet("demo-ui")` 将 `demo-ui` 作为静态资源与视图查找的 ClassPath 根目录。`GET /demo/index.html` 对应 `src/main/resources/demo-ui/index.html`。静态资源按文件后缀设置 MIME 类型，默认缓存七天。启用 Basic Auth 时使用私有缓存。

`ModalView.of("preview", "message", value)` 添加一个名为 `message` 的模型变量。Thymeleaf 加载 `demo-ui/preview.html`，FreeMarker 加载 `demo-ui/preview.ftl`。`ModalView.setViewEngine(ViewEngine.FREEMARKER)` 可为当前视图指定引擎，或通过 Servlet 初始化参数统一设置。模板目录也属于静态资源查找范围。[查看 ModalView](ModalView.java) · [查看模板渲染器](ModalViewExe.java)

## 初始化参数

通过 `ServletRegistrationBean.addInitParameter(name, value)` 设置参数，值使用字符串。

| 参数 | 默认值 | 作用 |
| --- | --- | --- |
| `enableBasicAuth` | `false` | 对接口和静态资源启用 HTTP Basic Auth。 |
| `username` | 内置默认值 | Basic Auth 用户名。启用鉴权时可从应用配置传入。 |
| `password` | 内置默认值 | Basic Auth 密码。启用鉴权时可从应用配置传入。 |
| `enableCrossOrigin` | `false` | 允许跨域来源 `*`，预检请求在 Basic Auth 校验前处理。 |
| `viewEngine` | `THYMELEAF` | 设置默认模板引擎，可选 `THYMELEAF`、`FREEMARKER`。 |

需要自定义拦截或资源响应头时，可继承 `Easy4jServlet`。`intercept(request, response)` 返回 `false` 会结束请求处理。`setResponseHeaders(response, resourcePath)` 可以调整静态资源的缓存和 MIME 类型。
