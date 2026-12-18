# OAuth2 单点登录与令牌内省

Easy4j 3.0.0 的 `ej-sauth` 可为自有应用提供统一登录、应用工作台和保密客户端授权码流程。使用现有用户表、RBAC 和会话，无需另装 OAuth2 服务或客户端库。应用由管理员预先登记和授权，适合有可信后端的内部应用。未开放隐式授权、密码授权、刷新令牌和 OIDC ID Token。

[定制品牌、布局和登录表单](PORTAL.md) · [多标识、邮箱口令和安全策略](LOGIN.md)

## 先看示例

按[控制台示例](../../ej-texample/ej-console-example/README.md#体验单点登录)启动 `sauth-demo`，使用租户 `1001`、账号 `lin` 和示例密码。全程使用 `127.0.0.1`，避免和 `localhost` 混用导致 Cookie 不共享。

- [统一登录](http://127.0.0.1:9091/oauth2/login) 进入[应用工作台](http://127.0.0.1:9091/oauth2/workbench)，只展示有权访问的应用。
- [直接进入订单](http://127.0.0.1:9091/oauth2/login?tenant_id=1001&app=orders) 首次要求登录，已有同租户会话时直接进入。订单端完成授权码兑换、内省、即时撤销后展示结果。
- [SsoClientDemo](../../ej-texample/ej-console-example/src/main/java/io/github/lbkones/consoleexample/app/SsoClientDemo.java) 使用 JDK HTTP 在同一示例进程内模拟两个独立客户端。打开[报表中心](http://127.0.0.1:9091/oauth2/login?tenant_id=1001&app=reports)可验证同一会话无需重新登录。生产应用应在自己的后端完成回调，独立保存凭据和应用会话。

| 登录页 | 应用工作台 |
| --- | --- |
| ![统一登录](docs/oauth-login.png) | ![已授权的订单工作台和报表中心](docs/oauth-workbench.png) |

## 服务端和应用登记

在[内置租户服务端](README.md)配置主库、用户和角色。密钥从环境注入。`ej-sauth-admin` 与 `ej-console` 提供登记界面，图标另选 [ej-storage](../ej-storage/README.md)。

```properties
easy4j.sauth.enabled=true
easy4j.sauth.server=true
easy4j.sauth.register-to-nacos=false
easy4j.sauth.user-impl-type=default
easy4j.sauth.rbac-enabled=true
easy4j.sauth.jwt-secret=${SAUTH_JWT_SECRET}
easy4j.sauth.oauth2.server-enabled=true
easy4j.sauth.oauth2.code-ttl-seconds=90
easy4j.sauth.oauth2.access-token-ttl-seconds=3600
```

`oauth2.server-enabled` 默认关闭。授权码有效期 1～600 秒，访问令牌 1～86400 秒，实际值不超过当前登录会话剩余时间。授权服务自动建 `sys_sec_oauth_grant`。已关闭内部建表的环境须先迁移用户、会话和授权表。

1. 在「身份与访问管理 → 应用管理」新建应用，示例编码 `orders`。配置应用入口 `https://orders.example.org/start` 和回调 `https://orders.example.org/callback`。二者承担不同职责，入口发起授权，回调只接收授权结果。
2. 设置允许的范围，如 `profile permissions`。`profile` 默认返回用户资料，`permissions` 返回用户有效权限和该应用资源的交集。可登记其他以空格分隔的范围，由应用自行校验。范围本身不授予业务权限。
3. 保存一次性显示的 `clientId` 和 `clientSecret`，密钥只交给应用后端。已有应用可用「签发密钥」补齐客户端。留空回调可只作工作台链接。
4. 将应用关联到成员、机构、部门或角色，另关联该应用使用的资源。仅关联资源不会让应用可见。停用账号、成员、租户或应用，撤销可见性，内省会重新判断。重新签发密钥使旧密钥及其绑定令牌失效。

生产端和回调均用 HTTPS。反向代理应限制可信来源，正确传递原协议、主机和端口。HTTP 只供本机回环测试。回调须与登记值逐字匹配，不允许通配符、地址片段、用户凭据或占用 `code/state/error/iss/error_description` 参数名。

## 浏览器入口

所有路径相对认证应用上下文。`app` 是租户内应用编码，`client_id` 是全局客户端标识，二者选一。登录后只允许跳转到数据库登记的入口，不接受任意返回地址。

| 请求 | 作用 |
| --- | --- |
| `GET /oauth2/login` | 登录后打开工作台。多租户账号需选择租户 |
| `GET /oauth2/login?tenant_id=1001&app=orders` | 直接进入该租户的指定应用 |
| `GET /oauth2/login?client_id=ej_...` | 自动定位租户和应用 |
| `GET /oauth2/launch?tenant_id=1001&app=orders` | 指定应用启动，也支持 `client_id` |
| `GET /oauth2/workbench`、`GET /oauth2/apps` | 工作台页面、当前登录者及其可见应用。后者未登录返回 401 |
| `GET /oauth2/login-options`、`GET /oauth2/challenge` | 读取当前入口策略与一次性图形、滑块挑战 |
| `POST /oauth2/email-code` | 向已登记的邮箱发送一次性口令 |
| `POST /oauth2/login` | 同源表单 `username` 加 `password` 或 `email_code`，按需携带 `tenant_id` 和挑战，成功 204 并写入 `EJ_SSO` |
| `POST /oauth2/logout` | 同源空表单，注销中心会话并清除 Cookie，成功 204 |

统一登录与业务会话按服务端记录的用途隔离。升级前的工作台会话需重新登录，业务令牌不能代替 `EJ_SSO`。登录与退出提交 `application/x-www-form-urlencoded`，带 `X-Easy4j-SSO: 1`。Cookie 限定在 `/oauth2` 子路径，设置 HttpOnly 和 SameSite=Lax，HTTPS 下加 Secure。切换租户重新登录。业务系统另建的本地会话需自行销毁或定期内省，不会自动接收退出通知。

## 应用后端接入

使用[授权码模式](https://www.rfc-editor.org/rfc/rfc6749.html#section-4.1)及 [PKCE S256](https://www.rfc-editor.org/rfc/rfc7636.html)。每次进入应用时生成独立的高熵 `state` 和 `code_verifier`，绑定发起登录的浏览器会话，短时有效并一次消费。`code_verifier` 用 43～128 个 ASCII 非保留字符，`code_challenge` 为 SHA-256 摘要的无填充 Base64URL。

1. 跳转到授权地址。`state` 必填，最多 512 字符。动态参数应分别 URL 编码。
2. 应用回调校验并消费 `state`，遇到 `error` 或状态不匹配立即终止。收到 `code` 后在后端换取令牌。无效客户端或回调不会重定向。
3. 令牌、内省、撤销均使用 POST 表单和 `Authorization: Basic base64(client_id:client_secret)`。禁止在 URL、前端或日志中传递密钥和访问令牌。表单上限 16 KiB，不接受重复字段。

```http
GET /oauth2/authorize?response_type=code&client_id=CLIENT_ID&redirect_uri=https%3A%2F%2Forders.example.org%2Fcallback&scope=profile%20permissions&state=STATE&code_challenge=CHALLENGE&code_challenge_method=S256
```

```bash
curl -u "$CLIENT_ID:$CLIENT_SECRET" "$ISSUER/oauth2/token" \
  -d grant_type=authorization_code --data-urlencode "code=$CODE" \
  --data-urlencode "redirect_uri=$CALLBACK" --data-urlencode "code_verifier=$VERIFIER"
```

成功返回 `access_token`、`token_type=Bearer`、`expires_in`（秒）和 `scope`。同一授权码只能兑换一次，检测到有效重放会撤销关联令牌。网络中断后重新发起授权。`GET /oauth2/userinfo` 接受 `Authorization: Bearer <access_token>`，返回主体、租户及范围允许的资料。

### 令牌内省与撤销

```bash
curl -u "$CLIENT_ID:$CLIENT_SECRET" "$ISSUER/oauth2/introspect" \
  --data-urlencode "token=$ACCESS_TOKEN" -d token_type_hint=access_token
```

按 [RFC 7662](https://www.rfc-editor.org/rfc/rfc7662.html) 返回原始 JSON。下例省略真实客户端标识，时间为 Unix 秒。

```json
{
  "active": true,
  "client_id": "ej_example",
  "aud": "ej_example",
  "token_type": "Bearer",
  "scope": "profile permissions",
  "sub": "1001:7",
  "tenant_id": 1001,
  "iat": 1800000000,
  "exp": 1800003600,
  "user_id": 7,
  "username": "lin",
  "name": "林晓雨",
  "permissions": ["order:read"]
}
```

- 令牌未知、过期、已撤销、属于其他应用或中心会话失效时仅返回 `{"active":false}`。客户端认证失败为 401 `invalid_client`。资源端须验证 `active`、`aud`、租户、有效期和所需授权范围，接口不可用时拒绝访问。
- `sub` 为 `租户编号:用户编号`。Easy4j 作为[资源端](README.md#oauth2-访问令牌)时，`audience` 填应用的 `client_id`。默认通过本地 `map_code` 唯一映射主体。若多个租户共享同一全局账号且需要映射多个外部主体，实现 `OAuth2IdentityProvider`，保留令牌绑定的租户。
- `POST /oauth2/revoke` 以相同 Basic 凭据提交 `token`，只撤销本应用的访问令牌，成功返回 200。当前应用处理 `invalid_grant` 时重新登录，处理 `invalid_scope` 时核对登记范围，处理 `access_denied` 时检查应用可见性。
- 授权服务仅存授权码和令牌摘要，关联会话标识加密保存。签发时按需清理过期记录。依照 [OAuth 2.0 安全建议](https://www.rfc-editor.org/rfc/rfc9700.html)，回调应及时清理地址栏中的授权码，并避免向第三方发送回调 URL。
