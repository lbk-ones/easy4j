# ej-console-example

基于 `ej-spring-boot-starter` 的控制台示例。完整场景连接 Kiri 中的 MySQL 和单节点 Redis，Quartz 使用 MySQL 保存任务，默认启用 `rpc` profile。以下配置与凭据仅用于本地测试。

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

## 1. 启动 MySQL 和 Redis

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

打开 <http://localhost:9088/e4j/console/>，用户名 `example`，密码 `example-password`。默认连接地址和凭据在 `application.yml` 中；RPC 使用相同的 MySQL 数据库，配置在 `application-rpc.yml` 中。

## 3. 生成示例数据

```powershell
curl.exe http://localhost:9088/example/ping
curl.exe -X POST http://localhost:9088/example/order
curl.exe -X POST http://localhost:9088/example/lock
curl.exe -X POST http://localhost:9088/example/unlock
```

`ping` 生成请求日志，`order` 同时生成请求日志和操作日志。订单执行约三秒，期间可在幂等页面查看数据库记录，重复提交会被拦截。`lock` 和 `unlock` 分别创建、释放示例数据库锁。Quartz 页面展示每分钟执行一次的示例任务；Redis 页面展示当前连接及指标；启用 `rpc` profile 后可在 RPC 页面查看 JDBC 注册节点。
