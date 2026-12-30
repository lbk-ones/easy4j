# 登录方式与安全策略

Easy4j 3.0.3 · Java 17。用于 `ej-sauth` 本地认证服务端的 `sys_sec_user` 账号。[用户池](../ej-sauth-admin/README.md)负责维护账号、邮箱和身份证号，成员关系决定可登录的租户。[登录页定制](PORTAL.md)支持替换品牌、样式、界面和表单。

配置 `easy4j.sauth.accounts` 后默认启用本地[固定账号登录](README.md#固定账号登录)，单个账号也写入 `accounts[0]`。默认用户加载器只校验列表中的用户名和密码，省略 `jwt-secret` 时框架自动生成 [JWT 签名密钥](README.md#jwt-签名密钥与会话)。列表不能为空，也不能与内置 RBAC 或下文的增强登录策略同时启用。使用内置用户池时请省略整个列表，并显式启用本地认证。

下文的 `/sauth/...` 为默认路径。设置[业务接口前缀](README.md#业务接口前缀)后，登录选项、挑战、邮箱验证码和登录请求都需要加上该前缀。`/oauth2/...` 路径保持原样。

## 配置

普通入口使用 `easy4j.sauth.login`。启用[单点登录](OAUTH2.md)后，`easy4j.sauth.oauth2.login` 逐项继承，显式指定的 `false`、`0` 和标识列表覆盖普通入口。重启后生效。

```yaml
easy4j:
  sauth:
    enabled: true
    server: true
    user-impl-type: default
    register-to-nacos: false
    rbac-enabled: true
    jwt-secret: "${SAUTH_JWT_SECRET}"
    login:
      identifiers: [username, email, phone, idCard]
      password-template: strong
      max-failures: 5
      lock-seconds: 900
      password-max-days: 90
      captcha: true
    oauth2:
      server-enabled: true
      login:
        identifiers: [username, email]
        slider: true
```

此例普通登录需图形验证码，SSO 同时需图形和滑块。仅保留滑块时在 `oauth2.login` 下设 `captcha: false`。

| 字段 | 默认值 | 行为 |
| --- | --- | --- |
| `identifiers` | `[username]` | 密码登录可用的账号、邮箱、手机号、身份证号分别为 `username/email/phone/idCard`。邮箱和身份证号忽略大小写。省略请求中的 `identifier` 时自动识别，匹配多个账号一律拒绝 |
| `password-template` | `standard` | `basic` 8～128 位，`standard` 12～128 位，`strong` 12～128 位含大小写英文字母及数字，`strict` 14～128 位另需标点或符号，`custom` 读取自定义正则 |
| `password-regex` | 空 | 使用 Java 正则完整匹配，建议显式配置 `password-template: custom`。空白密码和超过 128 个字符的密码始终拒绝 |
| `count-failures` | `false` | 统计连续及累计密码错误。开启锁定时自动统计 |
| `max-failures` | `0` | 0 关闭自动锁定。1～1000 表示连续输错达到此数即进入锁定期 |
| `lock-seconds` | `900` | 1～604800 秒，管理员可提前解锁 |
| `password-max-days` | `0` | 0 关闭定期改密。1～36500 表示密码最长使用天数 |
| `captcha`、`slider` | `false` | 两个开关独立，开启的项目必须全部通过 |
| `challenge-seconds` | `120` | 挑战有效期 10～600 秒 |
| `email-code` | `false` | 邮箱验证码登录，与密码登录的标识列表独立。开启前接入邮件服务 |
| `email-code-seconds` | `300` | 邮箱验证码有效期 30～900 秒 |
| `resend-seconds` | `60` | 同一邮箱全入口重发间隔 10～900 秒 |
| `mail-from` | 空 | Spring 邮件发件地址，省略时取 `spring.mail.username` |

自定义规则示例要求 12～64 位、至少一个英文字母和一个数字。避免使用嵌套重复的高开销正则。

```yaml
easy4j:
  sauth:
    login:
      password-template: custom
      password-regex: '^(?=.*[A-Za-z])(?=.*[0-9]).{12,64}$'
```

同一个账号的密码需要同时满足普通和已启用的 SSO 策略。创建、重置和到期修改时检查复杂度，不追溯校验旧密码的格式。周期从 `pwd_changed_at` 起算，历史账号回退至 `create_time`，均为空时要求立即改密。已到期的账号不能用邮箱口令跳过改密。

## 邮箱验证码

启用 `easy4j.sauth.login.email-code=true` 或仅启用 `easy4j.sauth.oauth2.login.email-code=true`。二选一接入发送器，未提供时启动报错。

- 应用已有邮件或消息服务时注册 [LoginMailSender](src/main/java/io/github/lbkones/sauth/login/LoginMailSender.java) Bean，方法 `send(email, code, seconds, from)` 同步提交投递，失败抛出异常。自定义实现优先。
- 使用 [Spring Boot 邮件服务](https://docs.spring.io/spring-boot/reference/io/email.html)时，在业务应用引入 `org.springframework.boot:spring-boot-starter-mail`，配置如下。普通密码登录无需邮件依赖。

```properties
spring.mail.host=${SMTP_HOST}
spring.mail.port=587
spring.mail.username=${SMTP_USER}
spring.mail.password=${SMTP_PASSWORD}
spring.mail.properties.mail.smtp.auth=true
spring.mail.properties.mail.smtp.starttls.enable=true
spring.mail.properties.mail.smtp.starttls.required=true
spring.mail.properties.mail.smtp.connectiontimeout=5000
spring.mail.properties.mail.smtp.timeout=5000
spring.mail.properties.mail.smtp.writetimeout=5000
easy4j.sauth.login.email-code=true
easy4j.sauth.login.mail-from=${MAIL_FROM}
```

本地联调可用 Mailpit 代收。将示例中的 `spring.mail.*` 替换为 `spring.mail.host=127.0.0.1` 和 `spring.mail.port=1025`（按实际映射修改），设置 `easy4j.sauth.login.mail-from=security@example.org`。按下表申请验证码，从 Mailpit 取码登录，重复提交同一码应失败。

只向管理员已核实归属的登记地址发送六位验证码。申请结果不披露账号是否存在。口令绑定入口、账号、租户、邮箱及密码版本，错误提交也会消费口令。重发后同一入口和租户的旧码失效。投递失败后作废该次口令，仍保留重发间隔。邮箱口令是一种独立登录方式，不等同于双因素认证。

## 请求流程

在「身份与访问管理 → 接入调试 → API 文档 → 用户登录」可以按当前策略试调。[业务 API](API.md) 使用 JSON 与 `EasyResult`。SSO 使用表单，POST 还需同源及 `X-Easy4j-SSO: 1`，成功返回 204。

| 操作 | 业务接口 | SSO 接口 |
| --- | --- | --- |
| 查询登录要求 | `GET /sauth/login-options` | `GET /oauth2/login-options` |
| 申请一次性挑战 | `GET /sauth/challenge` | `GET /oauth2/challenge` |
| 发送邮箱验证码 | `POST /sauth/email-code` | `POST /oauth2/email-code` |
| 登录或到期改密 | `POST /sauth/login` | `POST /oauth2/login` |

1. 读取 `identifiers/emailCode/captcha/slider/passwordRule/passwordMaxDays/resendSeconds`。业务接口读 `data`，SSO 直接读 JSON。
2. 有图形或滑块时获取 `challengeId` 和已启用的 `captchaImage/sliderImage`（PNG 数据地址）。图形输入五位字符，忽略大小写。滑块值是标记中心的水平百分比，0～100 的整数，允许偏差 3。每轮提交使用新挑战。
3. 密码登录提交 `username` 和 `password`。邮箱登录先向 `email-code` 提交邮箱、租户和挑战，再用新挑战向 `login` 提交邮箱及 `emailCode`，省略密码。两个请求的 `username` 均填邮箱。
4. 收到 `password_expired` 后，重新提交原密码、不同的 `newPassword` 和新挑战。`password_policy` 表示新密码不合规，`invalid_challenge` 需刷新图片，`too_many_attempts` 需稍后重试，`email_unavailable` 需检查投递服务。SSO 错误码读取 `error`，业务接口读取 `code`。

下例按实际开关删减字段。SSO 将 `tenantId/challengeId/emailCode/newPassword` 改为 `tenant_id/challenge_id/email_code/new_password`。

```json
{
  "tenantId": 1001,
  "identifier": "email",
  "username": "lin@example.org",
  "password": "<当前密码>",
  "challengeId": "<本次挑战编号>",
  "captcha": "<图形验证码>",
  "slider": "65"
}
```

## 数据与边界

- 错误和临时锁按全局账号共享，切换租户、入口或登录标识不会绕过已生效的锁。连续次数在成功登录、解锁或重置密码后清零，累计数保留。图形错误、邮箱口令错误和未知账号不计入密码错误。
- `sys_sec_user` 使用 `pwd_error_count/pwd_failure_total/pwd_locked_until/pwd_changed_at`。启用邮箱、图形或滑块时按需建 `sys_sec_login_proof`。关闭自动 DDL 时先迁移这些字段和表。集群共享主库、时钟及高熵 `jwt-secret`，按到期时间清理已失效记录。
- 使用 HTTPS，禁记登录请求体和邮件内容。每个服务实例按直连来源每分钟最多签发 60 组挑战、接受 10 次邮件申请。反向代理场景在边缘另做来源限流。图片和滑块只提供辅助校验。
- 增强登录面向内置用户池。固定账号和外部账号由原认证器处理，不能与增强策略混用。启用增强流程后，旧 Basic 或直接用密码申请 JWT 的路径不可替代交互登录。RPC 密码方法不携带图片或邮件，请在启用挑战时使用上述 HTTP 登录入口获取令牌。
