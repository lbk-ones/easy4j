# ej-sauth-admin 身份与访问管理

管理页面和接口随 JAR 部署，复用 `ej-console` 的入口、认证和静态资源。仅引入 [ej-sauth](../ej-sauth/README.md) 时不含管理界面。

## 接入

配置数据源并引入以下模块。未导入 BOM 时显式指定与 Starter 相同的版本。

```xml
<dependency>
    <groupId>io.github.lbk-ones</groupId>
    <artifactId>ej-console</artifactId>
</dependency>
<dependency>
    <groupId>io.github.lbk-ones</groupId>
    <artifactId>ej-sauth-admin</artifactId>
</dependency>
```

```properties
easy4j.sauth.enabled=true
easy4j.sauth.server=true
easy4j.sauth.register-to-nacos=false
easy4j.sauth.user-impl-type=default
easy4j.sauth.rbac-enabled=true
easy4j.sauth.session-storage-type=db
easy4j.sauth.token-use-cookie=false
easy4j.sauth.jwt-secret=${SAUTH_JWT_SECRET}
easy4j.console.enabled=true
easy4j.console.username=${CONSOLE_USERNAME}
easy4j.console.password=${CONSOLE_PASSWORD}
```

可选 `easy4j.sauth.oauth2.server-enabled=true` 启用[统一登录和应用工作台](../ej-sauth/OAUTH2.md)。应用图标另引入 [ej-storage](../ej-storage/README.md) 并配置 `easy4j.storage.url=local:${user.dir}/.easy4j-storage`，需要主库与文件元数据表。

使用内置用户表和 RBAC 时，从 `/e4j/console/index.html` 点「身份与访问管理」打开 `/e4j/console/tools/sauth/index.html`。外部账号或授权由对应系统维护。

**控制台账号拥有跨租户管理权。** 将入口限制在受信任的运维网络，配置独立凭据、HTTPS 并关闭敏感请求体与认证头的日志记录。业务用户的租户角色不会授予控制台登录权。管理接口由控制台认证保护，写操作和用户查询还需要同源请求和 `X-Sauth-Admin: 1`。

## 首次使用

1. 新增并选定租户。编号为唯一正整数，系统从 1001 起推荐空闲值。
2. 在「资源权限」创建菜单、按钮或接口。例如编码 `order:read`、路径 `/example/sauth/orders`、权限组 `order`。分组和路径均可选已有值或新建。
3. 创建角色 `operator` 并分配权限。按名称、编码或权限组筛选。「全选当前列表」只影响可见项，保存后生效。
4. 新建成员（按页面提示设置密码，默认 12～128 位）或「加入已有账号」，分配角色后在业务应用登录。加入时才请求 `GET /api/sauth?tenantId=1002&view=joinable`，可按姓名或登录名查找，排除已删除账号与本租户成员（含停用）。
5. 「操作审计」显示本租户最近 100 条已提交变更。管理操作与审计同事务，任一授权编码无效均整批回滚。

### 用户池管理

「组织与成员 → 用户池管理」直接维护 `sys_sec_user`。用户池跨租户，支持在创建第一个租户之前预置账号。新账号不会自动获得任何权限。选择租户，在账号行点「更多操作 → 加入当前租户」，再到「成员管理」分配角色。

![跨租户查询用户池、查看账号状态和密码错误次数](docs/user-pool.png)

- 可以按账号、姓名、邮箱或电话查询，并按全局启停状态筛选。详情展示所属租户、上次改密与锁定截止时间。身份证号、邮箱、电话及外部映射码脱敏展示，编辑时留空保留，勾选清除可解绑。替换前请核实标识归属，尤其是允许接收登录验证码的邮箱。
- 设置密码时同时校验普通登录和已启用的 OAuth2 密码策略。重置密码与解除锁定均清零连续错误并清除临时锁定，保留累计错误。解除锁定也会释放账号锁，不改变启停状态。
- 停用、编辑、删除、重置密码会撤销账号的全部数据库会话。删除前须移出所有租户，包括停用的成员关系。删除在账号表中做标记并保留登录名。用户池审计独立记录在 `sys_sec_audit` 的 `tenant_id=0`，只记录操作标识和账号编号，保留已删除账号的变更轨迹。

管理接口均为 POST，使用控制台认证、`X-Sauth-Admin: 1` 和 JSON，前缀为 `/e4j/console/api/sauth`。用户池不接受 `tenantId`。

| 路径 | 使用方式 |
| --- | --- |
| `/pool` | `{"keyword":"chen","enabled":true,"pageNo":1,"pageSize":20}`，每页最多 100 条 |
| `/pool/change` | `action=create` 时传 `username/displayName/password`。其余操作传 `userId`，可选 `edit/resetPassword/enable/disable/unlock/delete`。重置密码传 `password`，编辑资料可传 `displayName/email/phone/idCard/mapCode`，空串清除可选标识 |
| `/pool/audit` | `{}` 返回最近 100 条用户池操作。可传 `{"userId":"1001"}` 按账号查询 |

### 机构、部门与成员

工号、职务、机构和部门按租户保存。

- 机构必填编码、名称、统一社会信用代码。信用代码校验 18 位字符，转大写后全库唯一。
- 批量维护可混合新增和编辑，保留未展示字段。每批最多 100 行、64 KiB，编码重复、信用代码冲突或校验失败均整批回滚。
- 上级部门须在同一机构，排除自身和后代。负责人须是本租户成员。停用机构或上级部门会影响下属成员的后续鉴权。
- 删除组织前先迁移成员和下级。移出负责人前先交接部门或应用。

### 应用及双向关联

在「应用管理」设置名称、编码、入口网址、负责人和说明。「关联对象」按成员、机构、部门、角色或资源分组保存。也可在对象行点「应用」或成员行的「更多操作 → 关联应用」，双向操作同一关系。

例如应用关联运营中心和 `order:read` 后，中心及下属部门成员可见入口，但仍须通过角色取得 `order:read` 才能读订单。负责人不自动获权，取消关联保留原角色。

### 字典和系统配置

- 「基础数据 → 字典管理」新建 `order.status`，点「维护」添加字典项。停用后业务端不再收到对应选项，删除前先清空字典项。
- 系统配置支持文本、数字、布尔和 JSON 对象，如 `orders.pageSize` 取数字 `20`。默认仅管理员可见，改为「租户登录用户」并启用后业务端才能按键读取。禁止录入凭据，审计不保存配置值。

### 扩展信息

RBAC 列表接受单个 JSON 对象，例如 `{"region":"华东"}`，压缩后至多 4096 个 UTF-8 字节，`{}` 清空。审计只读，在线会话由认证存储管理。

在「应用与权限 → 授权关系」按来源、目标和关系类型联动筛选，可从资源反查角色和应用。重置、切换租户或离开页面会清空筛选。可单独编辑关系扩展，重新分配时保留未变关系的扩展。

### 接入调试与管理接口

「用户登录」按服务端[登录策略](../ej-sauth/LOGIN.md)显示标识选择、邮箱验证码、图形、滑块与到期改密。内省可选择已签发密钥的客户端，停用或缺少回调时先到应用管理补齐。

「接入调试 → API 文档」可试调[业务会话](../ej-sauth/API.md)、以下五个管理操作和 [OAuth2 内省](../ej-sauth/OAUTH2.md)，也可下载 [OpenAPI 3.0](frontend/public/sauth-openapi.json)。业务令牌、管理员凭据和客户端密钥独立使用。切换租户需重新登录。调试会执行真实写入，清空输入框不会撤销会话。

配置 `easy4j.sauth.api-prefix=/api/v1` 后，调试请求和页面下载的 OpenAPI 文档会使用 `/api/v1/sauth/...` 访问业务身份及租户接口。OAuth2 和控制台管理接口路径保持不变。仓库中的静态文档展示默认的 `/sauth/...` 路径。

调试「令牌内省」时可按应用名称、编码或客户端标识搜索已签发密钥的应用。停用或缺少回调的客户端会显示原因，需先在「应用管理」修正。切换客户端会清空密钥、访问令牌和上次响应。

![在接入调试中按租户和关键字查询成员](docs/users.png)

管理请求使用控制台 HTTP Basic 和 `X-Sauth-Admin: 1`，路径以 `/e4j/console/api/sauth` 为前缀，部署在子路径时补应用上下文。下表均为 POST，提交 UTF-8 JSON（最多 64 KiB），成功直接返回 JSON，失败读取 HTTP 状态与 `message`。每次指定 `tenantId`，长整型编号按十进制字符串无损传递。

| 路径 | 示例请求体 | 结果 |
| --- | --- | --- |
| `/applications` | `{"tenantId":1001,"code":"billing","displayName":"结算","entryUrl":"https://app.example.org/start","redirectUri":"https://app.example.org/callback","allowedScopes":"profile permissions"}` | 只新增，返回 `clientId`、一次性 `clientSecret` |
| `/organizations` | `{"tenantId":1001,"code":"east","displayName":"华东公司","creditCode":"91310000123456789C"}` | 只新增，重复编码或信用代码拒绝写入 |
| `/users` | `{"tenantId":1001,"keyword":"林","orgCode":"hq","deptCode":"ops","roleCode":"admin","active":1,"pageNo":1,"pageSize":20}` | `pageNo/pageSize/total/records` |
| `/users/detail` | `{"tenantId":1001,"username":"lin"}` | `user/roles/permissions/applications`，不含密码和密钥 |
| `/grants` | `{"tenantId":1001,"action":"linkTargets","code":"billing","targetType":"role","grants":["admin"]}` | 替换指定维度授权并记审计 |

- 用户列表将所有给定条件取交集。`keyword` 搜索账号、姓名、工号、电话或邮箱。`displayName`、`jobTitle` 模糊匹配。`userId/username/staffNo/mapCode/phone/email/orgCode/deptCode/roleCode/active` 精确匹配，`active` 为成员状态 0 或 1。默认第 1 页、每页 20 条，上限 100 条。详情标识在 `userId/username/staffNo/mapCode` 中四选一，同租户内无匹配或匹配多个均报错。
- 授权的 `grants` 必须是完整集合，`[]` 清空。`assignRoles` 以 `userId` 为源传角色编码，`assignPermissions` 以 `code` 指定角色传资源编码。`linkTargets` 以 `code` 指定应用传目标编号或编码，`linkApps` 以 `code` 指定目标传应用编码。后两者需 `targetType`，取 `member/organization/department/role/permission`，成员用用户编号字符串。
- 应用编码限 1～128 个字母、数字、下划线、点、冒号或连字符。`displayName` 最多 256 字符。`entryUrl` 是用户登录入口，`redirectUri` 是精确回调。登记后再按成员、组织、部门或角色开放可见性。
- 图标另发 `POST /applications/icon?tenantId=1001&code=billing`，请求体为原始 PNG 或 JPEG，Content-Type 与图片一致，最大 512 KiB，宽高各不超过 1024 像素。服务端重编码为 PNG 后通过 `ej-context` 的 `FileStorage` 上传，返回 `iconUrl=/e4j/files/{id}`。图标公开可读。上传失败保留旧图标，替换或删除应用在事务提交后清理旧文件。
- 已有应用可向前缀本身 POST `{"tenantId":1001,"action":"rotateAppSecret","code":"billing"}` 重新签发密钥，`clientId` 保持不变。`removeIcon` 移除图标。对外回执只在新建或签发时提供一次密钥，遗失后重新签发并同步后端配置。

### 菜单排序与会话详情

- 「资源权限 → 菜单排序」显示全部菜单。拖动立即提交并重排目标同级，向右降级、向左升级。可清空上级，不能选自身或后代。层级不授予权限。
- 「安全与审计 → 在线会话」只列有效数据库会话，可下线或查看身份、租户、IP、设备、客户端、登录、续期和过期时间。未上报设备、未续期对应项留空。
- 租户、成员、角色、资源、机构、部门、应用、字典、字典项和配置按排序号升序，同序按编号或编码。默认 0，允许负数。首次打开选首个租户。成员排序通过「更多操作」调整，仅影响本租户。角色和资源顺序同步到选择列表与身份接口，不改变授权和会话。

### 操作范围

账号为全局对象。停用成员、移出成员只影响当前租户，停用租户会清理其数据库会话。重置密码影响该账号的所有租户并撤销其全部数据库会话。删除角色或资源会清除相应授权关联。管理页不枚举或撤销 [JVM 内存、Redis](../ej-sauth/README.md#会话与-cookie)和自定义存储中的会话。外部 OAuth2 令牌由签发方处理。

管理快照在浏览器内搜索和分页，接入调试的用户列表在服务端分页。管理接口按租户返回成员、角色、资源、关联及在线会话。大规模接入前应按实际租户规模评估快照体积。审计记录管理操作，不包含密码和访问令牌。

## 前端开发

React、TypeScript、Ant Design 和 Vite 源码在 [frontend](frontend/)。打包资源已提交，普通 Maven 构建无需安装 Node.js。修改页面后在仓库根目录执行以下命令并提交源码和生成资源。

```powershell
Set-Location ej-modules/ej-sauth-admin/frontend
npm ci
npm run build
```

入口卡片源码位于 [ej-console](../ej-console/frontend/src/main.tsx)。修改卡片后同样构建该模块的前端。完整启动和验证步骤参阅 [控制台示例](../../ej-texample/ej-console-example/README.md)。
