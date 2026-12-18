# ej-sauth 身份认证与授权

先根据账号来源和权限归属选择基础配置，再按需增加登录策略、会话存储和单点登录。只想看运行效果，可直接启动使用内存 H2 的[双租户演示](../../ej-texample/ej-console-example/README.md#快速体验租户权限)。

## 选择部署方式

| 需求 | 选择 | 还要准备什么 |
| --- | --- | --- |
| 本机验证登录、查询身份和退出 | [固定账号](#固定账号登录) | 环境变量中的密码 |
| 用 `sys_sec_user` 登录，沿用业务角色和权限 | [内置账号与业务权限](#内置账号与业务权限) | 已有账号、`LoadAuthorityByDb` |
| 账号和授权都由业务系统维护 | [自有用户和权限](#复用应用已有用户和权限) | `LoadUserByDb`、`LoadAuthorityByDb` |
| 同一个账号加入多个租户，各租户独立授权 | [内置租户 RBAC](#内置租户-rbac) | 租户、成员、角色、资源 |
| 网页管理用户池、组织、应用和会话 | [管理控制台](#管理控制台) | 内置 RBAC、控制台运维凭据 |
| 业务服务委托认证中心校验会话和租户权限 | [ej-rpc 双端配置](#通过-ej-rpc-远程鉴权) | 认证端导出服务，业务端引用 |
| 已有 Nacos 内部 HTTP 调用，按用户名加载账号和权限 | [Nacos 双端配置](#通过-nacos-使用内部-http-接口) | 两端接入同一注册中心，关闭内置 RBAC |
| 浏览器统一登录、工作台或直达应用 | [OAuth2 授权服务](#提供统一登录和应用工作台) | 内置 RBAC、应用入口、回调和授权 |
| 业务 API 接收 OAuth2 Bearer 令牌 | [资源端内省](#oauth2-访问令牌) | 内省凭据、受众、主体到本地账号的映射 |

[登录与鉴权](#从登录到接口鉴权) · [密码与验证码](#登录安全策略) · [会话与 Cookie](#会话与-cookie) · [定制登录页](#定制登录页面) · [数据与迁移](#数据与迁移) · [常见问题](#常见问题)

## 接入前准备

示例基于 Easy4j 3.0.0、Java 17、Servlet MVC 和已配置主数据源的 Easy4j Starter。各模块使用同一版本。将所选场景的配置写入 `application.properties`，启动前注入 `${...}` 对应的环境变量。标有「追加」的片段需要与指定的基础配置一起使用。

```xml
<dependency>
    <groupId>io.github.lbk-ones</groupId>
    <artifactId>ej-sauth</artifactId>
    <version>3.0.0</version>
</dependency>
```

- **本地认证**使用 `enabled=true` 和 `server=true`。单体应用也属于服务端，设 `register-to-nacos=false` 关闭传统内部 HTTP 接口和服务注册。
- **远程客户端**使用 `enabled=true` 和 `server=false`。只配置 `enabled=true` 会默认选择 Nacos 客户端。客户端不建认证表，也不提供业务登录路由。
- **密钥**使用独立的强随机值 `SAUTH_JWT_SECRET`，同一认证集群的实例保持一致。JWT 密钥、会话时长和续期窗口均放在 `easy4j.sauth` 下，旧顶层键已失效。通过 `Easy4j.getEjSysProperties().getSauth()` 读取 [SauthProperties](../ej-base/src/main/java/io/github/lbkones/base/properties/SauthProperties.java)。

## 固定账号登录

适合本机联调。已有主库可直接使用以下配置。临时体验时可额外引入运行时依赖 `com.h2database:h2`，设置 `easy4j.data-source-url=jdbc:h2:mem:sauth_demo;DB_CLOSE_DELAY=-1@sa:demo` 和 `easy4j.druid-enable=false`，重启后数据清空。

```properties
easy4j.sauth.enabled=true
easy4j.sauth.server=true
easy4j.sauth.register-to-nacos=false
easy4j.sauth.jwt-secret=${SAUTH_JWT_SECRET}
easy4j.sauth.username=standalone
easy4j.sauth.username-cn=Local Demo
easy4j.sauth.password=${SAUTH_PASSWORD}
```

启动前设置 `SAUTH_PASSWORD` 和 `SAUTH_JWT_SECRET`。固定账号无需插入数据库。默认仍建 `sys_sec_user` 和 `sys_sec_session`，其他登录名会继续查用户表。没有权限加载器时角色和权限为空。切换到用户池时移除 `username`、`username-cn`、`password`。

用 PowerShell 验证，按实际端口及上下文调整 `$base`。查询身份应返回 `standalone`，退出后原令牌失效。

```powershell
$base = 'http://127.0.0.1:9091'
$body = @{ username = 'standalone'; password = $env:SAUTH_PASSWORD } | ConvertTo-Json
$login = Invoke-RestMethod "$base/sauth/login" -Method Post -ContentType 'application/json' -Body $body
if (-not $login.data.token) { throw $login.message }
$headers = @{ 'X-Access-Token' = $login.data.token }
try {
    $me = Invoke-RestMethod "$base/sauth/me" -Headers $headers
    if ($me.data.username -ne 'standalone') { throw $me.message }
    $me.data
} finally {
    Invoke-RestMethod "$base/sauth/logout" -Method Post -Headers $headers
}
```

## 内置账号与业务权限

适合已有角色、菜单或权限表，只用 Easy4j 管理登录凭据和会话的应用。默认建用户表和会话表，空库不会生成初始账号。先通过账号同步流程写入可用的 `sys_sec_user` 账号、密码摘要和盐。需要用网页创建账号时选[管理控制台](#管理控制台)。

```properties
easy4j.sauth.enabled=true
easy4j.sauth.server=true
easy4j.sauth.register-to-nacos=false
easy4j.sauth.jwt-secret=${SAUTH_JWT_SECRET}
easy4j.sauth.user-impl-type=default
easy4j.sauth.rbac-enabled=false
easy4j.sauth.cache-authority=false
```

在配置类注册 [LoadAuthorityByDb](src/main/java/io/github/lbkones/sauth/core/loadauthority/LoadAuthorityByDb.java)。下例仅用于联调，实际应用按用户名查询业务权限表。将 `lin` 换成已有登录名，用该账号登录后检查 `/sauth/me` 的 `roles` 和 `permissions`。

```java
/**
 * 仅为联调账号授予订单读取权限，其他账号返回空集合。
 *
 * @return 每次查询独立构造授权结果的加载器
 */
@Bean
LoadAuthorityByDb orderAuthorities() {
    return username -> {
        if (!"lin".equals(username)) {
            return Set.of();
        }
        SecurityAuthority grant = new SecurityAuthority();
        grant.setRoleCode("operator");
        grant.setAuthorityCode("order:read");
        grant.setEnabled(true);
        return Set.of(grant);
    };
}
```

导入 `org.springframework.context.annotation.Bean`、`java.util.Set`、`io.github.lbkones.sauth.core.loadauthority.LoadAuthorityByDb` 和 `io.github.lbkones.sauth.domain.SecurityAuthority`。未启用的授权项会被过滤。只有启用 Redis 且 `cache-authority=true` 时才使用外部权限缓存，按用户名缓存不适合区分租户。

## 复用应用已有用户和权限

保留业务用户表和授权表。以下配置只建 `sys_sec_session`，需要同时提供用户和权限加载器。

```properties
easy4j.sauth.enabled=true
easy4j.sauth.server=true
easy4j.sauth.register-to-nacos=false
easy4j.sauth.jwt-secret=${SAUTH_JWT_SECRET}
easy4j.sauth.user-impl-type=extra
easy4j.sauth.rbac-enabled=false
easy4j.sauth.session-storage-type=db
easy4j.sauth.cache-authority=false
```

| Spring Bean | 实现要求 |
| --- | --- |
| [LoadUserByDb](src/main/java/io/github/lbkones/sauth/core/loaduser/LoadUserByDb.java) | 在 `loadUserByUserName(req)` 中按 `req.getUsername()` 查询，未找到返回 `null`。每次返回独立的 `SecurityUser`，填写稳定的 `userId`、`username`、`password` 摘要和 `pwdSalt` |
| [IPwdEncryptionService](src/main/java/io/github/lbkones/sauth/encryption/IPwdEncryptionService.java) | 仅在业务摘要算法不同于[默认实现](src/main/java/io/github/lbkones/sauth/encryption/PwdEncryptionService.java)时替换。登录时将 `encrypt(输入密码, 已加载用户)` 的结果与数据库中的密码摘要比对 |
| `LoadAuthorityByDb` | 沿用[业务权限示例](#内置账号与业务权限)，按业务规则检查成员关系，返回当前用户的有效授权 |

按实际账号状态映射 `enabled`、`accountNonLocked`、`accountNonExpired` 和 `credentialsNonExpired`。正常账号四项均为 `true`。验证正常登录、停用账号被拒绝及无权限账号无法访问受限接口。多标识、密码锁定和验证码等内置登录策略依赖用户池，外部账号由业务认证器实现相应校验。

## 内置租户 RBAC

只需要登录和租户权限 API 时引入 `ej-sauth` 即可。以下配置使用内置用户池、数据库会话和请求头令牌。

```properties
easy4j.sauth.enabled=true
easy4j.sauth.server=true
easy4j.sauth.register-to-nacos=false
easy4j.sauth.user-impl-type=default
easy4j.sauth.rbac-enabled=true
easy4j.sauth.jwt-secret=${SAUTH_JWT_SECRET}
easy4j.sauth.session-storage-type=db
easy4j.sauth.session-expire-time-seconds=10800
easy4j.sauth.session-refresh-time-remaining=600
easy4j.sauth.token-use-cookie=false
```

首次建两张认证表和十四张授权表。普通启动不会创建租户、管理员或业务账号，固定账号配置在此模式下不生效。已有数据可直接[验证权限](#从登录到接口鉴权)，空库可按下一节初始化。

## 管理控制台

沿用[内置租户 RBAC](#内置租户-rbac)。在同一个应用引入 [ej-sauth-admin 和 ej-console](../ej-sauth-admin/README.md#接入)，前者已传递引入 `ej-sauth`。追加以下配置。

```properties
easy4j.console.enabled=true
easy4j.console.username=${CONSOLE_USERNAME}
easy4j.console.password=${CONSOLE_PASSWORD}
```

运维账号可管理所有租户，应单独设置凭据并限制控制台访问范围。打开 `/e4j/console/index.html`，进入「身份与访问管理」。

1. 在「用户池管理」创建全局账号 `lin`，按需登记邮箱、手机号和身份证号。默认密码长度为 12～128 位。
2. 创建并选择租户 `1001`。在「成员管理」点「加入已有账号」，选择 `lin`。仅创建用户池账号不会获得租户权限。
3. 在「资源权限」创建接口资源 `order:read`。在「角色管理」创建 `operator` 并授予该资源，再为成员分配此角色。
4. 在「接入调试 → API 文档」登录并查询当前身份。检查租户编号、角色和权限，取消授权后用原令牌再次检查。

需要上传应用图标时额外引入 `ej-storage`。本机示例可追加以下配置，多实例部署请使用共享存储。详见[存储配置](../ej-storage/README.md)和[管理接口](../ej-sauth-admin/README.md)。

```properties
easy4j.storage.url=local:${user.dir}/.easy4j-storage
```

## 从登录到接口鉴权

以下请求对应上面的租户和账号，使用默认请求头模式。所有地址相对于应用上下文路径。发送 `POST /sauth/login`，请求类型为 `application/json`。

```json
{"tenantId":1001,"username":"lin","password":"<创建账号时设置的密码>"}
```

| 操作 | 请求与预期结果 |
| --- | --- |
| 获取令牌 | 登录成功后读取 `data.token`。后续请求携带 `X-Access-Token: <token>` |
| 核对身份 | `GET /sauth/me` 返回当前账号、租户、角色和权限 |
| 检查租户授权 | `GET /sauth/check?permission=order%3Aread` 的 `data` 应为 `true`。撤销角色的该项授权后应为 `false` |
| 切换租户 | 多个有效租户时明确传入 `tenantId` 重新登录。单一有效租户可省略 |
| 注销会话 | `POST /sauth/logout`，再用原令牌请求 `/sauth/me` 应失败 |

[双租户演示](../../ej-texample/ej-console-example/README.md#用-powershell-对比两个租户)预置了账号 `lin`。用同一账号分别登录，`order:read` 在租户 `1001` 返回 `true`，在 `1002` 返回 `false`。

在业务控制器上标注权限。下例对应上面的 `operator` 角色和 `order:read` 资源，注解位于 `io.github.lbkones.sauth.annotations`。

```java
/**
 * 验证订单运营人员或管理员是否同时拥有订单读取权限。
 *
 * @return 通过角色和权限检查后返回 true
 */
@HasRole({"operator", "admin"})
@HasPermission("order:read")
@GetMapping("/orders/access")
public boolean orderAccess() {
    return true;
}
```

- 默认扫描启动类所在包。控制器分散在多个包时设置 `easy4j.sauth.scan-package-prefix=com.example.orders,com.example.reports`。公开接口用 `@NoLogin`，明确声明的角色和权限限制在扫描范围外也会生效。
- 同类注解优先使用方法的非空规则，再取类上的规则。角色和权限同时出现时均须通过。单个注解内默认满足一项即可，`and = true` 要求全部满足，`@HasPermission(group = "order")` 按权限组匹配。
- 资源路径用于展示和显式匹配。仍需给业务接口加注解，并按可信身份中的租户编号过滤业务数据。Java 调用可用 `Easy4jAuth.login(username, password, tenantId)`、`getUser()` 和 `getOnlineUser()`。更多请求、错误码与脚本见[业务接入 API](API.md)。

## 登录安全策略

在[内置账号](#内置账号与业务权限)或[租户 RBAC](#内置租户-rbac)上追加。默认只允许用户名加密码，关闭验证码、错误统计、锁定和定期改密。下例允许四种标识，连续输错 5 次锁定 15 分钟，密码 90 天到期。

```properties
easy4j.sauth.login.identifiers=username,email,phone,idCard
easy4j.sauth.login.password-template=strong
easy4j.sauth.login.password-max-days=90
easy4j.sauth.login.max-failures=5
easy4j.sauth.login.lock-seconds=900
easy4j.sauth.login.captcha=true
easy4j.sauth.login.slider=false
easy4j.sauth.login.challenge-seconds=120
```

| 需求 | 配置和行为 |
| --- | --- |
| 多标识密码登录 | 在用户池维护对应字段。请求的 `username` 填实际值，`identifier` 可显式选 `username`、`email`、`phone`、`idCard`。自动识别命中多个账号时拒绝登录 |
| 密码复杂度 | `basic` 至少 8 位，默认 `standard` 至少 12 位，`strong` 至少 12 位且含大小写英文字母和数字，`strict` 至少 14 位且另含符号。最长 128 位。创建、重置和到期改密时检查 |
| 自定义正则 | 将上例模板替换为 `easy4j.sauth.login.password-template=custom`，再设置 `easy4j.sauth.login.password-regex=^(?=.*[A-Za-z])(?=.*[0-9]).{12,64}$` |
| 只统计错误 | 设置 `easy4j.sauth.login.count-failures=true` 和 `easy4j.sauth.login.max-failures=0`。正阈值自动开启统计。用户池可查看连续、累计次数及解锁 |
| 到期修改 | `password-max-days=0` 关闭。收到 `password_expired` 后同时提交原密码和 `newPassword`。启用挑战时重新获取挑战 |
| 图形和滑块 | 可单独或同时开启。先请求 `GET /sauth/challenge`，提交 `challengeId` 和已启用的 `captcha`、`slider`。每次提交后重新取图 |

### 邮箱验证码登录

先在用户池登记已核实的邮箱，提供 [LoginMailSender](src/main/java/io/github/lbkones/sauth/login/LoginMailSender.java) Bean，或引入 `spring-boot-starter-mail` 并[配置 Spring 邮件服务](LOGIN.md#邮箱验证码)。缺少发送器时启用此功能会导致启动失败。

```properties
easy4j.sauth.login.email-code=true
easy4j.sauth.login.email-code-seconds=300
easy4j.sauth.login.resend-seconds=60
# Spring 邮件默认使用 spring.mail.username，指定其他发件地址时取消下一行注释
# easy4j.sauth.login.mail-from=${MAIL_FROM}
```

1. `POST /sauth/email-code` 提交 `{"username":"lin@example.org","tenantId":1001}`。
2. `POST /sauth/login` 提交同一邮箱、租户和 `emailCode`，省略 `password`。启用挑战时，两步分别携带新的挑战答案。

邮箱加密码由 `identifiers` 中的 `email` 开启，邮箱加验证码由 `email-code` 独立开启。可用 `GET /sauth/login-options` 或「接入调试 → API 文档 → 用户登录」核对生效选项。完整范围、投递限制及请求字段见[登录策略](LOGIN.md)。

## 会话与 Cookie

**数据库会话**为默认值 `easy4j.sauth.session-storage-type=db`。会话有效期 `session-expire-time-seconds` 默认 10800 秒，令牌校验时剩余时间不超过 `session-refresh-time-remaining`（默认 600 秒）触发续期。需要在管理页枚举和撤销在线会话时使用该模式。

**Redis 会话**需要同时启用 Redis 并将会话存储改为 `redis`。下例使用本机单节点，替换现有的 `session-storage-type`。

```properties
easy4j.redis-enable=true
easy4j.redis-connection-type=Single
easy4j.redis-server-url=127.0.0.1:6379
easy4j.sauth.session-storage-type=redis
```

只开启 Redis 仍使用数据库会话。只指定 `redis` 而未启用 Redis 组件也会选用数据库。用户、授权和验证码数据仍按需使用主库。Redis 和自定义会话由相应存储负责枚举和撤销。

**重复登录**由 `easy4j.sauth.session-repeat-strategy` 控制，适用于非 RBAC 且能按用户名查询旧会话的场景。默认 `default` 与 `public` 复用有效会话，`new` 新建，`reject` 拒绝重复登录，`kick` 撤销旧会话后新建。

**浏览器 Cookie**适用于 HTTPS 业务站点。将 `token-use-cookie` 改为 `true` 后，普通登录写入 `X-Access-Token` Cookie，后续使用同一浏览器会话。应用须配置 CSRF 防护。此项与 OAuth2 登录页的 SSO Cookie 独立。

```properties
easy4j.sauth.token-use-cookie=true
easy4j.sauth.token-use-cookie-httponly=true
easy4j.sauth.token-use-cookie-secure=true
easy4j.sauth.token-use-cookie-path=/
easy4j.sauth.token-use-cookie-same-site=Lax
# 默认不指定域名，仅在需要跨子域共享时设置
# easy4j.sauth.token-use-cookie-domain=example.org
```

## 提供统一登录和应用工作台

在[内置租户 RBAC](#内置租户-rbac)的认证端追加。保持 `server=true` 和 `user-impl-type=default`。以下两个时长是默认值，访问令牌的实际有效期还受登录会话限制。

```properties
easy4j.sauth.oauth2.server-enabled=true
easy4j.sauth.oauth2.code-ttl-seconds=90
easy4j.sauth.oauth2.access-token-ttl-seconds=3600
```

1. 在「应用管理」登记应用编码 `orders`、入口 `https://orders.example.org/start`、精确回调 `https://orders.example.org/callback` 和范围 `profile permissions`。将一次性显示的客户端密钥交给应用后端。
2. 关联成员、角色、机构或部门以授予入口可见性，另关联应用资源。仅关联资源不会让应用出现在工作台。
3. 打开 `/oauth2/login` 登录并查看 `/oauth2/workbench`。直达应用用 `/oauth2/login?tenant_id=1001&app=orders` 或 `/oauth2/login?client_id=<客户端标识>`。回调、授权码、PKCE、内省与撤销见[单点登录指南](OAUTH2.md)。

### 单独设置 SSO 登录策略

`easy4j.sauth.oauth2.login` 逐项继承 `easy4j.sauth.login`。下面将 SSO 密码登录限制为账号和邮箱，改用滑块，保留普通入口的锁定和到期设置。

```properties
easy4j.sauth.oauth2.login.identifiers=username,email
easy4j.sauth.oauth2.login.captcha=false
easy4j.sauth.oauth2.login.slider=true
easy4j.sauth.oauth2.login.email-code=false
```

对比 `GET /sauth/login-options` 的 `data` 和 `GET /oauth2/login-options` 的 JSON。两端共享账号锁定状态，新密码必须同时满足两端启用的复杂度规则。SSO 提交使用同源表单和 `X-Easy4j-SSO: 1`，字段名见[请求流程](LOGIN.md#请求流程)。

### 定制登录页面

下例由接入应用提供资源。只改文案时保留前两项，使用默认布局时省略 `portal-template`。指定的模板和样式文件放在 `src/main/resources/portal/`，缺失会导致启动失败。

```properties
easy4j.sauth.oauth2.portal-title=Orders
easy4j.sauth.oauth2.portal-hint=Sign in to continue
easy4j.sauth.oauth2.portal-logo=../assets/logo.svg
easy4j.sauth.oauth2.portal-css=classpath:/portal/app.css
easy4j.sauth.oauth2.portal-template=classpath:/portal/app.html
```

Logo 由同源可匿名访问的路径提供。模板可用 `{{loginForm}}` 复用内置表单，也可注册 `OAuthPortalCustomizer` 按租户、客户端或应用选择页面。见[模板、样式与扩展示例](PORTAL.md)。

## OAuth2 访问令牌

**资源端**接收 `Authorization: Bearer <access_token>`，向授权端调用内省接口。下例作为独立应用运行，使用本地账号映射和租户权限。这里的 `server=true` 用于装配本地认证和 RBAC，`oauth2.server-enabled=false` 表示本应用不签发 OAuth2 令牌。

```properties
easy4j.sauth.enabled=true
easy4j.sauth.server=true
easy4j.sauth.register-to-nacos=false
easy4j.sauth.user-impl-type=default
easy4j.sauth.rbac-enabled=true
easy4j.sauth.jwt-secret=${SAUTH_JWT_SECRET}
easy4j.sauth.oauth2.server-enabled=false
easy4j.sauth.oauth2.introspection-uri=https://id.example.org/oauth2/introspect
easy4j.sauth.oauth2.client-id=${SAUTH_CLIENT_ID}
easy4j.sauth.oauth2.client-secret=${SAUTH_CLIENT_SECRET}
easy4j.sauth.oauth2.audience=${SAUTH_CLIENT_ID}
easy4j.sauth.oauth2.required-scope=profile
```

- 内置客户端使用 HTTPS、Basic 凭据和表单。连接超时 3 秒，读取超时 5 秒，禁止重定向。要求 `active=true`、`sub` 非空、`aud` 匹配，按返回值检查 `exp` 和 `nbf`。可省略 `required-scope`，配置时填写单个完整作用域。外部签发方的 `audience` 按其约定填写。
- 将 `sub` 唯一映射到本地可用账号的 `map_code`。内置授权端的 `sub` 为 `租户编号:用户编号`。一个账号需要映射多个主体、使用外部用户表或多个签发方时，注册 [OAuth2IdentityProvider](src/main/java/io/github/lbkones/sauth/authentication/OAuth2IdentityProvider.java)，在 `authenticate(token)` 中完成校验，返回请求专用的 `SecurityUser`，无效时返回 `null`。
- 在「接入调试 → API 文档 → 令牌内省」选择已签发密钥且配置回调的有效客户端，核对主体与受众。再用 Bearer 令牌请求资源端 `GET /sauth/me`。令牌绑定的 `tenant_id` 不允许改写，未绑定且账号属于多个租户时携带 `X-Tenant-Id: 1001`。权限取自资源端，本次请求不创建本地会话，撤销令牌由签发方负责。

## 通过 ej-rpc 远程鉴权

适合多个业务服务共用认证中心。两端都引入同版本的 `ej-sauth`、[ej-rpc](../ej-rpc/readme.md)，使用 `@EnableEasy4jRpc`。以下为单机双进程示例，两个进程各自配置 HTTP 端口，`19091` 是认证端的 RPC 端口。

### 认证端

在 RPC 扫描包内继承 `SauthRpcProvider`，注入 `SecurityService`、`SessionStrategy`，用 `@RpcService(serviceName = "easy4j-ns-server")` 导出。可直接参考 [ExampleSauthProvider](../../ej-texample/ej-console-example/src/main/java/io/github/lbkones/consoleexample/identity/ExampleSauthProvider.java)。准备好租户与账号，管理控制台按需加在这一端。

```properties
easy4j.sauth.enabled=true
easy4j.sauth.server=true
easy4j.sauth.register-to-nacos=false
easy4j.sauth.user-impl-type=default
easy4j.sauth.rbac-enabled=true
easy4j.sauth.jwt-secret=${SAUTH_JWT_SECRET}
easy4j.rpc.register-type=none
easy4j.rpc.server.bind-address=127.0.0.1
easy4j.rpc.server.port=19091
```

### 业务端

```properties
easy4j.sauth.enabled=true
easy4j.sauth.server=false
easy4j.sauth.rbac-enabled=false
easy4j.sauth.client-transport=ej-rpc
easy4j.sauth.rpc-service-name=easy4j-ns-server
easy4j.rpc.server.disabled=true
easy4j.rpc.register-type=none
easy4j.rpc.reference.easy4j-ns-server.url=easy4j://127.0.0.1:19091?retryMaxCount=0
```

- 在认证端登录，携带 `X-Access-Token` 请求业务端带权限注解的接口。业务端可用 `Easy4jAuth.getOnlineUser()`、`refreshToken(...)` 和 `logout()`，远端调用失败不会改走 Nacos。
- 业务端默认不开放 `/sauth/login`。[双进程示例](../../ej-texample/ej-console-example/README.md#双进程验证-ej-rpc-鉴权)在[客户端配置类](../../ej-texample/ej-console-example/src/main/java/io/github/lbkones/consoleexample/app/SauthRpcConfig.java)显式注册了控制器。普通密码可调用 `Easy4jAuth.login(username, password, tenantId)`，需要图形、滑块或邮箱验证码时走认证端 HTTP 接口。
- 仅在可信网络开放 RPC。使用注册中心时移除直连 URL 和回环监听限制，两端改为相同的 RPC 注册中心配置。导出名、`rpc-service-name`、引用配置中的服务名须一致。`sauth.register-to-nacos` 和 `rpc.register-type` 分别控制内部 HTTP 注册和 RPC 注册。

示例中使用 `lin` 分别登录两个租户，调用业务端 `GET /example/sauth/orders`。租户 `1001` 返回 `["1001","lin"]`，租户 `1002` 返回权限不足 `A00051`。注销后用原令牌重试，均返回会话失效 `A00035`。

## 通过 Nacos 使用内部 HTTP 接口

适用于已有的非租户系统。两端引入 `ej-sauth` 和 `ej-spring-cloud-registry-nacos`（`sca-spring-boot-starter` 已包含后者），启用 `@EnableEasy4jDiscoveryClient`。内部接口可读写会话和加载账号，只向受信业务服务开放。需要远端校验租户及权限时选择 [ej-rpc](#通过-ej-rpc-远程鉴权)。

两端共用以下[注册中心配置](../ej-spring-cloud/readme.md#nacos-注册中心)。示例只使用注册发现，已有配置中心时保留原有的 `nacos-config-enable`。`NACOS_ADDR` 填 `主机:端口`，`NACOS_NAMESPACE` 填命名空间 ID。

```properties
easy4j.enable-sca=true
easy4j.nacos-config-enable=false
easy4j.nacos-discovery-enable=true
easy4j.nacos-url=${NACOS_ADDR}@${NACOS_USERNAME}:${NACOS_PASSWORD}
easy4j.nacos-namespace=${NACOS_NAMESPACE}
easy4j.sauth.enabled=true
easy4j.sauth.rbac-enabled=false
easy4j.sauth.jwt-secret=${SAUTH_JWT_SECRET}
```

**认证端追加**以下配置，用户及授权加载器见[内置账号与业务权限](#内置账号与业务权限)。允许注册后，在 Nacos 的 `easy4j-sauths` 分组应能看到 `easy4j-ns-server`。

```properties
easy4j.server-name=identity-service
easy4j.server-port=9091
easy4j.force-register-to-registry=true
easy4j.sauth.server=true
easy4j.sauth.register-to-nacos=true
```

**业务端追加**以下配置。保留服务发现，关闭本应用的认证内部接口。Nacos 账号只用于注册发现，用户登录和权限校验由认证端处理。

```properties
easy4j.server-name=order-service
easy4j.server-port=9092
easy4j.sauth.server=false
easy4j.sauth.register-to-nacos=false
easy4j.sauth.client-transport=nacos
```

先升级认证端，再切换业务端。默认客户端在 `Easy4jAuth.login(...)` 时请求认证端的 `POST /sauth/login`，取得令牌后调用受保护的 `POST /sauth/remote/identity` 获取当前身份和权限。该内部接口只允许受信服务访问，两个服务之间应加密传输。业务端不会自动提供登录接口。

联调时可在认证端完成[邮箱验证码登录](LOGIN.md#邮箱验证码)，按业务端配置用 `X-Access-Token` 请求头或同名 Cookie 访问受保护的订单接口。退出后用原令牌重试应被拒绝。需要图形验证码、滑块或改密时同样从认证端登录。

## 开放接口和认证扩展

- `@OpenApi` 默认读 `Authorization`，使用自有 Bearer 解析器时指定 `bearerImpl`。普通业务接口接收 OAuth2 令牌时按[资源端内省](#oauth2-访问令牌)配置。
- 已有固定口令集成可设置 `easy4j.sauth.access-tokens[0].token=${SAUTH_API_TOKEN}`，环境变量按 `口令.账号.显示名` 填写。仅配置列表不会自动校验任意入站请求，接入前核对 [OpenApi](src/main/java/io/github/lbkones/sauth/annotations/OpenApi.java) 的认证类型和业务入口。
- 自定义认证注册 `AuthenticationCore` Bean，用唯一的 `getName()` 配合 `Easy4jAuth.authentication(user, type, callback)`。Spring Bean 优先于同名内置及 SPI 实现，请求状态放在 `AuthenticationContext` 中。会话、授权和上下文可分别扩展 `SessionStrategy`、`SecurityAuthorization`、`SecurityContext`。
- 启用增强登录后，Basic 和密码直接申请 JWT 的入口会被拒绝。常规登录走 `POST /sauth/login`，应用自定义认证入口须自行执行相应校验。

## 数据与迁移

服务端通过 `SauthSqlFileSpi` 声明实体。启用 Easy4j Flyway 策略时，`OrmInternal.exeAll` 在主库 `repair()` 和 `migrate()` 前调用 `DynamicDDL.autoDDLByJavaClass(true)`，首份迁移即可用表。否则在单例初始化后、Web 监听前执行。

| 初始化项 | 自动选择条件 | 内容 |
|---|---|---|
| `DB_AUTH_USER` | 默认用户实现 | `sys_sec_user` |
| `DB_AUTH_LOGIN` | 使用内置用户池，且普通登录或已启用的 SSO 登录需要图形、滑块、邮箱验证码中的任一项 | `sys_sec_login_proof` |
| `DB_AUTH_USER_SESSION` | 数据库会话，含 Redis 组件未启用时的回退 | `sys_sec_session` |
| `DB_AUTH_RBAC` | `easy4j.sauth.rbac-enabled=true` | 下面的十四张租户授权表 |
| `DB_AUTH_OAUTH` | 默认用户、内置 RBAC 且开启 `oauth2.server-enabled` | `sys_sec_oauth_grant` |

客户端及未启用认证的服务不自动建表。自定义数据库会话 Bean 应声明具体返回类型，便于迁移前识别 `DbSessionStrategy` 子类。需要提前用表时，在数据源就绪后按上表选择对应的调用。

```java
OrmInternal.initDb(SqlFileEnums.DB_AUTH_USER);
OrmInternal.initDb(SqlFileEnums.DB_AUTH_LOGIN);
OrmInternal.initDb(SqlFileEnums.DB_AUTH_USER_SESSION);
OrmInternal.initDb(SqlFileEnums.DB_AUTH_RBAC);
OrmInternal.initDb(SqlFileEnums.DB_AUTH_OAUTH);
```

按传入项执行，同一数据源跳过已完成项。`easy4j.disabled.db.autoddl=true` 同时关闭自动与显式初始化，须预建表。运行期使用 `ej-db-access` ORM 与参数绑定。

| 实体表 | 用途 |
| --- | --- |
| `sys_sec_user` | 全局账号，登录名唯一，`extra` 跳过。密码策略使用 `pwd_error_count`、`pwd_failure_total`、`pwd_locked_until`、`pwd_changed_at` |
| `sys_sec_login_proof` | 图形、滑块或邮箱验证码启用时存储一次性凭据与邮件频控 |
| `sys_sec_session` | 数据库会话，包含租户、设备、访问摘要和过期时间 |
| `sys_sec_tenant` / `sys_sec_member` | 租户与全局账号的成员关系 |
| `sys_sec_role` / `sys_sec_permission` | 租户内唯一的角色与菜单、按钮、接口资源 |
| `sys_sec_user_role` / `sys_sec_role_perm` | 成员角色与角色资源关联，按租户约束唯一性 |
| `sys_sec_org` / `sys_sec_dept` | 机构及机构内的多级部门，成员按租户记录机构、部门、工号和职务 |
| `sys_sec_app` / `sys_sec_app_link` | 应用入口、图标、客户端配置及成员、机构、部门、角色、资源的双向关联 |
| `sys_sec_oauth_grant` | 一次性授权码和访问令牌摘要、会话密文、范围、租户、用户和过期时间 |
| `sys_sec_dict` / `sys_sec_dict_item` | 业务字典与可排序、启停的字典项 |
| `sys_sec_setting` | 分租户的业务配置，默认仅管理员可见 |
| `sys_sec_audit` | 已提交的管理操作、对象、操作者和时间 |

应用表增加 `icon_url`、`client_id`、`client_secret_hash`、`secret_issued_at`、`redirect_uri` 和 `allowed_scopes`。旧记录可通过管理页签发密钥，明文仅显示一次。图标引用 [ej-storage](../ej-storage/README.md) 返回的固定相对地址，按需独立启用。

### 主键与唯一性

内置账号、数据库会话与 RBAC 共十六张表。授权服务另建凭据表，启用登录挑战或邮件校验时再建一次性验证表。用户、会话及下列十二张表使用自增编号。租户编号由管理端指定，审计事件编号由应用生成。用户登录名和会话访问摘要分别受唯一索引保护。

| 表 | 自增主键 | 联合唯一索引列 |
| --- | --- | --- |
| `sys_sec_member` | `member_id` | `tenant_id, user_id` |
| `sys_sec_role` | `role_id` | `tenant_id, role_code` |
| `sys_sec_permission` | `permission_id` | `tenant_id, permission_code` |
| `sys_sec_user_role` | `user_role_id` | `tenant_id, user_id, role_code` |
| `sys_sec_role_perm` | `role_perm_id` | `tenant_id, role_code, permission_code` |
| `sys_sec_org` | `org_id` | `tenant_id, org_code` |
| `sys_sec_dept` | `dept_id` | `tenant_id, dept_code` |
| `sys_sec_app` | `app_id` | `tenant_id, app_code`，`client_id` 另有全局唯一索引 |
| `sys_sec_app_link` | `app_link_id` | `tenant_id, app_code, target_type, target_code` |
| `sys_sec_dict` | `dict_id` | `tenant_id, dict_code` |
| `sys_sec_dict_item` | `item_id` | `tenant_id, dict_code, item_code` |
| `sys_sec_setting` | `setting_id` | `tenant_id, setting_code` |

不同租户可复用业务编码。机构统一社会信用代码 `credit_code` 另设全库唯一索引，写入时去除首尾空白、转为大写并检查 18 位字符格式。联表同时匹配租户编号和业务字段。

### 组织、应用与扩展信息

- 一个账号在每个租户可单独设置任职信息，也可暂不分配组织。部门隶属一个机构，上级部门必须在同一机构内。机构、所在部门或上级部门停用后，该成员在此租户下一次鉴权时会被拒绝。
- 应用通过成员、机构、所在部门及其上级部门、角色决定入口可见性。应用内权限取应用关联资源与成员已有权限的交集。应用负责人不自动获得访问权限。业务接口仍需独立鉴权。
- 字典和配置按可信的当前租户读取。字典与字典项都需启用。配置需同时启用并发布，适合页大小等业务参数，不能用于保存凭据或覆盖启动配置。
- 十四张 RBAC 表均有 `extra_json`，管理请求的 `extraJson` 为 JSON 对象文本。允许嵌套，拒绝重复键和非对象根节点，压缩后最多 4096 个 UTF-8 字节。更新时省略该字段保留原值，传入 `"{}"` 清空。审计扩展由服务写入。
- 扩展信息使用 `@JdbcColumn(toJson = true)` 和 `RbacJsonHandler`。H2、MySQL 使用 JSON，PostgreSQL 使用 JSONB，其他方言由自动建表映射到相应文本类型。上线前检查已有数据及列宽，具体维护方式见[管理端说明](../ej-sauth-admin/README.md)。

### 菜单层级

`sys_sec_permission.parent_code` 指向本租户的上级菜单编码。仅 `menu` 类型可设置上级，空值表示顶级菜单。拖动会重新分配目标同级的 `sort_order`，保留被移动菜单的下级和授权。删除或改为其他类型前需先迁走下级。已有数据库启用自动 DDL 后重启可补齐该列，原菜单默认都在顶层。

### 排序与默认值

- 租户、成员、角色和资源使用 `sort_order` 升序。默认 0，允许负数，较小的值优先。同序时按租户编号、用户编号、角色编码、权限编码分别升序。成员顺序保存在租户关系中。用户角色和角色资源关系沿用对应定义的顺序。
- 角色和资源的排序用于内置授权结果、登录响应和 `/sauth/me`，不参与权限判定。会话按会话编号降序，审计按时间和事件编号降序。
- 租户、成员、角色和资源的 `active` 默认 1，资源类型默认 `api`。用户删除标记、密码错误次数和会话撤销标记默认 0。编辑时省略排序号或状态保留原值，显式传入 0 仍会生效。
- 新建记录时需要明确的归属、业务编码、名称和凭据。审计事件、操作者、操作对象和时间由管理服务写入。此类字段不使用占位符作为数据库默认值。

**升级前**用 `DynamicDDL.preview()` 检查主键、索引和列宽。当前版本直接读 `sys_sec_user`、`sys_sec_session`，不会搬迁旧表。自动 DDL 仅补表和列。复合主键、唯一索引和扩列须手工迁移，核对自增列、重复记录和排序列。`easy4j.disabled.db.autoddl=true` 影响整个应用。

## 常见问题

| 现象 | 优先检查 |
| --- | --- |
| `/sauth/login` 没有路由 | 请求是否发到 `enabled=true`、`server=true` 的认证端，是否使用 POST 和 JSON，地址是否包含应用上下文 |
| 能登录但没有权限 | 非 RBAC 检查 `LoadAuthorityByDb` 和每项的 `enabled`。RBAC 检查租户、成员、部门链、角色与资源是否都有效 |
| 控制台看不到「身份与访问管理」 | 同一应用是否包含 `ej-console`、`ej-sauth-admin`，已启用控制台、本地默认用户和内置 RBAC |
| 配置邮箱后没有发码入口 | 检查对应入口的 `email-code`、发送器和 `login-options`。仅在 `identifiers` 加入 `email` 只允许邮箱加密码 |
| SSO 能登录，工作台没有应用 | 检查账号所在租户、应用启用状态、入口地址及成员、角色或组织关联 |
| 内省有效，业务接口仍拒绝 | 核对资源端 `audience`、`required-scope`、`map_code`、租户成员关系和本地权限 |
| 升级后缺表或缺列 | 检查是否关闭全局自动 DDL，按[数据与迁移](#数据与迁移)核对当前模式实际需要的表 |
