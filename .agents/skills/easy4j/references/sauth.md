# 身份认证与授权

适用于工作区 Easy4j 2.1.7 中带有 `SauthProperties` 和 `ej-sauth-admin` 的实现。旧版先检查实际依赖、自动配置和选用的用户表，避免直接套用新键。

## 模块和配置选择

- 认证选 `io.github.lbk-ones:ej-sauth`。本地服务端开启 `easy4j.sauth.enabled` 与 `easy4j.sauth.server`，单体关闭 `easy4j.sauth.register-to-nacos`。通过 `Easy4j.getEjSysProperties().getSauth()` 读取认证配置。用户表为 `sys_sec_user`，会话表为 `sys_sec_session`。本地数据库会话和用户实现默认分别为 `db`、`default`。
- 会话有效期 `easy4j.sauth.session-expire-time-seconds` 默认 10800 秒，续期窗口 `easy4j.sauth.session-refresh-time-remaining` 默认 600 秒。通过环境变量为 `easy4j.sauth.jwt-secret` 提供签名和验签密钥。三个选项均从 `SauthProperties` 读取。
- `easy4j.sauth.rbac-enabled` 默认关闭。外部账号用 `easy4j.sauth.user-impl-type=extra` 并提供 `LoadUserByDb` Bean。外部授权提供 `LoadAuthorityByDb`，有效条目要设置 `enabled=true`。应用可注册线程安全的 `AuthenticationCore` Bean，按 `getName()` 选择，优先于同名内置和 SPI 实现。
- 内置租户授权用于本地服务端。需管理页面时引入 `ej-sauth-admin` 和 `ej-console`，开启默认用户、内置 RBAC 及 `easy4j.console.enabled`，显式配置运维凭据。管理入口具有全局权限。使用「加入已有账号」选择当前租户以外的账号，包含停用成员在内的现有成员不会重复列出。分配权限时按组筛选，全选仅影响当前可见项。仅业务鉴权无需管理模块。
- 服务端的 `SauthSqlFileSpi` 选择 `DB_AUTH_USER`、`DB_AUTH_USER_SESSION` 和 `DB_AUTH_RBAC`。主库 Flyway 迁移前由 `OrmInternal.exeAll` 执行 `DynamicDDL.autoDDLByJavaClass(true)`，未使用 Flyway 时由单例回调调用 `OrmInternal.initDb`。客户端不自动建表。运行期使用 `ej-db-access` ORM，联表用 `SqlWrapper` 和 `queryJoin` 或 `queryPageJoin`，租户和业务编码均需匹配。关闭全局自动 DDL 或迁移旧表时提前核对字段长度、自增和索引。内置 RBAC 的十四张表见 [模块说明](../../../../ej-modules/ej-sauth/README.md)。

- 十六张认证和授权表均使用单列主键，成员、角色、权限、机构、部门、应用、字典、字典项、配置及三类授权关系另有租户内联合唯一索引。迁移已有表时单独调整主键及索引。租户、成员、角色和权限按 `sort_order` 升序，同序按编号或编码升序，成员排序按租户隔离。排序默认 0，状态默认启用，资源类型默认 `api`，管理端编辑时省略排序和状态保留原值。

- 机构的统一社会信用代码全库唯一。其他业务编码按租户区分，成员任职按租户维护，部门上级限同一机构。机构或部门链停用会阻止相关成员在当前租户通过鉴权。应用入口按成员、角色、机构、所属部门及上级部门关联开放，权限只取成员已有权限和应用资源的交集。
- 十四张 RBAC 表均带 `extra_json`。管理端 `extraJson` 接受单个 JSON 对象文本，压缩后最多 4096 个 UTF-8 字节，更新时省略保留原值，传 `"{}"` 清空。维护关系时保留未变更记录的扩展信息。系统配置默认仅管理端可见，启用且发布后才能由租户登录用户按键读取。

## 分体部署

- 默认 `easy4j.sauth.client-transport=nacos` 保留 Nacos 内部 HTTP 通道。需要服务端核验租户时选择 `ej-rpc`，业务端设置 `easy4j.sauth.enabled=true`、`easy4j.sauth.server=false`、`easy4j.sauth.client-transport=ej-rpc`。默认 `easy4j.sauth.rpc-service-name=easy4j-ns-server`。业务端不启用本地 RBAC 或认证表。
- 双方应用引入 `ej-rpc` 并启用 `@EnableEasy4jRpc`。认证端启用本地认证和所需的 RBAC，在 RPC 扫描包中以普通 `@RpcService` 导出 `SauthRpcProvider` 的子类。只在受信网络内开放。业务端通过 `Easy4jRpcClient` 调用，支持密码登录、访问令牌及 JWT 校验、续期和当前会话注销。客户端不自动开放 HTTP 接口。详见[认证端与业务端配置](../../../../ej-modules/ej-sauth/README.md#通过-ej-rpc-远程鉴权)。
- 菜单的 `parent_code` 只引用同租户菜单。导航接口返回父项优先的列表，按 `parentCode` 和 `sortOrder` 组装树，不通过层级自动授予权限。`/sauth/me` 返回用户编号、姓名和当前租户的任职机构、部门链、应用及有效权限。无内置目录时对应列表为空。

## 调用与验证

密码登录选 `Easy4jAuth.login(username, password, tenantId)` 或 `POST /sauth/login`。登录、当前身份、退出三个 HTTP 接口均返回 `EasyResult`。登录成功后取 `data.token`，后续请求携带 `X-Access-Token`，多租户通过重新登录切换。`GET /sauth/me` 从 `data` 获取当前身份，`POST /sauth/logout` 的 `data` 表示是否已撤销本地会话。控制器通过 `@HasPermission("order:read")`、`@HasRole` 限制访问，业务数据查询必须自行按可信的当前租户过滤。不要把密码、盐、内部用户和会话实体直接返回到浏览器。

内置 RBAC 服务还提供 `GET /sauth/profile`、`/sauth/applications`、`/sauth/menus`、`/sauth/check`、`/sauth/dictionaries` 和 `/sauth/settings`。查询按认证上下文确定租户。菜单和权限检查可传 `appCode` 收窄范围。安装管理端后可用「接入调试」实测并下载 OpenAPI 文件。请求参数、响应和 PowerShell 示例见[业务接入 API](../../../../ej-modules/ej-sauth/API.md)。

OAuth2 访问令牌使用 `Authorization: Bearer`，多租户带 `X-Tenant-Id`。内置验证器配置 `easy4j.sauth.oauth2` 下的 `introspection-uri`、`client-id`、`client-secret`、`audience`，按需限制 `required-scope`。使用 HTTPS，返回的 `sub` 必须唯一关联本地 `map_code`，由账号同步流程维护此映射。其他身份源可注册 `OAuth2IdentityProvider`。Boot 4.2 的内省客户端使用 Jackson 3。有效身份要求 `active` 为布尔真、`sub` 为非空字符串，`aud` 为配置的字符串或包含该值的字符串数组，指定的 scope 必须作为完整单词出现。

参考 [控制台示例](../../../../ej-texample/ej-console-example/README.md) 的 `sauth-demo` profile，验证同名角色跨租户隔离、空授权拒绝、权限变更及撤销。改动后运行 `SecuritySessionTest` 及 `Sauth*Test`，管理页面变更需重建对应 Vite 资源。
