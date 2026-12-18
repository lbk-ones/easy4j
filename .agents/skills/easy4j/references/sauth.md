# 身份认证与授权

适用 Easy4j 3.0.0（`SauthProperties`、`ej-sauth-admin`）。旧版先核对依赖、自动配置和用户表再选配置键。

## 模块和配置选择

- 引入 `io.github.lbk-ones:ej-sauth`。本地开启 `easy4j.sauth.enabled` 和 `easy4j.sauth.server`，单体关闭 `easy4j.sauth.register-to-nacos`。会话默认 `db`（`sys_sec_session`），用户默认 `default`（`sys_sec_user`）。
- 用 `Easy4j.getEjSysProperties().getSauth()` 读取 `SauthProperties`。`easy4j.sauth.session-expire-time-seconds` 默认 10800 秒，续期窗口 `easy4j.sauth.session-refresh-time-remaining` 默认 600 秒。用环境变量注入签验密钥 `easy4j.sauth.jwt-secret`。
- `easy4j.sauth.rbac-enabled` 默认关闭。外部账号用 `easy4j.sauth.user-impl-type=extra` 并提供 `LoadUserByDb` Bean。外部授权提供 `LoadAuthorityByDb`，有效条目要设置 `enabled=true`。应用可注册线程安全的 `AuthenticationCore` Bean，按 `getName()` 选择，优先于同名内置和 SPI 实现。
- 仅本地服务端支持内置租户授权。管理页另需 `ej-sauth-admin`、`ej-console`，启用默认用户、内置 RBAC 和 `easy4j.console.enabled`。显式配置运维凭据，入口拥有全局权限。「加入已有账号」排除本租户所有成员（含停用者）。权限按组筛选，全选仅作用于可见项。
- 仅服务端建表。`SauthSqlFileSpi` 选 `DB_AUTH_USER`、`DB_AUTH_USER_SESSION` 和 `DB_AUTH_RBAC`。主库 Flyway 迁移前 `OrmInternal.exeAll` 执行 `DynamicDDL.autoDDLByJavaClass(true)`，无 Flyway 时单例回调执行 `OrmInternal.initDb`。关闭全局自动 DDL 或迁移前核对字段长度、自增和索引。十四张 RBAC 表见[模块说明](../../../../ej-modules/ej-sauth/README.md)。
- 运行期用 `ej-db-access` ORM。联表用 `SqlWrapper` 配合 `queryJoin` 或 `queryPageJoin`，同时匹配租户和业务编码。

- 十六张认证和授权表均使用单列主键，成员、角色、权限、机构、部门、应用、字典、字典项、配置及三类授权关系另有租户内联合唯一索引。迁移已有表时单独调整主键及索引。租户、成员、角色和权限按 `sort_order` 升序，同序按编号或编码升序，成员排序按租户隔离。排序默认 0，状态默认启用，资源类型默认 `api`，管理端编辑时省略排序和状态保留原值。

- 机构统一社会信用代码全库唯一，其他编码和成员任职按租户隔离。上级部门限同一机构。机构或部门链停用时，相关成员在该租户鉴权失败。应用按成员、角色、机构、部门及上级部门开放，权限取成员权限与应用资源的交集。
- 十四张 RBAC 表均含 `extra_json`。管理端 `extraJson` 仅收单个 JSON 对象文本，压缩后限 4096 个 UTF-8 字节。更新省略保留，传 `"{}"` 清空。关系未变时保留扩展信息。系统配置默认仅管理端可见，启用并发布后租户登录用户可按键读取。

## 分体部署

- 非租户模式默认使用 `easy4j.sauth.client-transport=nacos`。先升级认证端，开启 `server` 和 `register-to-nacos`，业务端关闭这两项。默认客户端先调用认证端的 `POST /sauth/login`，再用当前令牌请求 `POST /sauth/remote/identity`。只向受信服务开放内部接口。邮箱验证码、滑块和改密从认证端登录，业务端凭令牌校验。
- 由认证端核验租户时，业务端设 `easy4j.sauth.enabled=true`、`easy4j.sauth.server=false`、`easy4j.sauth.client-transport=ej-rpc`。默认 `easy4j.sauth.rpc-service-name=easy4j-ns-server`。业务端禁用本地 RBAC，不建认证表。客户端不会自动开放 HTTP 接口。
- 双方引入 `ej-rpc` 并启用 `@EnableEasy4jRpc`。认证端开启本地认证及所需 RBAC，在 RPC 扫描包用 `@RpcService` 导出 `SauthRpcProvider` 子类，仅向受信网络开放。业务端用 `Easy4jRpcClient` 做密码登录、访问令牌及 JWT 校验、续期和当前会话注销。见[认证端与业务端配置](../../../../ej-modules/ej-sauth/README.md#通过-ej-rpc-远程鉴权)。

## 用户池与登录策略

- [用户池](../../../../ej-modules/ej-sauth-admin/README.md#用户池管理)维护全局账号，加入租户后才成为成员。控制台管理接口为 POST `/e4j/console/api/sauth/pool`、`pool/change`、`pool/audit`，使用控制台认证与 `X-Sauth-Admin: 1`，不传租户编号。
- 内置用户表可设置 `easy4j.sauth.login` 与 `easy4j.sauth.oauth2.login`，后者逐项覆盖。按需配置 `identifiers`、`password-template` 或 `password-regex`、`password-max-days`、`max-failures`、`lock-seconds`、`count-failures`、`captcha`、`slider`。邮箱口令启用 `email-code`，提供 `LoginMailSender` 或 Spring 邮件服务。挑战与邮件使用 `DB_AUTH_LOGIN` 自动建表，详见[登录策略](../../../../ej-modules/ej-sauth/LOGIN.md)。
- 请求先读 `/sauth/login-options`，按需取 `/sauth/challenge`、POST `/sauth/email-code`。登录使用密码或邮箱一次性口令。SSO 对应端点改用 `/oauth2` 前缀、表单与同源标记。应用可指定 `portal-template`、`portal-css` 或实现 `OAuthPortalCustomizer`，见[登录页定制](../../../../ej-modules/ej-sauth/PORTAL.md)。

## 调用与验证

登录、`/sauth/me` 和退出均返回 `EasyResult`。

1. `POST /sauth/login` 取 `data.token`，后续携带 `X-Access-Token`。切换租户须重新登录。Java 用 `Easy4jAuth.login(username, password, tenantId)`。
2. `GET /sauth/me` 的 `data` 含用户编号、姓名及当前租户的任职机构、部门链、应用和有效权限。无内置目录时相关列表为空。
3. `POST /sauth/logout` 的 `data` 表示本地会话是否撤销。

用 `@HasPermission("order:read")`、`@HasRole` 限制控制器访问。业务查询须按可信的当前租户过滤。严禁向浏览器返回密码、盐、内部用户和会话实体。

内置 RBAC 另提供 `GET /sauth/profile`、`/sauth/applications`、`/sauth/menus`、`/sauth/check`、`/sauth/dictionaries` 和 `/sauth/settings`。租户取自认证上下文，菜单和权限检查可用 `appCode` 缩小范围。菜单 `parent_code` 仅引用同租户菜单，导航按父项优先返回，用 `parentCode` 和 `sortOrder` 组树，层级不自动授权。管理端「接入调试」可实测并下载 OpenAPI，参数、响应和 PowerShell 示例见[业务接入 API](../../../../ej-modules/ej-sauth/API.md)。

## OAuth2 与管理接入

- 服务端需本地用户、RBAC、`easy4j.sauth.oauth2.server-enabled=true`。新增 `DB_AUTH_OAUTH` 初始化 `sys_sec_oauth_grant`。H2 建表遇到 Druid 标识列语法拦截时用 `easy4j.druid-enable=false`。
- 在 `sys_sec_app` 对应的应用管理中设置安全入口、精确回调和 `profile permissions`，保存只展示一次的客户端密钥。图标通过 [FileStorage](configuration.md#文件存储) 上传。应用按成员、组织、部门或角色授权。`/oauth2/login?app=orders&tenant_id=1001` 或 `?client_id=...` 可直达已授权应用，工作台 `/oauth2/workbench`。
- 保密客户端后端校验一次性 state，使用授权码和 PKCE S256。`/oauth2/token`、`/oauth2/introspect`、`/oauth2/revoke` 使用 HTTP Basic 与表单。内置签发的 `aud` 为客户端标识，`sub` 为 `租户编号:用户编号`。详见[单点登录](../../../../ej-modules/ej-sauth/OAUTH2.md)。
- 管理端 POST `/e4j/console/api/sauth/{applications,organizations,grants,users,users/detail}` 需控制台认证、`X-Sauth-Admin: 1` 和 JSON。带 `tenantId`，`grants` 按维度完整替换，空数组撤销。用户详情按用户编号、账号、工号或映射码任选一个精确查询。
- 资源端用 `Authorization: Bearer`，未绑定租户的多租户账号带 `X-Tenant-Id`，不得覆盖令牌的 `tenant_id`。在 `easy4j.sauth.oauth2` 下配置 HTTPS `introspection-uri`、`client-id`、`client-secret`、`audience` 和可选 `required-scope`。其他身份源可注册 `OAuth2IdentityProvider`。Boot 4.2 内省客户端用 Jackson 3，要求如下。

- `active` 为布尔真，`sub` 为非空字符串，由账号同步流程唯一映射到本地 `map_code`。
- `aud` 等于配置字符串或为包含它的字符串数组。指定的 scope 须整词匹配。

参考 [控制台示例](../../../../ej-texample/ej-console-example/README.md) 的 `sauth-demo` profile，验证同名角色跨租户隔离、空授权拒绝、权限变更及撤销。改动后运行 `SecuritySessionTest` 及 `Sauth*Test`，管理页面变更需重建对应 Vite 资源。
