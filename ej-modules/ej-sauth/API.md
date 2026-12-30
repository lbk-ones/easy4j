# 业务系统接入 Sauth

启动[控制台示例](../../ej-texample/ej-console-example/README.md)的 `sauth-demo`，在[接入调试](http://127.0.0.1:9091/e4j/console/tools/sauth/index.html#api)登录业务账号，或导入 [OpenAPI 3.0](../ej-sauth-admin/frontend/public/sauth-openapi.json) 并指定服务根地址。业务端无需控制台。浏览器单点登录、授权码、令牌内省和撤销见 [OAuth2](OAUTH2.md)。创建应用、用户查询、创建组织、授权与图标上传见[管理接口](../ej-sauth-admin/README.md#接入调试与管理接口)。

启用[多标识、邮箱验证码或安全挑战](LOGIN.md)时，先查询 `GET /sauth/login-options` 并根据开关构建表单。

本文示例使用默认业务路径。若设置 [`easy4j.sauth.api-prefix=/api/v1`](README.md#业务接口前缀)，请把示例的 `$base` 改为 `http://127.0.0.1:9091/api/v1`。此时登录地址为 `POST /api/v1/sauth/login`。静态 OpenAPI 文件保留默认路径，接入调试页下载的文件按当前应用前缀生成。

## 先跑通一次登录

以下 PowerShell 示例使用本机 H2 演示数据。改为 `1002` 再执行，订单读取权限会从 `true` 变为 `false`，每页条数从 `20` 变为 `50`。接入实际服务时替换地址和演示凭据。

```powershell
$base = 'http://127.0.0.1:9091'
$body = @{
    tenantId = 1001
    username = 'lin'
    password = 'Easy4j-demo-2026'
} | ConvertTo-Json
$login = Invoke-RestMethod "$base/sauth/login" -Method Post -ContentType 'application/json' -Body $body
if ($login.code -ne '0' -or -not $login.data.token) { throw $login.message }
$headers = @{ 'X-Access-Token' = $login.data.token }
try {
    foreach ($api in @(
        'me'
        'profile'
        'applications'
        'menus?appCode=orders'
        'check?permission=order%3Aread&appCode=orders'
        'dictionaries?code=order.status'
        'settings?code=orders.pageSize'
    )) {
        $result = Invoke-RestMethod "$base/sauth/$api" -Headers $headers
        if ($result.code -ne '0') { throw $result.message }
        $result.data | ConvertTo-Json -Depth 8
    }
} finally {
    Invoke-RestMethod "$base/sauth/logout" -Method Post -Headers $headers
}
```

## 身份与返回约定

本地认证端需启用 `easy4j.sauth.enabled` 和 `easy4j.sauth.server`，配置[固定账号列表](README.md#固定账号登录)时这两项默认开启。路径相对应用上下文。登录发 JSON，后续带 `X-Access-Token`，换租户须重新登录。[OAuth2 内省](README.md#oauth2-访问令牌)改用 `Authorization: Bearer <access_token>`，按需带 `X-Tenant-Id`。外部令牌由签发方注销。

| 请求 | 输入 | 成功时的 `data` |
| --- | --- | --- |
| `GET /sauth/login-options` | 无 | 可用标识、图形与滑块开关、邮箱模式和密码要求 |
| `GET /sauth/challenge` | 仅在启用图形或滑块时调用 | 一次性挑战编号和图片 |
| `POST /sauth/email-code` | `username` 填邮箱，按需传租户和挑战 | 已接受申请 |
| `POST /sauth/login` | `username` 加 `password` 或 `emailCode`，多租户时指定 `tenantId`，按需传标识和挑战 | 当前身份和 `token` |
| `GET /sauth/me` | 无 | `userId`、`username`、`name`、`tenantId`、`roles`、`permissions`、`staffNo`、`jobTitle`、`organizations`、`departments` 和 `applications` |
| `POST /sauth/logout` | 无 | 本地会话是否已撤销 |

[固定账号](README.md#固定账号登录)登录及查询当前身份时，`data.username` 是登录名，`data.name` 是显示名。省略该账号的 `username-cn` 时，`data.name` 默认等于 `data.username`。

固定账号[被禁用](README.md#动态更新固定账号)后，登录返回 `code="A00055"`、`message="账号已禁用"`，不发放令牌。客户端应按业务码处理，在界面展示当前语言的 `message`。

登录可带 `X-Device-Id`，仅展示，最多 128 个字符。`/sauth/me` 不回传令牌。机构最多一项，部门从直属到上级，应用范围同 `/sauth/applications`。每项包含 `code`、`name`、`entryUrl`、`description`、`iconUrl`、`clientId` 和 `permissions`，无客户端密钥。未接入内置目录时三项均为空列表。

检查 HTTP 状态和 `EasyResult.code`，成功为 `"0"`，权限结果 `false` 表示无权。失败读 `message`，如 `A00029` 缺凭据、`A00051` 访问未发布配置。

## 租户业务接口

另开 `easy4j.sauth.rbac-enabled=true`，完成[内置 RBAC 配置](README.md)。租户和成员取自已认证身份，查询参数须 URL 编码，不能切换身份。

| GET 路径 | 查询参数 | 成功时的 `data` |
| --- | --- | --- |
| `/sauth/profile` | 无 | `tenantId`、`username`、`name`、`staffNo`、`jobTitle`、`organization`、`departments`。机构和部门含 `code`、`name`，部门从直属部门排到根部门 |
| `/sauth/applications` | 无 | 可见应用列表，每项含 `code`、`name`、`entryUrl` 和 `permissions` |
| `/sauth/menus` | `appCode` 可选 | 已授权菜单列表，每项含 `code`、`name`、`group`、`path`、`parentCode` 和 `sortOrder`。父项在前，同级按排序号和编码排列。未获上级权限时该项作为根菜单返回。无路径时不直接跳转 |
| `/sauth/check` | `permission` 必填，`appCode` 可选 | 布尔值。未知权限或不可见应用返回 `false` |
| `/sauth/dictionaries` | `code` 必填 | 字典项列表，每项含 `code`、`name` 和 `value`。字典停用或不存在时返回空列表 |
| `/sauth/settings` | `code` 必填 | 已发布配置的 `code`、`type` 和字符串 `value`，按类型解析。未发布、停用或不存在时统一拒绝 |

以 `GET /sauth/settings?code=orders.pageSize` 为例，演示租户 1001 返回以下内容。

```json
{
  "code": "0",
  "data": { "code": "orders.pageSize", "type": "number", "value": "20" },
  "message": "操作成功"
}
```

从 `applications` 选应用后带 `appCode` 查菜单和权限，只取应用资源与成员权限的交集。省略时取当前租户全部有效权限。服务端仍须用 `@HasPermission` 等鉴权并按租户过滤数据。
