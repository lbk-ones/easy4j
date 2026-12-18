# 定制 SSO 登录页

适用于 Easy4j 3.0.0。先启用[授权服务](OAUTH2.md)。`/oauth2/login`、`/oauth2/launch` 和 `/oauth2/authorize` 需要登录时使用相同模板，登录后由服务端继续原请求。

## 换品牌和配色

在应用中按需配置，所有字段均可省略。图片使用同源地址，HTML 与 CSS 从应用类路径按 UTF-8 加载，修改后重启。

```yaml
easy4j:
  sauth:
    oauth2:
      portal-title: 研发中心
      portal-hint: 请使用公司账号登录
      portal-logo: ../assets/logo.svg
      portal-css: classpath:/portal/app.css
```

- 默认标题为「统一登录」，提示为「使用你的组织账号继续」，图片为 Easy4j 标志。`../assets/logo.svg` 相对授权入口解析，在 `/iam` 下部署时请求 `/iam/assets/logo.svg`。由应用提供图片并允许匿名访问。
- 在 `src/main/resources/portal/app.css` 中写入覆盖样式，如 `body[data-screen=login] { --accent: #08695f; background: #e5f3ee; }`。内置页先加载 `./portal.css`，再加载应用样式 `./theme.css`。工作台复用图片和样式表，可通过 `body[data-screen=workbench]` 单独设置。
- 未配置样式时 `./theme.css` 返回空文本。显式指定的资源缺失、扩展名错误、路径跨目录或内容为空时启动失败。

## 换页面，复用登录表单

将[单栏模板](src/test/resources/portal/app.html)与[配套样式](src/test/resources/portal/app.css)复制到应用的 `src/main/resources/portal/`，在上面配置的同级增加 `portal-template: classpath:/portal/app.html`。登录页外层布局可任意替换，工作台保留内置结构。

下图保留默认标志，开启账号、邮箱、身份证号、手机号和邮箱验证码登录。可用登录方式由服务端配置决定。

![应用自定义的单栏登录页](docs/oauth-custom-login.png)

| 模板占位符 | 用途 |
| --- | --- |
| `{{title}}`、`{{hint}}`、`{{logo}}` | 已转义的标题、提示和图片路径，用于 HTML 文本或带引号的属性 |
| `{{screen}}`、`{{tenant}}` | 在 `body` 保留 `data-screen="{{screen}}" data-tenant="{{tenant}}"`，目标租户未知时为空 |
| `{{loginForm}}` | 在正文插入一次[完整表单](src/main/resources/sauth/oauth2/login-form.html)。保留 `<script defer src="./portal.js"></script>`，即可复用多标识、邮箱验证码、到期改密和图形与滑块验证 |

## 按租户和应用选择页面

应用可注册一个线程安全的 [OAuthPortalCustomizer](src/main/java/io/github/lbkones/sauth/oauth/OAuthPortalCustomizer.java) Bean。下面的示例以单栏模板为基础，在 `app.css` 中为 `.orders` 设置独立配色。在现有配置类中引入 `io.github.lbkones.sauth.oauth.OAuthPortalCustomizer` 和 `org.springframework.context.annotation.Bean`。

```java
/**
 * 仅为指定租户的订单入口启用专用样式。
 *
 * @return 无请求状态的登录页定制器
 */
@Bean
OAuthPortalCustomizer portalCustomizer() {
    return (tenant, client, app, template) -> {
        if (Long.valueOf(1001).equals(tenant) && "orders".equals(app)) {
            return template.replace("class=\"custom\"", "class=\"custom orders\"");
        }
        return template;
    };
}
```

定制器在占位符替换前执行，也可按 `client` 选择预载的另一份 HTML。返回空白或 `null` 时使用配置模板。租户、客户端和应用编码均可能为空，登录前不能据此判定用户权限。仅与已知标识比较，禁止直接拼接到页面或资源路径。

## 自建交互逻辑

完全替换页面时可省略 `{{loginForm}}` 与内置脚本。脚本和样式需通过同源外部资源加载，沿用页面内容安全策略。参照[内置脚本](src/main/resources/sauth/oauth2/portal.js)使用相对路径。

1. GET `./login-options` 读取可用登录标识、邮件开关、密码规则和验证方式。开启图形或滑块验证时 GET `./challenge` 获取挑战编号及图片。滑块提交目标中心在图片宽度上的整数百分比。
2. POST `./email-code` 和 `./login` 使用同源表单、`X-Easy4j-SSO: 1` 和 `application/x-www-form-urlencoded`。开启挑战时提交 `challenge_id` 及所需的 `captcha`、`slider`。每次邮件发送或登录尝试后获取新挑战。
3. 邮件登录使用 `username` 和 `email_code`。密码登录使用 `username` 和 `password`，可传 `identifier` 指定标识类型。遇到 `password_expired` 时要求重新输入当前密码并附加 `new_password`。保留指定的 `tenant_id`。
4. 登录成功收到 204 后重新加载当前页面。不要从查询参数自行提取跳转目标，避免将凭据、验证码或租户状态写入 URL 或本地持久化存储。
