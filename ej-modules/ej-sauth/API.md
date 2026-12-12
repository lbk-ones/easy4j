# 业务系统接入 Sauth

在[控制台示例](../../ej-texample/ej-console-example/README.md)启动 `sauth-demo` 后，打开[接入调试](http://127.0.0.1:9091/e4j/console/tools/sauth/index.html#api)，选择成员、输入业务密码并发送登录请求。调试页会自动填入本次返回的令牌。也可以将 [OpenAPI 3.0 文件](../ej-sauth-admin/frontend/public/sauth-openapi.json)导入接口工具，指定服务根地址。业务应用无需依赖控制台。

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

开启 `easy4j.sauth.enabled=true` 和 `easy4j.sauth.server=true` 后使用身份接口。下面的路径相对于应用上下文。登录提交 JSON，其余请求使用 `X-Access-Token` 传递令牌。多租户账号切换租户时重新登录。使用[OAuth2 内省](README.md#oauth2-访问令牌)时改用 `Authorization: Bearer <access_token>`，按需携带 `X-Tenant-Id`。外部令牌的注销由签发方负责。

| 请求 | 输入 | 成功时的 `data` |
| --- | --- | --- |
| `POST /sauth/login` | `username`、`password`，多租户时指定 `tenantId` | 当前身份和 `token` |
| `GET /sauth/me` | 无 | `userId`、`username`、`name`、`tenantId`、`roles`、`permissions`、`staffNo`、`jobTitle`、`organizations`、`departments` 和 `applications` |
| `POST /sauth/logout` | 无 | 本地会话是否已撤销 |

登录可附带 `X-Device-Id` 请求头，最多保留 128 个字符，只作为设备标识展示。`/sauth/me` 不回传令牌。机构列表只包含当前账号在本租户的任职机构，当前单一任职模型下为零或一项。部门按直属到上级排列。应用及权限与 `/sauth/applications` 使用相同范围。未接入内置目录时组织、部门及应用列表为空。

接口统一返回 `EasyResult`。先检查 HTTP 状态和响应中的 `code`，成功为 `"0"`，失败读取 `message`。例如，缺少登录凭据可返回 `A00029`，访问未发布的配置返回 `A00051`。权限检查成功且结果为 `false` 表示当前用户没有该权限。

## 租户业务接口

以下六个接口还需开启 `easy4j.sauth.rbac-enabled=true` 并完成[内置 RBAC 配置](README.md)。接口从已认证身份读取租户和成员，调用方不能用查询参数切换租户或代查其他成员。查询参数使用 URL 编码。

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

应用首页可以先取 `applications`，进入应用后传入该应用的 `appCode` 获取菜单和检查权限。省略 `appCode` 时查询成员在当前租户的全部有效权限。指定应用时只返回应用关联资源和当前成员权限的交集。前端可据此控制导航与按钮。业务服务仍需使用 `@HasPermission` 等机制鉴权，并按当前租户过滤业务数据。
