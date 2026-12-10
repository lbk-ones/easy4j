# RPC 监控演示

在仓库根目录构建并启动示例。示例将监控数据写入进程内的 H2 关系库，适合本地验证。

```powershell
mvn -P rpc-example -pl :ej-rpc-example-main -am "-DskipTests" package
java -jar ej-texample/ej-rpc-example/ej-rpc-example-main/target/ej-rpc-example-main-2.1.6.jar
```

打开 [Easy4j 控制台](http://127.0.0.1:9096/e4j/console/index.html)，使用 `demo` / `rpc-demo` 登录，点击「微服务 RPC 监控」。监控表在启动时初始化。默认每 15 秒封窗，首轮上报前返回空数据。

| 服务 | 可观察的行为 |
| --- | --- |
| `order-demo` | 通过 Easy4j 二进制协议持续查询成功。 |
| `inventory-demo` | 每 12 次请求有一次延迟 450 毫秒，超过客户端的 220 毫秒预算。客户端记录超时，服务端完成后仍记录成功。 |
| `payment-demo` | 通过 HTTP 调用，周期性产生业务失败。 |

示例通过两套配置访问同一个 H2 库。`easy4j.rpc.monitor` 控制采集和写入，`easy4j.rpc-monitor.query` 为控制台提供查询。控制台默认使用 `9096`，RPC 默认使用 `19296`。可通过 `SERVER_PORT`、`RPC_DEMO_PORT` 和 `RPC_DEMO_PASSWORD` 设置本次启动的端口和控制台密码。

为减少预期超时刷屏，示例关闭了 `ResFuture` 的日志输出。超时仍计入客户端趋势，调用失败原因可通过 `example.rpc.DemoTraffic` 的 DEBUG 日志查看。
