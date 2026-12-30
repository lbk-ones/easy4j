# 身份认证与授权

示例基于 Easy4j 3.0.5 源码（`SauthProperties`、`ej-sauth-admin`）。先核对应用实际加载的依赖、自动配置和用户表再选配置键。

## 模块和配置选择

- 引入 `io.github.lbk-ones:ej-sauth`。省略 `easy4j.sauth.accounts` 时，`enabled`、`server` 默认关闭，`register-to-nacos` 默认开启，会话默认 `db`（`sys_sec_session`）。使用内置用户表或外部用户加载器的单体应用要显式开启前两项、关闭注册。
- 自 3.0.3 起可用 `Easy4j.getSauthProperties()`，请求中只绑定当前认证配置。已知应用环境时用 `Easy4j.getSauthPropertiesFromEnv(env)`。早期构件可从已绑定的 `EjSysProperties` 取得 `getSauth()`。`easy4j.sauth.session-expire-time-seconds` 默认 10800 秒，续期窗口 `easy4j.sauth.session-refresh-time-remaining` 默认 600 秒。未配置 `accounts` 时 `easy4j.sauth.jwt-secret` 沿用框架默认值，可通过环境变量显式注入。
- `easy4j.sauth.rbac-enabled` 默认关闭。外部账号用 `easy4j.sauth.user-impl-type=extra` 并提供 `LoadUserByDb` Bean。外部授权提供 `LoadAuthorityByDb`，有效条目要设置 `enabled=true`。应用可注册线程安全的 `AuthenticationCore` Bean，按 `getName()` 选择，优先于同名内置和 SPI 实现。
- 仅本地服务端支持内置租户授权。管理页另需 `ej-sauth-admin`、`ej-console`，启用默认用户、内置 RBAC 和 `easy4j.console.enabled`。显式配置运维凭据，入口拥有全局权限。「加入已有账号」排除本租户所有成员（含停用者）。权限按组筛选，全选仅作用于可见项。
- 仅服务端建表。`SauthSqlFileSpi` 选 `DB_AUTH_USER`、`DB_AUTH_USER_SESSION` 和 `DB_AUTH_RBAC`。主库 Flyway 迁移前 `OrmInternal.exeAll` 执行 `DynamicDDL.autoDDLByJavaClass(true)`，无 Flyway 时单例回调执行 `OrmInternal.initDb`。关闭全局自动 DDL 或迁移前核对字段长度、自增和索引。十四张 RBAC 表见[模块说明](../../../../ej-modules/ej-sauth/README.md)。
- 运行期用 `ej-db-access` ORM。联表用 `SqlWrapper` 配合 `queryJoin` 或 `queryPageJoin`，同时匹配租户和业务编码。

- 十六张认证和授权表均使用单列主键，成员、角色、权限、机构、部门、应用、字典、字典项、配置及三类授权关系另有租户内联合唯一索引。迁移已有表时单独调整主键及索引。租户、成员、角色和权限按 `sort_order` 升序，同序按编号或编码升序，成员排序按租户隔离。排序默认 0，状态默认启用，资源类型默认 `api`，管理端编辑时省略排序和状态保留原值。

- 机构统一社会信用代码全库唯一，其他编码和成员任职按租户隔离。上级部门限同一机构。机构或部门链停用时，相关成员在该租户鉴权失败。应用按成员、角色、机构、部门及上级部门开放，权限取成员权限与应用资源的交集。
- 十四张 RBAC 表均含 `extra_json`。管理端 `extraJson` 仅收单个 JSON 对象文本，压缩后限 4096 个 UTF-8 字节。更新省略保留，传 `"{}"` 清空。关系未变时保留扩展信息。系统配置默认仅管理端可见，启用并发布后租户登录用户可按键读取。

## 业务接口前缀

确认实际构件已包含 `SauthProperties.getApiPrefix()`。设置 [`easy4j.sauth.api-prefix=/api/v1`](../../../../ej-modules/ej-sauth/README.md#业务接口前缀) 后，身份及租户查询使用 `/api/v1/sauth/...`，无需另外注册 MVC 前缀。默认留空。Nacos HTTP 客户端和服务端用相同值，内部身份查询、控制台与 OAuth2 路径不变。

## 固定账号登录

配置 `easy4j.sauth.accounts` 后，默认使用 `enabled=true`、`server=true`、`register-to-nacos=false`、`session-storage-type=jvm-memory` 和 `session-repeat-strategy=new`，并自动生成 `jwt-secret`。显式值逐项覆盖默认值。`enabled=false` 关闭认证。认证开启且 `server=false` 时作为远程客户端，不使用本地列表。

以下示例要求 `ej-base` 和 `ej-sauth` 支持上述[六项默认值](../../../../ej-modules/ej-sauth/README.md#接入前准备)。本地固定账号使用默认加载器（`user-impl-type=default`），关闭内置 RBAC 和增强登录策略。

```properties
easy4j.sauth.accounts[0].username=viewer
easy4j.sauth.accounts[0].password=${VIEWER_PASSWORD:}
easy4j.sauth.accounts[1].username=operator
easy4j.sauth.accounts[1].password=${OPERATOR_PASSWORD:}
```

- [判断固定账号配置](../../../../ej-modules/ej-sauth/README.md#判断固定账号配置)时，`SauthProperties` 的 `hasFixedAccounts()` 判断是否配置列表（含显式空列表），`useFixedAccounts()` 等价于 `isEnabled() && isServer() && hasFixedAccounts()`。两者均不校验列表内容。
- 单个账号写入 `accounts[0]`，多个账号从 0 连续编号。用户名去掉首尾空白，区分大小写。本地认证端拒绝空列表、缺失或重复的用户名、空白密码和未解析的占位符，启动失败时不会回退到用户表。
- 省略 `username-cn` 时，登录和 `/sauth/me` 返回的 `data.name` 默认使用该账号的登录名。追加 `easy4j.sauth.accounts[0].username-cn=看板用户` 只覆盖 `viewer` 的显示名，`operator` 仍显示自己的登录名。
- 使用 Spring 占位符注入密码，保留密码中的首尾空格和美元符号。将完整列表写在同一配置源，覆盖时从下标 0 开始。
- [动态更新固定账号](../../../../ej-modules/ej-sauth/README.md#动态更新固定账号)要求实际的 `ej-base` 包含 `FixedAccount.isDisabled()` 且 `ej-sauth` 支持按应用环境刷新。启动时已使用固定账号的认证端在配置写入 Spring `Environment` 后即可识别新增账号。`easy4j.sauth.accounts[0].disabled=true` 仅禁用第一个账号，默认为 `false`。禁用期间登录返回 `A00055`（账号已禁用），已有令牌鉴权也会失败。恢复启用不会撤销原会话。切换账号来源需重启。
- 省略 `jwt-secret` 时，同一 Spring `Environment` 复用一把随机密钥，重启后新密钥无法验证旧 JWT。跨实例或跨重启验签时用 `easy4j.sauth.jwt-secret=${SAUTH_JWT_SECRET}` 注入相同密钥。显式填入空白值、未解析的占位符或框架公共默认密钥会导致本地固定账号模式启动失败。
- 固定账号配合 JVM 内存会话不建认证表。显式选择 `session-storage-type=db` 时只需 `sys_sec_session`，更换 JWT 密钥不会自动撤销[数据库会话](../../../../ej-modules/ej-sauth/README.md#jwt-签名密钥与会话)。省略列表时，常规用户名密码登录按 `user-impl-type` 使用内置用户表或外部加载器。`Simple` 认证只匹配列表，省略列表时认证失败。
- 固定账号默认每次登录都创建独立会话，多个终端可分别退出。显式指定 `session-repeat-strategy=default` 或 `public` 可复用有效会话。省略 `accounts` 时重复登录策略默认为 `default`。
- [JVM 内存会话](../../../../ej-modules/ej-sauth/README.md#会话与-cookie)仅在 `server=true` 时生效。`session-memory-max-size` 默认 1024 条，容量和有效期必须为正整数，续期窗口不能为负。按 LRU 淘汰，重启或淘汰后需要重新登录。多实例建议共用数据库或 Redis，指定 `redis` 但未启用 Redis 组件会回退到 `db`。
- 登录沿用 `POST /sauth/login` 的 `username` 和 `password`。逐个登录核对 `/sauth/me`，验证错配密码及列表外账号被拒绝、注销后原令牌失效。见[完整示例和迁移步骤](../../../../ej-modules/ej-sauth/README.md#固定账号登录)。

## Redis 会话续期

- 从 3.0.4 起，认证端的 `ej-sauth` 在续期时同时检查会话记录的到期时间和 Redis 键的 TTL。升级时确认 Redis 允许执行 `EVAL`、`GET`、`PTTL`、`TIME` 和 `SET`，自定义 `RedisCacheWriter` 需支持 `execute`。
- 配置 `easy4j.redis-enable=true` 和 `easy4j.sauth.session-storage-type=redis`，确认使用[内置 Redis 会话](../../../../ej-modules/ej-sauth/README.md#会话与-cookie)和 Spring Data `RedisCache`。会话与键任一先进入续期窗口即可触发原子续期。键无过期时间时只看会话。
- 使用隔离的 Redis 和测试账号，按默认时长登录，携带原 `X-Access-Token` 请求 `GET /sauth/me`。当会话与键的剩余时间都大于 600 秒时，到期时间应保持不变。仅将测试键的 TTL 缩短到 300 秒后再次请求，确认键的 TTL 恢复到约 10800 秒，记录的 `expireTimeSeconds` 同步更新为新的毫秒时间戳。
- 分别在注销、删除键和会话过期后重试，原令牌应失效且请求不得重建会话。并发执行续期和注销，待两者结束后核对键已删除。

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

业务控制器默认扫描启动类所在包，按需用 `easy4j.sauth.scan-package-prefix` 指定多个逗号分隔的包前缀。内置身份、租户和远程会话接口无需额外配置框架包。登录入口用 `@NoLogin` 公开，查询身份和注销要求认证。

用 `@HasPermission("order:read")`、`@HasRole` 限制控制器访问，显式授权规则优先于扫描范围和 `@NoLogin`。业务查询须按可信的当前租户过滤。严禁向浏览器返回密码、盐、内部用户和会话实体。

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
