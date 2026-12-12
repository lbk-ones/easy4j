# ej-sauth 身份认证与授权

在 Easy4j 应用中校验登录身份、管理会话，并用 `@HasRole` 和 `@HasPermission` 保护 MVC 接口。用户来源、会话存储和授权来源可以分别选择。想先看效果，运行 [双租户控制台示例](../../ej-texample/ej-console-example/README.md)。

## 选择部署方式

使用与应用相同版本的 `io.github.lbk-ones` 依赖。以下示例基于仓库 2.1.7，假定应用已使用 Easy4j Starter 并配置数据源。

| 场景 | 依赖与配置 | 本地数据 |
| --- | --- | --- |
| 自有用户和权限 | `ej-sauth`，用户实现选 `extra`，提供两个加载器 | 选择数据库会话时仅建会话表 |
| 内置账号，业务系统提供权限 | `ej-sauth`，提供 `LoadAuthorityByDb` | 用户和会话 |
| 内置多租户 RBAC | `ej-sauth` 并开启 `sauth.rbac-enabled` | 用户、会话和十四张授权管理表 |
| 使用 ej-rpc 的业务客户端 | `ej-sauth`、`ej-rpc`，开启 `@EnableEasy4jRpc`，选择 `client-transport=ej-rpc` | 在远端校验凭据、维护会话及计算租户权限 |
| 需要网页管理 | [ej-sauth-admin](../ej-sauth-admin/README.md) 传递引入 `ej-sauth`，另引入 `ej-console` 并开启控制台 | 沿用内置用户和授权表 |

全部认证选项由 `Easy4j.getEjSysProperties().getSauth()` 读取。以下两套配置任选其一，放在 `application.properties` 中。假设应用已有数据源，使用 Java 17 及以上版本。升级时将 JWT 密钥、会话有效期和续期窗口一起迁到 `easy4j.sauth` 下，原顶层键不再读取。

## 最小使用 · 固定账号登录

引入 `io.github.lbk-ones:ej-sauth`。本地服务端只需要前面三个开关，最后两项提供一个可立即登录的固定账号。设置环境变量 `SAUTH_PASSWORD` 并重启应用。已有内置表账号时可省略固定账号和密码。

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

等价的 YAML 核心开关如下。采用 YAML 时仍需配置上面的控制台凭据。

```yaml
easy4j:
  sauth:
    enabled: true
    server: true
    register-to-nacos: false
    rbac-enabled: true
    session-expire-time-seconds: 10800
    session-refresh-time-remaining: 600
    jwt-secret: ${SAUTH_JWT_SECRET}
```

1. 启动服务，打开 `/e4j/console/index.html`，点击「身份与访问管理」。
2. 新建租户 1001、资源 `order:read` 和角色 `operator`。把资源授予角色，新建成员 `lin` 并分配该角色。
3. 业务控制器使用 `@HasPermission("order:read")`。发送下文的登录请求并用令牌访问，取消授权后原令牌的下一次请求应被拒绝。完整可运行的控制器及脚本见[控制台示例](../../ej-texample/ej-console-example/README.md)。
4. 首次自动建表包含两张认证表和十四张授权表。使用多租户时，数据库会话会按每次登录的租户分别创建。

## 按需选配

以下片段按场景选择，和完整配置重复的键只保留一个值。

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

`enabled`、`server` 和 `rbac-enabled` 默认关闭。单体将 `easy4j.sauth.register-to-nacos` 设为 `false`，同时关闭内部调用接口。分体部署时，`easy4j.sauth.client-transport` 默认为 `nacos`，沿用 Nacos 服务发现和内部 HTTP 调用。此模式下服务端开启 `register-to-nacos`，客户端只需启用认证。旧的按用户名查询协议没有租户选择能力。使用内置多租户 RBAC 的分体部署可以选择 ej-rpc。

## 通过 ej-rpc 远程鉴权

认证端和业务端应用都引入同版本的 `ej-sauth`、`ej-rpc` 并启用 `@EnableEasy4jRpc`。`ej-sauth` 本身不依赖 RPC 实现。服务发现、序列化和网络连接沿用 [ej-rpc](../ej-rpc/readme.md)。认证端凭据只应经过受信的内部传输，示例使用本机回环地址。

### 认证端

在认证应用的 RPC 扫描包中导出 [ExampleSauthProvider](../../ej-texample/ej-console-example/src/main/java/example/identity/ExampleSauthProvider.java) 这样的服务。继承 `SauthRpcProvider`，注入 `SecurityService` 和 `SessionStrategy` 并标注 `@RpcService(serviceName = "easy4j-ns-server")`。只有显式导出的应用才发布服务。启用管理界面时继续使用上面的完整配置。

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

参阅[业务接入 API](API.md) 了解九个接口、请求头、租户隔离、错误码及 PowerShell 调用示例。安装 `ej-sauth-admin` 后可在「接入调试」直接发送请求和下载 OpenAPI 3.0 文档。

1. 先在管理界面创建租户、资源、角色和成员，完成角色授权和成员分配。普通应用启动不会创建默认管理员。
2. 向 `POST /sauth/login` 提交 JSON。一个账号只有一个有效成员关系时可以省略 `tenantId`，存在多个有效租户时必须指定。
3. 登录成功后从 `data.token` 取得令牌，后续放在 `X-Access-Token` 请求头中。`GET /sauth/me` 读取用户编号、姓名、租户、角色和权限。启用内置 RBAC 后还会返回任职、机构、部门链与可见应用。`POST /sauth/logout` 注销当前会话。
4. Java 中可调用 `Easy4jAuth.login(username, password, tenantId)`，通过 `Easy4jAuth.getUser()` 或 `Easy4jAuth.getOnlineUser()` 读取当前请求身份。登录动作在 HTTP 请求中要求 POST。请按业务字段构造返回值，避免把内部用户和会话对象整个序列化到前端。

```json
{"username":"lin","password":"Easy4j-demo-2026","tenantId":1001}
```

示例账号仅在 `sauth-demo` 环境创建。三个 HTTP 接口均返回 `EasyResult`，成功时 `code` 为 `"0"`，失败时读取 `code` 和 `message`。

| 接口 | 成功时的 `data` |
| --- | --- |
| `POST /sauth/login` | `username`、`tenantId`、`roles`、`permissions` 和 `token` |
| `GET /sauth/me` | 当前身份，省略令牌或令牌为空 |
| `POST /sauth/logout` | 布尔值，表示是否已撤销本地会话 |

业务接口示例可见 [SauthDemo](../../ej-texample/ej-console-example/src/main/java/example/console/SauthDemo.java)。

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

内置实现承担资源服务器职责，按 [RFC 7662](https://datatracker.ietf.org/doc/html/rfc7662) 调用授权服务器的令牌内省接口。浏览器授权跳转、签发、续签和撤销外部令牌由身份提供商负责。使用内置用户表时，可以在完整配置后追加以下参数。

```properties
easy4j.sauth.oauth2.introspection-uri=https://id.example.org/oauth2/introspect
easy4j.sauth.oauth2.client-id=${SAUTH_CLIENT_ID}
easy4j.sauth.oauth2.client-secret=${SAUTH_CLIENT_SECRET}
easy4j.sauth.oauth2.audience=orders
easy4j.sauth.oauth2.required-scope=orders.read
```

YAML 配置合并到现有 `easy4j.sauth` 下。

```yaml
easy4j:
  sauth:
    oauth2:
      introspection-uri: https://id.example.org/oauth2/introspect
      client-id: ${SAUTH_CLIENT_ID}
      client-secret: ${SAUTH_CLIENT_SECRET}
      audience: orders
      required-scope: orders.read
```

内省地址必须为 HTTPS，客户端使用 Basic 凭据提交表单。仅接受 `active=true`、具有非空 `sub` 且 `aud` 匹配的响应。若存在 `exp`、`nbf` 则检查时间窗口。`required-scope` 为可选的单个完整作用域。连接超时 3 秒，读取超时 5 秒，禁止重定向。校验失败或服务不可用时拒绝访问。

默认内省实现按外部 `sub` 匹配本地账号的 `map_code`，请通过账号同步流程维护映射，或提供自己的 `OAuth2IdentityProvider`。管理端不再接受或显示此字段。主体必须唯一对应可用用户。请求携带 `Authorization: Bearer <access_token>`，多租户成员另带 `X-Tenant-Id: 1001`。本地权限仍由当前授权来源决定。此方式不创建本地会话，管理页不会列出外部令牌。

自有身份源可注册 `OAuth2IdentityProvider` Bean，实现 `authenticate(String token)`。请在实现内完成令牌验证，返回当前请求专用的 `SecurityUser`，无效令牌返回 `null`。多发行方应按发行方与主体联合映射。使用外部用户表时也应替换内省后的本地账号映射。

## 复用应用已有用户和权限

将 `easy4j.sauth.user-impl-type` 设为 `extra` 并提供 `LoadUserByDb` Bean。按 `req.getUsername()` 从可信存储加载独立用户对象，查无账号时返回 `null`。设置稳定的用户 ID、状态、密码摘要和盐。自己的摘要算法可以实现 `IPwdEncryptionService`。内置新账号使用 PBKDF2 和独立随机盐，旧盐格式继续走历史摘要校验。

关闭内置 RBAC 时，注册 `LoadAuthorityByDb` Bean，通过 `loadSecurityAuthoritiesByUsername(String username)` 返回 `Set<SecurityAuthority>`。角色填写 `roleCode`，权限填写 `authorityCode`，按需设置 `group`，生效项必须 `setEnabled(true)`。没有加载器时权限集合为空。外部多租户授权要在实现内验证成员关系，避免启用只按用户名缓存的 `easy4j.sauth.cache-authority`。

可将自己的 `AuthenticationCore` 实现注册成 Spring Bean，在 `getName()` 返回唯一类型名，通过 `Easy4jAuth.authentication(user, type, callback)` 使用。Bean 由当前容器管理并优先于同名内置及 SPI 实现，业务状态放在单次请求的 `AuthenticationContext` 中。

其他扩展点包括 `SessionStrategy`、`SecurityAuthorization`、`SecurityService` 和 `SecurityContext`。已有 `@OpenApi`、Basic、JWT、自定义认证入口仍可使用。Basic 适用于指定认证方式的 POST 入口，常规业务登录使用上文 JSON 接口。使用 JWT 时单独配置强随机 `easy4j.sauth.jwt-secret`。

## 数据与迁移

认证服务端通过 `SauthSqlFileSpi` 声明三组实体。启用 Easy4j 的 Flyway 策略后，`OrmInternal.exeAll` 会在主库 `repair()` 和 `migrate()` 之前执行 `DynamicDDL.autoDDLByJavaClass(true)`。第一份业务迁移脚本即可操作这些表。没有启用 Flyway 时，Spring 在单例初始化结束、Web 容器监听之前通过同一入口完成建表。

| 初始化项 | 自动选择条件 | 内容 |
|---|---|---|
| `DB_AUTH_USER` | 默认用户实现 | `sys_sec_user` |
| `DB_AUTH_USER_SESSION` | 数据库会话，含 Redis 组件未启用时的回退 | `sys_sec_session` |
| `DB_AUTH_RBAC` | `easy4j.sauth.rbac-enabled=true` | 下面的十四张租户授权表 |

客户端和未启用认证的服务不自动创建这些表。自定义会话实现如果使用数据库，应明确声明 Bean 的具体返回类型，便于迁移前识别继承自 `DbSessionStrategy` 的策略。若业务 Bean 在迁移前就要用表，数据源就绪后可显式申请所需项。

```java
OrmInternal.initDb(SqlFileEnums.DB_AUTH_USER);
OrmInternal.initDb(SqlFileEnums.DB_AUTH_USER_SESSION);
OrmInternal.initDb(SqlFileEnums.DB_AUTH_RBAC);
```

显式调用按传入的项执行，调用方自行选择当前服务需要的表。同一数据源已完成的项直接跳过。设置 `easy4j.disabled.db.autoddl=true` 会同时关闭自动收集后的执行和显式初始化，此时应由部署流程准备表结构。运行期通过 `ej-db-access` ORM 和绑定参数访问数据。

| 实体表 | 用途 |
| --- | --- |
| `sys_sec_user` | 全局账号，登录名唯一，`extra` 跳过 |
| `sys_sec_session` | 数据库会话，包含租户、设备、访问摘要和过期时间 |
| `sys_sec_tenant` / `sys_sec_member` | 租户与全局账号的成员关系 |
| `sys_sec_role` / `sys_sec_permission` | 租户内唯一的角色与菜单、按钮、接口资源 |
| `sys_sec_user_role` / `sys_sec_role_perm` | 成员角色与角色资源关联，按租户约束唯一性 |
| `sys_sec_org` / `sys_sec_dept` | 机构及机构内的多级部门，成员按租户记录机构、部门、工号和职务 |
| `sys_sec_app` / `sys_sec_app_link` | 应用入口及与成员、机构、部门、角色、资源的双向关联 |
| `sys_sec_dict` / `sys_sec_dict_item` | 业务字典与可排序、启停的字典项 |
| `sys_sec_setting` | 分租户的业务配置，默认仅管理员可见 |
| `sys_sec_audit` | 已提交的管理操作、对象、操作者和时间 |

### 主键与唯一性

完整部署的十六张表均使用单列主键。用户、会话及下列十二张表使用自增编号。租户编号由管理端指定，审计事件编号由应用生成。用户登录名和会话访问摘要分别受唯一索引保护。

| 表 | 自增主键 | 联合唯一索引列 |
| --- | --- | --- |
| `sys_sec_member` | `member_id` | `tenant_id, user_id` |
| `sys_sec_role` | `role_id` | `tenant_id, role_code` |
| `sys_sec_permission` | `permission_id` | `tenant_id, permission_code` |
| `sys_sec_user_role` | `user_role_id` | `tenant_id, user_id, role_code` |
| `sys_sec_role_perm` | `role_perm_id` | `tenant_id, role_code, permission_code` |
| `sys_sec_org` | `org_id` | `tenant_id, org_code` |
| `sys_sec_dept` | `dept_id` | `tenant_id, dept_code` |
| `sys_sec_app` | `app_id` | `tenant_id, app_code` |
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

已有复合主键的数据库需在部署前完成主键和唯一索引迁移，核对自增列、重复记录及排序列。自动建表不会替换原主键或自动重建索引。

数据库会话使用 `easy4j.sauth.session-storage-type=db`。`easy4j.sauth.session-expire-time-seconds` 默认 10800 秒，剩余有效期小于或等于 `easy4j.sauth.session-refresh-time-remaining`（默认 600 秒）时触发续期。JWT 签发和验签共用 `easy4j.sauth.jwt-secret`，同一部署的各实例应配置相同的密钥。Redis 模式还需启用 Redis 并将会话存储设为 `redis`。自定义或 Redis 会话的枚举和主动撤销由相应存储实现负责。

当前版本只读取 `easy4j.sauth.*` 下的认证选项，直接使用 `sys_sec_user` 与 `sys_sec_session`，不会查找、重命名或自动搬迁旧表。已有数据库可先通过 `DynamicDDL.preview()` 检查主键、索引和字段长度。自动执行仅创建缺失的表和列，已有列扩宽需单独实施迁移。受管数据库完成迁移后可以设置 `easy4j.disabled.db.autoddl=true`，该开关影响整个应用。
