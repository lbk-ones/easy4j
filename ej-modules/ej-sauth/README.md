# ej-sauth 身份认证与授权

按需组合账号来源、会话存储和授权方式，用 `@HasRole`、`@HasPermission` 保护 MVC 接口。[双租户演示](../../ej-texample/ej-console-example/README.md) · [业务接入 API](API.md)

## 选择部署方式

示例用 Easy4j 3.0.0、Java 17、Easy4j Starter 和已配置的数据源。`io.github.lbk-ones` 各模块版本须一致。

| 场景 | 依赖与配置 | 本地数据 |
| --- | --- | --- |
| 自有用户和权限 | `ej-sauth`，用户实现选 `extra`，提供两个加载器 | 选择数据库会话时仅建会话表 |
| 内置账号，业务系统提供权限 | `ej-sauth`，提供 `LoadAuthorityByDb` | 用户和会话 |
| 内置多租户 RBAC | `ej-sauth` 并开启 `sauth.rbac-enabled` | 用户、会话和十四张授权管理表 |
| 使用 ej-rpc 的业务客户端 | `ej-sauth`、`ej-rpc`，开启 `@EnableEasy4jRpc`，选择 `client-transport=ej-rpc` | 在远端校验凭据、维护会话及计算租户权限 |
| 需要网页管理 | [ej-sauth-admin](../ej-sauth-admin/README.md) 传递引入 `ej-sauth`，另引入 `ej-console` 并开启控制台 | 沿用内置用户和授权表 |

从两套 `application.properties` 中选一套。通过 `Easy4j.getEjSysProperties().getSauth()` 读取配置。JWT 密钥、会话有效期和续期窗口须迁到 `easy4j.sauth`，旧顶层键失效。

## 最小使用 · 固定账号登录

引入 `io.github.lbk-ones:ej-sauth`，设置 `SAUTH_PASSWORD` 并重启。已有内置表账号可省略最后两项。

```properties
easy4j.sauth.enabled=true
easy4j.sauth.server=true
easy4j.sauth.register-to-nacos=false
easy4j.sauth.username=standalone
easy4j.sauth.password=${SAUTH_PASSWORD}
```

```powershell
$base = 'http://127.0.0.1:9091'
$body = @{ username = 'standalone'; password = $env:SAUTH_PASSWORD } | ConvertTo-Json
$login = Invoke-RestMethod "$base/sauth/login" -Method Post -ContentType 'application/json' -Body $body
if (-not $login.data.token) { throw $login.message }
$headers = @{ 'X-Access-Token' = $login.data.token }
Invoke-RestMethod "$base/sauth/me" -Headers $headers
Invoke-RestMethod "$base/sauth/logout" -Method Post -Headers $headers
```

请按实际应用端口调整 `$base`。此模式只创建 `sys_sec_user` 和 `sys_sec_session`，固定账号无需预先插入用户表。没有权限加载器时返回空角色与权限，带有授权限制的接口仍会拒绝访问。

## 完整使用 · 租户 RBAC、数据库会话与管理界面

引入同版本的 `ej-sauth-admin` 和 `ej-console`。准备独立的运维账号、密码和强随机 JWT 密钥，分别放在下列占位符对应的环境变量中。普通业务账号通过管理页创建，内置 RBAC 不读取固定账号。

```properties
# 认证服务与用户来源
easy4j.sauth.enabled=true
easy4j.sauth.server=true
easy4j.sauth.register-to-nacos=false
easy4j.sauth.user-impl-type=default
easy4j.sauth.rbac-enabled=true

# 数据库会话与请求头令牌
easy4j.sauth.session-storage-type=db
easy4j.sauth.token-use-cookie=false
easy4j.sauth.session-expire-time-seconds=10800
easy4j.sauth.session-refresh-time-remaining=600
easy4j.sauth.jwt-secret=${SAUTH_JWT_SECRET}

# 独立管理页面使用运维账号
easy4j.console.enabled=true
easy4j.console.username=${CONSOLE_USERNAME}
easy4j.console.password=${CONSOLE_PASSWORD}
```

打开 `/e4j/console/index.html`，进入「身份与访问管理」。创建租户 1001、资源 `order:read`、角色 `operator` 和成员 `lin`，把资源授予角色，再把角色分配给成员。普通启动不创建默认管理员。

在接口上标注 `@HasPermission("order:read")`，登录后携带令牌访问。撤销授权后，原令牌下一次访问应被拒绝。首次自动建表包含两张认证表和十四张授权表，会话按租户隔离。

## 按需选配

```properties
# 自有账号和权限加载器。启用前提供 LoadUserByDb 和 LoadAuthorityByDb
easy4j.sauth.user-impl-type=extra
easy4j.sauth.rbac-enabled=false
easy4j.sauth.cache-authority=false
easy4j.sauth.session-repeat-strategy=default
easy4j.sauth.scan-package-prefix=com.example.orders,com.example.reports
```

```properties
# 固定账号显示名，配合最小配置使用
easy4j.sauth.username-cn=本地测试用户
# 开放接口的口令集合，环境变量按 口令.账号.显示名 的格式提供
easy4j.sauth.access-tokens[0].token=${SAUTH_API_TOKEN}
```

```properties
# HTTPS 应用可改用 Cookie，启用后由浏览器携带令牌，并应配置 CSRF 防护
easy4j.sauth.token-use-cookie=true
easy4j.sauth.token-use-cookie-httponly=true
easy4j.sauth.token-use-cookie-secure=true
easy4j.sauth.token-use-cookie-path=/
easy4j.sauth.token-use-cookie-same-site=Lax
# 默认不指定域名，确需跨子域共享时才填写
# easy4j.sauth.token-use-cookie-domain=example.org
```

`enabled`、`server`、`rbac-enabled` 默认关闭。单体设 `easy4j.sauth.register-to-nacos=false` 关闭内部调用接口。分体部署默认 `easy4j.sauth.client-transport=nacos`，服务端开启 `register-to-nacos`，客户端启用认证。旧 HTTP 协议按用户名查询，不能选择租户。跨服务多租户可用 ej-rpc。

## 通过 ej-rpc 远程鉴权

两端引入同版本 `ej-sauth`、[ej-rpc](../ej-rpc/readme.md) 并启用 `@EnableEasy4jRpc`。凭据仅经可信内部网络传输，下例用本机回环地址。

### 认证端

在 RPC 扫描包内继承 `SauthRpcProvider`，注入 `SecurityService` 和 `SessionStrategy`，用 `@RpcService(serviceName = "easy4j-ns-server")` 显式导出。见 [ExampleSauthProvider](../../ej-texample/ej-console-example/src/main/java/example/identity/ExampleSauthProvider.java)。

```properties
easy4j.sauth.enabled=true
easy4j.sauth.server=true
easy4j.sauth.rbac-enabled=true
easy4j.sauth.register-to-nacos=false
easy4j.rpc.register-type=none
easy4j.rpc.server.bind-address=127.0.0.1
easy4j.rpc.server.port=19091
```

### 业务端

```properties
easy4j.sauth.enabled=true
easy4j.sauth.server=false
easy4j.sauth.client-transport=ej-rpc
easy4j.sauth.rpc-service-name=easy4j-ns-server
easy4j.rpc.server.disabled=true
easy4j.rpc.register-type=none
easy4j.rpc.reference.easy4j-ns-server.url=easy4j://127.0.0.1:19091?retryMaxCount=0
```

使用共享注册中心时，双方改用同一套 RPC 注册中心配置，移除直连 URL 和回环监听限制。`rpc-service-name` 默认 `easy4j-ns-server`，需与导出的服务名一致。`sauth.register-to-nacos` 只控制旧的内部 HTTP 注册，与 `rpc.register-type` 独立。

业务端沿用 `Easy4jAuth.login(username, password, tenantId)`、`Easy4jAuth.getOnlineUser()`、`Easy4jAuth.refreshToken(...)`、`Easy4jAuth.logout()` 和权限注解。密码登录、访问令牌及 JWT 验证由服务端完成，选择租户只发生在登录时。每次校验重新计算权限。客户端不接收密码摘要、盐或原始 JWT，按用户名退出只允许注销当前账号的本次会话。未注册 RPC 客户端或远程调用失败会直接报错，不自动改用 Nacos。

客户端默认不暴露认证 HTTP 路由。OAuth2 内省、自定义认证器和完整的组织、应用目录接口由认证端提供。运行[双进程示例](../../ej-texample/ej-console-example/README.md#双进程验证-ej-rpc-鉴权)可验证权限与撤销。

## 从登录到接口鉴权

1. `POST /sauth/login` 提交 JSON。多个有效租户必须指定 `tenantId`，仅一个时可省略。
2. 后续请求将 `data.token` 放入 `X-Access-Token`。用 `GET /sauth/me` 读取身份，`POST /sauth/logout` 注销。参数、返回字段、错误码与 PowerShell 脚本见[业务接入 API](API.md)。
3. Java 使用 `Easy4jAuth.login(username, password, tenantId)`、`Easy4jAuth.getUser()` 或 `Easy4jAuth.getOnlineUser()`。HTTP 登录只接受 POST。

```json
{"username":"lin","password":"Easy4j-demo-2026","tenantId":1001}
```

此账号仅在 `sauth-demo` 创建。业务接口见 [SauthDemo](../../ej-texample/ej-console-example/src/main/java/example/console/SauthDemo.java)。

```java
/**
 * 只有订单运营或管理员同时具备查询和导出能力时才能导出。
 *
 * @return 当前授权检查结果
 */
@HasRole({"operator", "admin"})
@HasPermission(value = {"order:read", "report:export"}, and = true)
@GetMapping("/orders/export")
public boolean exportOrders() {
    return true;
}
```

- 默认扫描启动类所在包，可用 `easy4j.sauth.scan-package-prefix` 指定多个逗号分隔的包前缀。公开入口用 `@NoLogin`。显式角色和权限限制优先执行。
- 同类注解优先使用非空方法规则，未指定时继承类规则。两个注解同时出现时均须通过。每个注解内默认满足一项即可，`and = true` 要求满足全部。`@HasPermission(group = "order")` 可以按权限组匹配。
- 资源路径用于展示和显式匹配。创建接口资源后仍需在业务方法上标注权限。业务表查询也要使用已认证身份的租户 ID 过滤，授权模块不会自动改写业务 SQL。
- 内置授权每次请求重新读取有效租户、成员、角色及资源。角色变更对下一次请求生效。切换租户时重新登录，各租户拥有独立令牌。空权限集合和停用的授权不能通过受限接口。

## OAuth2 访问令牌

**作为授权服务端**，在本地账号和租户 RBAC 基础上设置 `easy4j.sauth.oauth2.server-enabled=true`，通过 `/oauth2/login` 登录，或 `/oauth2/login?tenant_id=1001&app=orders` 直达已授权应用。应用登记、工作台、授权码与 PKCE、令牌内省及撤销见[单点登录接入指南](OAUTH2.md)。

**作为资源端**，按 [RFC 7662](https://www.rfc-editor.org/rfc/rfc7662.html) 内省令牌。可连接本模块的授权服务或兼容的外部身份提供商。下例使用内置服务签发的受众和范围。

```properties
easy4j.sauth.oauth2.introspection-uri=https://id.example.org/oauth2/introspect
easy4j.sauth.oauth2.client-id=${SAUTH_CLIENT_ID}
easy4j.sauth.oauth2.client-secret=${SAUTH_CLIENT_SECRET}
easy4j.sauth.oauth2.audience=${SAUTH_CLIENT_ID}
easy4j.sauth.oauth2.required-scope=profile
```

内省地址必须为 HTTPS，客户端使用 Basic 凭据提交表单。仅接受 `active=true`、具有非空 `sub` 且 `aud` 匹配的响应。若存在 `exp`、`nbf` 则检查时间窗口。`required-scope` 为可选的单个完整作用域。连接超时 3 秒，读取超时 5 秒，禁止重定向。校验失败或服务不可用时拒绝访问。

默认内省实现按外部 `sub` 匹配本地账号的 `map_code`，请通过账号同步流程维护映射，或提供自己的 `OAuth2IdentityProvider`。主体必须唯一对应可用用户。请求携带 `Authorization: Bearer <access_token>`。令牌含 `tenant_id` 时必须为正整数，不能由请求头改写。未绑定租户的多租户身份另带 `X-Tenant-Id: 1001`。本地权限仍由当前授权来源决定。此方式不创建本地会话，管理页不会列出外部令牌。

自有身份源可注册 `OAuth2IdentityProvider` Bean，实现 `authenticate(String token)`。请在实现内完成令牌验证，返回当前请求专用的 `SecurityUser`，无效令牌返回 `null`。多发行方应按发行方与主体联合映射。使用外部用户表时也应替换内省后的本地账号映射。

## 复用应用已有用户和权限

将 `easy4j.sauth.user-impl-type` 设为 `extra` 并提供 `LoadUserByDb` Bean。按 `req.getUsername()` 从可信存储加载独立用户对象，查无账号时返回 `null`。设置稳定的用户 ID、状态、密码摘要和盐。自己的摘要算法可以实现 `IPwdEncryptionService`。内置新账号使用 PBKDF2 和独立随机盐，旧盐格式继续走历史摘要校验。

关闭内置 RBAC 时，注册 `LoadAuthorityByDb` Bean，通过 `loadSecurityAuthoritiesByUsername(String username)` 返回 `Set<SecurityAuthority>`。角色填写 `roleCode`，权限填写 `authorityCode`，按需设置 `group`，生效项必须 `setEnabled(true)`。没有加载器时权限集合为空。外部多租户授权要在实现内验证成员关系，避免启用只按用户名缓存的 `easy4j.sauth.cache-authority`。

可将自己的 `AuthenticationCore` 实现注册成 Spring Bean，在 `getName()` 返回唯一类型名，通过 `Easy4jAuth.authentication(user, type, callback)` 使用。Bean 由当前容器管理并优先于同名内置及 SPI 实现，业务状态放在单次请求的 `AuthenticationContext` 中。

其他扩展点包括 `SessionStrategy`、`SecurityAuthorization`、`SecurityService` 和 `SecurityContext`。已有 `@OpenApi`、Basic、JWT、自定义认证入口仍可使用。Basic 适用于指定认证方式的 POST 入口，常规业务登录使用上文 JSON 接口。使用 JWT 时单独配置强随机 `easy4j.sauth.jwt-secret`。

## 数据与迁移

服务端通过 `SauthSqlFileSpi` 声明实体。启用 Easy4j Flyway 策略时，`OrmInternal.exeAll` 在主库 `repair()` 和 `migrate()` 前调用 `DynamicDDL.autoDDLByJavaClass(true)`，首份迁移即可用表。否则在单例初始化后、Web 监听前执行。

| 初始化项 | 自动选择条件 | 内容 |
|---|---|---|
| `DB_AUTH_USER` | 默认用户实现 | `sys_sec_user` |
| `DB_AUTH_USER_SESSION` | 数据库会话，含 Redis 组件未启用时的回退 | `sys_sec_session` |
| `DB_AUTH_RBAC` | `easy4j.sauth.rbac-enabled=true` | 下面的十四张租户授权表 |
| `DB_AUTH_OAUTH` | 显式启用本地 OAuth2 服务 | `sys_sec_oauth_grant` |

客户端及未启用认证的服务不自动建表。自定义数据库会话 Bean 应声明具体返回类型，便于迁移前识别 `DbSessionStrategy` 子类。需要提前用表时，在数据源就绪后执行以下调用。

```java
OrmInternal.initDb(SqlFileEnums.DB_AUTH_USER);
OrmInternal.initDb(SqlFileEnums.DB_AUTH_USER_SESSION);
OrmInternal.initDb(SqlFileEnums.DB_AUTH_RBAC);
OrmInternal.initDb(SqlFileEnums.DB_AUTH_OAUTH);
```

按传入项执行，同一数据源跳过已完成项。`easy4j.disabled.db.autoddl=true` 同时关闭自动与显式初始化，须预建表。运行期使用 `ej-db-access` ORM 与参数绑定。

| 实体表 | 用途 |
| --- | --- |
| `sys_sec_user` | 全局账号，登录名唯一，`extra` 跳过 |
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

数据库会话与 RBAC 共十六张表，开启 OAuth2 后新增第十七张，使用 `grant_hash` 作主键。用户、会话及下列十二张表使用自增编号。租户编号由管理端指定，审计事件编号由应用生成。用户登录名和会话访问摘要分别受唯一索引保护。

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

**会话**。`easy4j.sauth.session-storage-type=db` 使用数据库。`session-expire-time-seconds` 默认 10800 秒，剩余不超过 `session-refresh-time-remaining`（默认 600 秒）触发续期。各实例用相同的 `easy4j.sauth.jwt-secret` 签发和验签。Redis 模式须同时启用 Redis 并设存储为 `redis`。Redis 和自定义会话由对应存储负责枚举和撤销。
