# Servlet MVC

`easy4j.infra.common.utils.servletmvc` 位于 `ej-common` 模块。它通过一个 Jakarta Servlet 提供注解路由、ClassPath 静态资源、JSON 响应和模板渲染。

## 快速开始

在使用 Jakarta Servlet 的 Spring Boot 应用中，用 `ServletRegistrationBean` 注册 `Easy4jServlet`。以下示例挂载在 `/demo/*`，资源根目录为 `src/main/resources/demo-ui`。

```java
import easy4j.infra.common.utils.servletmvc.*;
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

在资源目录放置首页 `index.html` 和 Thymeleaf 模板 `preview.html`。模板可以使用以下内容。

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

应用启动后，`GET /demo/` 会跳转到首页。以下命令使用默认端口和空应用上下文路径。

```bash
curl 'http://localhost:8080/demo/api/hello?name=Ana'
curl -H 'Content-Type: application/json' \
  -d '[{"text":"hello"}]' 'http://localhost:8080/demo/api/echo'
curl 'http://localhost:8080/demo/api/preview'
```

## 路由

- 请求路径由应用上下文路径、Servlet 映射前缀、控制器类上的 `@UrlMap.url` 和方法上的 `@UrlMap.url` 组成。示例中的类级 `/api` 和方法级 `/hello` 对应 `/demo/api/hello`。
- 路由按请求方法和路径匹配。可用 `/users/{id}` 捕获一个完整路径段。精确路径优先，多个模板匹配时优先选择固定路径段更多的模板。处理方法使用 `public` 实例方法，默认响应类型为 `APPLICATION_JSON`。
- `@UMapping` 省略 `method` 时等同于 `MethodType.ANY`，接受 `GET`、`POST`、`PUT`、`PATCH`、`DELETE` 和 `OPTIONS`。`HEAD` 复用 `GET` 映射。同等路径优先级下，显式请求方法优先于 `ANY`。
- 控制器优先匹配。路径已注册但请求方法未匹配时返回 `405` 和 `Allow`。已注册路径的 `OPTIONS` 请求没有显式处理方法时，返回 `204` 和 `Allow`。
- `setObtainClasses(...)` 注册控制器类型。Servlet 优先获取对应的 Spring Bean，普通控制器可通过无参构造器实例化。控制器实例会被复用，请求级数据适合放在方法参数或局部变量中。

[查看路由注解](UrlMap.java) · [查看 Servlet 实现](Easy4jServlet.java)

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

Easy4j 的 Maven 父 POM 会保留 Java 参数名。使用其他构建配置的项目可开启 `-parameters`，让命名绑定注解在省略名称时使用 Java 参数名。

控制器参数可使用 `Optional<T>` 表示可选值。基本类型、路径变量及声明了 `required = true` 的参数必须有值。一个参数只能声明一种绑定来源。路径变量名称须在当前路由模板中声明。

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
| 普通对象、集合、`SRes` | 序列化为 JSON，使用 `@UrlMap.returnContentType` 设置响应类型。 |
| `String` 或其他 `CharSequence` | 按原文本写入。如果返回纯文本，可设置 `returnContentType = MimeType.TEXT_PLAIN`。 |
| `byte[]` | 按原始字节写入。通用文件内容可使用 `MimeType.APPLICATION_OCTET_STREAM`。 |
| `ModalView` | 渲染模板，默认响应类型为 `text/html`。 |
| `void` 或 `null` | Servlet 不自动写入响应体。 |

`SRes.success(data)` 的业务状态为 `1`，`SRes.error(message)` 的业务状态为 `0`。需要自定义 HTTP 状态时，可通过 `HttpServletResponse.setStatus(...)` 设置。[查看 SRes](SRes.java)

缺少必填值、参数转换失败或 JSON 无效时，框架返回 HTTP `400` 和 `SRes` 错误响应。Basic Auth 校验失败返回 `401`，没有匹配的 GET 路由和静态资源时返回 `404`。绑定声明无效或控制器抛出异常时，Servlet 会记录异常，并在响应尚未提交时返回 HTTP `500`。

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
