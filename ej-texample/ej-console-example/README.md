# ej-console-example

JDK 17，在仓库根目录构建一次。控制台账号 `example` / `example-password`。**所有演示账号和配置仅限本机隔离环境。**

| 场景 | 端口 | 依赖 |
| --- | --- | --- |
| 租户权限 `sauth-demo` | 9091 | 内存 H2，重启重置数据 |
| [远程鉴权](#双进程验证-ej-rpc-鉴权) | 9092、9093、19091 | 两个独立 H2 |
| [Redis 监控](#快速查看-redis-监控) | 9089 | 内存 H2 和 Redis |
| 默认 `rpc` | 9088 | MySQL 和 Redis |

## 快速体验租户权限

```powershell
mvn -Pconsole-example -pl :ej-console-example -am "-DskipTests" package
java -jar ej-texample/ej-console-example/target/ej-console-example.jar --spring.profiles.active=sauth-demo
```

登录[控制台](http://127.0.0.1:9091/e4j/console/index.html)打开「身份与访问管理」，或直达[管理页](http://127.0.0.1:9091/e4j/console/tools/sauth/index.html)。SQL、JSON、日志和 PDF 工具见[内网工具集](http://127.0.0.1:9091/e4j/console/tools/intranet-toolkit.html)。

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

在[资源权限](http://127.0.0.1:9091/e4j/console/tools/sauth/index.html#permissions)打开「菜单排序」。将「成员目录」拖到「报表中心」上方换序，拖入则变成子菜单。移动自动保存，也可编辑上级。

![工作台下的两个子菜单，拖动可调整顺序和层级](docs/sauth-menu.png)

在「接入调试」以林晓雨登录，核对「当前身份」和「导航菜单」中的 `parentCode`、`sortOrder`。[会话详情](http://127.0.0.1:9091/e4j/console/tools/sauth/index.html#sessions)显示 IP、客户端、登录时间及调用方提供的 `X-Device-Id`。

![会话详情中的登录来源和有效期](docs/sauth-session.png)

### 体验组织、应用与业务接口

1. 「组织与成员」支持编辑工号、职务、直属部门和批量维护机构。点「查看 JSON」核对扩展信息。
2. 在「应用管理」查看 `orders` 关联对象，也可从角色和部门反向维护。「授权关系」展示关联扩展信息。
3. 「基础数据」提供 `order.status` 字典和 `orders.pageSize` 读取范围。
4. 用下方业务账号在[接入调试](http://127.0.0.1:9091/e4j/console/tools/sauth/index.html#api)分别登录两个租户。应都能看到订单工作台。`order:read` 分别为 `true` 和 `false`，`orders.pageSize` 分别为 20 和 50。详见[业务 API](../../ej-modules/ej-sauth/API.md)。

![接入调试中查看当前账号的机构和任职信息](docs/sauth-api.png)

### 用 PowerShell 对比两个租户

业务账号为 `lin` / `Easy4j-demo-2026`。在另一个终端运行。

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

在两个终端依次启动认证端和业务端。仅认证端持有账号和权限。

```powershell
java -jar ej-texample/ej-console-example/target/ej-console-example.jar --spring.profiles.active=sauth-demo,sauth-rpc --easy4j.server-port=9093
```

```powershell
java -jar ej-texample/ej-console-example/target/ej-console-example.jar --spring.profiles.active=sauth-demo,sauth-client
```

[认证端](http://127.0.0.1:9093/e4j/console/tools/sauth/index.html)通过 `@RpcService` 在本机 19091 导出契约，完整任职和应用见其 `/sauth/me`。业务端 9092 只发起 RPC 调用，额外提供 `IdentityController` 演示远程登录。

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

沿用 `sauth-demo` 的 H2 与端口，以下配置可替代 YAML 中的对应开关。

```properties
easy4j.sauth.enabled=true
easy4j.sauth.server=true
easy4j.sauth.register-to-nacos=false
easy4j.sauth.rbac-enabled=true
easy4j.console.enabled=true
easy4j.console.username=example
easy4j.console.password=example-password
```

数据由 [SauthDemo](src/main/java/example/console/SauthDemo.java) 创建。正式接入见[认证模块](../../ej-modules/ej-sauth/README.md)和[管理界面](../../ej-modules/ej-sauth-admin/README.md)。

## 快速查看 Redis 监控

已有 Redis 可复用，否则用 Kiri 创建本机实例。

```powershell
docker --context kiri run -d --name easy4j-console-redis -p 127.0.0.1:16379:6379 redis:7.4
docker --context kiri exec easy4j-console-redis redis-cli ping
```

按开头命令构建后运行。

```powershell
java -jar ej-texample/ej-console-example/target/ej-console-example.jar --spring.profiles.active=redis-demo
```

登录 [Redis 监控](http://127.0.0.1:9089/e4j/console/index.html#/redis)，每 2 秒采样一次，两次后可见趋势。地址可用 `--easy4j.redis-server-url=127.0.0.1:实际端口` 覆盖。

| 位置 | 预期效果 |
| --- | --- |
| 总览 | 实例和业务分别显示命中率，回源压力和 Redis 延迟随采样更新 |
| 业务缓存 | 普通缓存定期主动失效并重新加载，订单降级缓存同时产生正常命中、空结果命中和强制刷新 |
| 库存降级详情 | 大约在启动 8 秒后出现五次 Redis 类型错误，随后约 30 秒进入熔断旁路，最后探测成功并恢复。每分钟重复一次 |
| Redis 实例 | 显示真实 Redis 版本、连接、内存和 Key 空间。库存熔断期间 Redis 仍会正常响应 PING |

仅短 TTL 演示键触发类型错误。回源函数为模拟，Redis 调用和指标为实测。

## 1. 准备完整示例的数据库和 Redis

默认 [application.yml](src/main/resources/application.yml) 使用本机 MySQL 13306 和 Redis 16379。[application-rpc.yml](src/main/resources/application-rpc.yml) 的 `easy4j.rpc.registry-jdbc-url` 引用主库 `easy4j.data-source-url`，监控读写库沿用注册库。

已有实例可直接启动。首次用 Kiri 时只创建缺少的容器，待 MySQL 初始化后检查连通性。

```powershell
docker context ls
docker --context kiri version
docker --context kiri run -d --name easy4j-console-mysql -p 127.0.0.1:13306:3306 -e MYSQL_ROOT_PASSWORD=console-root -e MYSQL_DATABASE=console_example -e MYSQL_USER=console -e MYSQL_PASSWORD=console-password mysql:8.4
docker --context kiri run -d --name easy4j-console-redis -p 127.0.0.1:16379:6379 redis:7.4
docker --context kiri ps
docker --context kiri exec easy4j-console-mysql mysqladmin ping -h 127.0.0.1 -uconsole -pconsole-password
docker --context kiri exec easy4j-console-redis redis-cli ping
```

宿主机连接映射端口，避免容器域名被代理或 DNS 误解析。用 `docker --context kiri stop easy4j-console-mysql easy4j-console-redis` 停止，换成 `start` 重启。停止保留数据，未挂卷的容器删除后数据丢失。

仅旧库的 `sys_lock.remark` 仍为 `datetime` 时执行下列修复。

```powershell
docker --context kiri exec easy4j-console-mysql mysql -uconsole -pconsole-password console_example -e "ALTER TABLE sys_lock MODIFY COLUMN remark varchar(500) COMMENT '备注'"
```

## 2. 启动示例

```powershell
java -jar ej-texample/ej-console-example/target/ej-console-example.jar
```

也可运行 `example.console.ConsoleExampleApplication`。默认启用 `rpc`，可显式传入 `--spring.profiles.active=rpc`。访问[完整控制台](http://localhost:9088/e4j/console/)。

### 如何区分演示超时与管理页异常

| 现象 | 处理 |
| --- | --- |
| `A00003` 和 `No static resource sauth/profile` | 确认端口对应进程。连同 `ej-sauth`、`ej-sauth-admin` 重建并重启示例，刷新页面 |
| `Invoke-RestMethod http://127.0.0.1:9088/sauth/profile` 未带令牌却未返回 `A00029` | 检查 `easy4j.sauth.enabled`、`easy4j.sauth.server`、`easy4j.sauth.rbac-enabled` 均为 `true` |
| 约每 6 秒一次 `Wait response in 220/ms timeout` | 预期行为。每 500 毫秒查库存，每 12 次延迟一次 450 毫秒，超过 220 毫秒预算。只测权限可用 `sauth-demo` |
| `GET /e4j/console/api/sauth` 查询最近 100 条审计报 `dbType db2`、`token IDENTIFIER OFFSET` | 连同 `ej-db-access` 重建并重启，保留 Druid SQL 防火墙 |

## 3. 生成示例数据

完整环境无预置业务账号。先在「身份与访问管理」创建租户和成员，再用该成员登录。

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

`ping` 写请求日志，`order` 另写操作日志。约 3 秒的订单执行期间可查看幂等记录，重复提交会被拦截。`lock` / `unlock` 获取或释放数据库锁。控制台可查看每分钟的任务、Redis 指标和 RPC 注册节点。
