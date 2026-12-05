# ej-console-example

基于 `ej-spring-boot-starter` 的控制台示例。默认连接 Kiri 中的 MySQL 和单节点 Redis，Quartz 使用 MySQL 保存任务；RPC JDBC 注册中心通过 `rpc` profile 启用。以下配置与凭据仅用于本地测试。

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

使用 JDK 21 和 Maven。在项目根目录先安装本地模块，再运行示例：

```powershell
mvn -DskipTests install
mvn -f ej-texample/pom.xml -N install
mvn -f ej-texample/ej-console-example/pom.xml org.springframework.boot:spring-boot-maven-plugin:3.5.9:run
```

也可以在 IDE 中直接运行 `example.console.ConsoleExampleApplication`。同时验证 RPC 注册中心时，在 IDE 启用 `rpc` profile，或执行：

```powershell
mvn -f ej-texample/ej-console-example/pom.xml -Dspring-boot.run.profiles=rpc org.springframework.boot:spring-boot-maven-plugin:3.5.9:run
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
