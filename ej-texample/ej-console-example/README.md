# ej-console-example

基于 `ej-spring-boot-starter` 的控制台示例。默认启用 `rpc` profile，完整环境使用 `application.yml` 中的数据库和 Redis。以下凭据仅用于本地测试。

## 快速体验租户权限

使用 JDK 21 在仓库根目录执行以下命令。`sauth-demo` 使用进程内 H2，仅监听本机 9091 端口，重启会恢复演示数据。无需启动 Redis、Nacos、外部数据库或前端开发服务。

```powershell
mvn -Pconsole-example -pl :ej-console-example -am "-DskipTests" package
java -jar ej-texample/ej-console-example/target/ej-console-example.jar --spring.profiles.active=sauth-demo
```

使用 `example` / `example-password` 登录 [控制台](http://127.0.0.1:9091/e4j/console/index.html)，点击「身份与访问管理」，或打开[独立管理页](http://127.0.0.1:9091/e4j/console/tools/sauth/index.html)。

在控制台首页「开发工具」中点击[内网工具集](http://127.0.0.1:9091/e4j/console/tools/intranet-toolkit.html)，可在新标签页使用 SQL、JSON、日志扫描和 PDF 等工具。

![云杉科技的成员、部门和角色](docs/sauth-admin.png)

| 体验步骤 | 预期结果 |
| --- | --- |
| 打开云杉科技（1001） | 8 名成员、4 个角色、6 个资源，林晓雨是租户管理员 |
| 在成员行末的「更多操作」中调整成员排序号 | 数字较小的成员靠前，切换租户后仍使用该租户自己的顺序 |
| 切换到星河零售（1002） | 3 名共享账号，林晓雨只有访客权限 |
| 在星河零售点击「加入已有账号」 | 按姓名搜索并选择何远，已加入的 3 个账号不会重复出现 |
| 在「角色管理」打开「配置权限」，筛选权限组 | 可批量勾选当前组，其他组的选择保留到提交 |
| 登录两个租户并分别访问订单接口 | 1001 返回两条订单，1002 返回 `A00051` |
| 将 1001 的林晓雨改为只读访客，复用原令牌访问订单 | 下一次请求即被拒绝，可在操作审计查看变更 |
| 在在线会话中下线该用户 | 对应令牌失效，另一租户的会话仍然可用 |

### 调整菜单与查看会话

在云杉科技的[资源权限](http://127.0.0.1:9091/e4j/console/tools/sauth/index.html#permissions)中打开「菜单排序」。拖动「成员目录」到「报表中心」上方可交换次序，拖入「报表中心」可以改为其子菜单。每次移动自动保存，重新打开弹窗即可核对。编辑单个菜单时也可直接选择上级。

![工作台下的两个子菜单，拖动可调整顺序和层级](docs/sauth-menu.png)

在「接入调试」中用林晓雨登录，发送「当前身份」查看用户编号、任职机构与可见应用，再发送「导航菜单」检查 `parentCode` 和 `sortOrder`。另开[在线会话](http://127.0.0.1:9091/e4j/console/tools/sauth/index.html#sessions)，在行末点「详情」可核对来源 IP、客户端和登录时间。调用方传入 `X-Device-Id` 时还会显示设备编号。

![会话详情中的登录来源和有效期](docs/sauth-session.png)

### 体验组织、应用与业务接口

1. 在「组织与成员」检查机构和部门，编辑成员的工号、职务或直属部门。点击林晓雨的「查看 JSON」可看到嵌套扩展信息。机构的「批量维护」支持一起新增和修改。
2. 在「应用与权限 → 应用管理」查看订单工作台 `orders` 的「关联对象」。从「角色管理」或「部门管理」行末也可以反向维护应用。在「授权关系」检查每条关联的扩展信息。
3. 在「基础数据」查看 `order.status` 的字典项，以及 `orders.pageSize` 的值和读取范围。
4. 打开[接入调试](http://127.0.0.1:9091/e4j/console/tools/sauth/index.html#api)，选择林晓雨，输入 `Easy4j-demo-2026`，点击「发送请求」。依次试用「组织与任职」「可见应用」「权限检查」「业务配置」，最后点击「退出登录」并发送请求。
5. 切换到 1002 重新登录。两个租户都能看到订单工作台，`order:read` 的检查结果分别为 `true` 和 `false`，`orders.pageSize` 分别返回 `20` 和 `50`。完整的九个接口及脚本见[业务接入 API](../../ej-modules/ej-sauth/API.md)。

![接入调试中查看当前账号的机构和任职信息](docs/sauth-api.png)

### 用 PowerShell 对比两个租户

业务账号为 `lin` / `Easy4j-demo-2026`。另开 PowerShell 窗口验证两个租户。

```powershell
$base = 'http://127.0.0.1:9091'
foreach ($tenant in 1001, 1002) {
    $body = @{ username = 'lin'; password = 'Easy4j-demo-2026'; tenantId = $tenant } | ConvertTo-Json
    $identity = Invoke-RestMethod "$base/sauth/login" -Method Post -ContentType 'application/json' -Body $body
    if (-not $identity.data.token) { throw $identity.message }
    $headers = @{ 'X-Access-Token' = $identity.data.token }
    (Invoke-RestMethod "$base/sauth/me" -Headers $headers).data
    Invoke-RestMethod "$base/example/sauth/orders" -Headers $headers
}
```

### 双进程验证 ej-rpc 鉴权

先按开头命令构建示例。为避免与已运行的 9091 冲突，在两个终端分别运行下列命令。两个进程各自使用独立的 H2，只有认证端持有演示账号和权限。

```powershell
java -jar ej-texample/ej-console-example/target/ej-console-example.jar --spring.profiles.active=sauth-demo,sauth-rpc --easy4j.server-port=9093
```

```powershell
java -jar ej-texample/ej-console-example/target/ej-console-example.jar --spring.profiles.active=sauth-demo,sauth-client
```

认证端在 [9093](http://127.0.0.1:9093/e4j/console/tools/sauth/index.html) 提供完整目录和管理页，在本机 19091 通过 `@RpcService` 导出认证契约。业务端 9092 仅发起 RPC 调用。为了演示远程登录，示例在业务端额外装配 `IdentityController`。查看完整任职和应用请访问认证端的 `/sauth/me`。

```powershell
$client = 'http://127.0.0.1:9092'
foreach ($tenant in 1001, 1002) {
    $body = @{username = 'lin'; password = 'Easy4j-demo-2026'; tenantId = $tenant} | ConvertTo-Json
    $login = Invoke-RestMethod "$client/sauth/login" -Method Post -ContentType 'application/json' -Body $body
    if (-not $login.data.token) { throw $login.message }
    $headers = @{'X-Access-Token' = $login.data.token}
    Invoke-RestMethod "$client/example/sauth/orders" -Headers $headers
    Invoke-RestMethod "$client/sauth/logout" -Method Post -Headers $headers
    Invoke-RestMethod "$client/example/sauth/orders" -Headers $headers
}
```

租户 1001 返回租户编号和账号，1002 返回 `A00051`。两次退出后重用原令牌均返回 `A00035`。

### 使用 application.properties

示例使用的认证与控制台开关也可写成以下配置。沿用 `sauth-demo` 的 H2 数据源和端口即可，配置文件选一种格式维护。独立应用的[最小登录和完整权限配置](../../ej-modules/ej-sauth/README.md)还包括环境变量、接口调用和可选 OAuth2 配置。

```properties
easy4j.sauth.enabled=true
easy4j.sauth.server=true
easy4j.sauth.register-to-nacos=false
easy4j.sauth.rbac-enabled=true
easy4j.console.enabled=true
easy4j.console.username=example
easy4j.console.password=example-password
```

演示数据通过 [SauthDemo](src/main/java/example/console/SauthDemo.java) 调用管理服务创建。接入自己的应用请查看 [认证模块](../../ej-modules/ej-sauth/README.md) 和 [管理界面](../../ej-modules/ej-sauth-admin/README.md)。请勿在共享或生产环境启用这个演示 profile。

## 快速查看 Redis 监控

`redis-demo` profile 只需连接外部 Redis，示例数据源使用进程内 H2。已有 Redis 时直接复用，否则在 Kiri 启动一个本地实例。

```powershell
docker --context kiri run -d --name easy4j-console-redis -p 127.0.0.1:16379:6379 redis:7.4
docker --context kiri exec easy4j-console-redis redis-cli ping
```

使用 JDK 21，从仓库根目录构建和启动。Maven profile 将示例与本次工作区里的框架源码一起构建。

```powershell
mvn -P console-example -pl :ej-console-example -am "-DskipTests" package
java -jar ej-texample/ej-console-example/target/ej-console-example.jar --spring.profiles.active=redis-demo
```

以 `example` / `example-password` 登录 [Redis 监控](http://127.0.0.1:9089/e4j/console/index.html#/redis)。采样间隔为 2 秒，等待两个采样点即可看到趋势。刚启动时可选「最近 5 分钟」观察变化。如果 Redis 使用其他地址，启动时传入 `--easy4j.redis-server-url=127.0.0.1:实际端口`。

| 位置 | 预期效果 |
| --- | --- |
| 总览 | 实例和业务分别显示命中率，回源压力和 Redis 延迟随采样更新 |
| 业务缓存 | 普通缓存定期主动失效并重新加载，订单降级缓存同时产生正常命中、空结果命中和强制刷新 |
| 库存降级详情 | 大约在启动 8 秒后出现五次 Redis 类型错误，随后约 30 秒进入熔断旁路，最后探测成功并恢复。每分钟重复一次 |
| Redis 实例 | 显示真实 Redis 版本、连接、内存和 Key 空间。库存熔断期间 Redis 仍会正常响应 PING |

类型错误只使用短 TTL 的演示键。回源由进程内的示例函数模拟，控制台展示的驱动调用、命中、错误和耗时都由实际请求采样产生。

## 1. 准备完整示例的数据库和 Redis

当前 `application.yml` 与 `application-rpc.yml` 默认指向本机 Db2 的 `DEVDB`，Redis 使用 `127.0.0.1:16379`。已有这两个服务时可直接进入下一步。下列 MySQL 容器是可选环境，采用它时请同时调整应用和 RPC 的数据库连接。

```yaml
easy4j:
  data-source-url: jdbc:mysql://127.0.0.1:13306/console_example@console:console-password
  rpc:
    registry-jdbc-url: jdbc:mysql://127.0.0.1:13306/console_example
    registry-jdbc-username: console
    registry-jdbc-password: console-password
```

先启动 Kiri，并确认 Docker 客户端可以访问 `kiri` 上下文：

```powershell
docker context ls
docker --context kiri version
```

首次创建并启动两个容器（镜像不存在时会自动拉取）：

```powershell
docker --context kiri run -d --name easy4j-console-mysql -p 127.0.0.1:13306:3306 -e MYSQL_ROOT_PASSWORD=console-root -e MYSQL_DATABASE=console_example -e MYSQL_USER=console -e MYSQL_PASSWORD=console-password mysql:8.4
docker --context kiri run -d --name easy4j-console-redis -p 127.0.0.1:16379:6379 redis:7.4
```

MySQL 首次初始化可能需要等待数秒。确认服务已经就绪：

```powershell
docker --context kiri ps
docker --context kiri exec easy4j-console-mysql mysqladmin ping -h 127.0.0.1 -uconsole -pconsole-password
docker --context kiri exec easy4j-console-redis redis-cli ping
```

示例应用运行在宿主机时，通过 `127.0.0.1:16379` 访问 Redis 的端口映射。容器内部使用的域名和端口不一定适用于宿主机；如果自定义域名被本地代理或 DNS 解析到其他地址，可能导致 Redisson 连接中断。

停止后再次使用已有容器时，执行 `docker --context kiri start easy4j-console-mysql easy4j-console-redis`，无需重复执行 `run`。停止服务可执行 `docker --context kiri stop easy4j-console-mysql easy4j-console-redis`。示例没有挂载数据卷，容器删除后其中的数据也会丢失；普通停止和启动会保留数据。

如果旧版示例库已存在，并且 `sys_lock.remark` 是 `datetime`，需要手动将该字段改为文本；新建库会使用修正后的建表脚本：

```powershell
docker --context kiri exec easy4j-console-mysql mysql -uconsole -pconsole-password console_example -e "ALTER TABLE sys_lock MODIFY COLUMN remark varchar(500) COMMENT '备注'"
```

## 2. 启动示例

完整场景使用 JDK 21 和 Maven，从项目根目录构建并运行：

```powershell
mvn -P console-example -pl :ej-console-example -am "-DskipTests" package
java -jar ej-texample/ej-console-example/target/ej-console-example.jar
```

也可以在 IDE 中直接运行 `example.console.ConsoleExampleApplication`。完整场景默认启用 RPC 注册中心，也可显式指定 `rpc` profile：

```powershell
java -jar ej-texample/ej-console-example/target/ej-console-example.jar --spring.profiles.active=rpc
```

打开 <http://localhost:9088/e4j/console/>，用户名 `example`，密码 `example-password`。默认连接地址和凭据在 `application.yml` 中，RPC 连接配置在 `application-rpc.yml` 中。

### 如何区分演示超时与管理页异常

- 如果登录可用，但「组织与任职」「可见应用」「导航菜单」等返回 `A00003`，日志出现 `No static resource sauth/profile`，先检查正在监听目标端口的进程。IDE 可能已更新静态文件，运行中的 Spring 容器仍使用旧路由。请一起构建 `ej-sauth`、`ej-sauth-admin` 和示例，重新运行 `ConsoleExampleApplication`，然后刷新管理页。
- 默认示例可用 `Invoke-RestMethod http://127.0.0.1:9088/sauth/profile` 验证路由。未带令牌时预期返回 `A00029`。若仍未注册，检查当前应用的 `easy4j.sauth.enabled`、`easy4j.sauth.server`、`easy4j.sauth.rbac-enabled` 是否都为 `true`。

- 完整示例每 500 毫秒发起一次库存查询。为展示 RPC 超时指标，`InventoryDemo` 每 12 次会延迟 450 毫秒，超过 `DemoTraffic` 配置的 220 毫秒。因此约每 6 秒会出现一次 `Wait response in 220/ms timeout`。只查看身份管理时，可用本文开头的 `sauth-demo` 独立环境。
- 身份管理页通过 `GET /e4j/console/api/sauth` 读取当前租户的最近 100 条审计记录。如旧包出现 `dbType db2` 和 `token IDENTIFIER OFFSET`，按上面的命令连同 `ej-db-access` 一起重新构建并重启示例，保留 Druid 的 SQL 防火墙。

## 3. 生成示例数据

完整环境没有预置业务账号。先在控制台的「身份与访问管理」创建租户和成员。以下命令使用该成员登录，账号有多个租户时在请求中填写对应编号。

```powershell
$credential = Get-Credential
$body = @{
    username = $credential.UserName
    password = $credential.GetNetworkCredential().Password
    tenantId = [long](Read-Host '租户编号')
} | ConvertTo-Json
$identity = Invoke-RestMethod 'http://localhost:9088/sauth/login' -Method Post -ContentType 'application/json' -Body $body
if (-not $identity.data.token) { throw $identity.message }
$headers = @{ 'X-Access-Token' = $identity.data.token }
Invoke-RestMethod 'http://localhost:9088/example/ping' -Headers $headers
Invoke-RestMethod 'http://localhost:9088/example/order' -Method Post -Headers $headers
Invoke-RestMethod 'http://localhost:9088/example/lock' -Method Post -Headers $headers
Invoke-RestMethod 'http://localhost:9088/example/unlock' -Method Post -Headers $headers
```

`ping` 生成请求日志，`order` 同时生成请求日志和操作日志。订单执行约三秒，期间可在幂等页面查看数据库记录，重复提交会被拦截。`lock` 和 `unlock` 分别创建、释放示例数据库锁。Quartz 页面展示每分钟执行一次的示例任务；Redis 页面展示当前连接及指标；启用 `rpc` profile 后可在 RPC 页面查看 JDBC 注册节点。
