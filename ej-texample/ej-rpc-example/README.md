# RPC 监控演示

从仓库根目录启动，监控数据存入进程内 H2。

```powershell
mvn -P rpc-example -pl :ej-rpc-example-main -am "-DskipTests" package
java -jar ej-texample/ej-rpc-example/ej-rpc-example-main/target/ej-rpc-example-main-3.0.0.jar
```

以 `demo` / `rpc-demo` 登录[控制台](http://127.0.0.1:9096/e4j/console/index.html)，打开「微服务 RPC 监控」。启动时建表，每 15 秒封窗，首次上报前数据为空。

| 服务 | 可观察的行为 |
| --- | --- |
| `order-demo` | 通过 Easy4j 二进制协议持续查询成功。 |
| `inventory-demo` | 每 12 次请求有一次延迟 450 毫秒，超过客户端的 220 毫秒预算。客户端记录超时，服务端完成后仍记录成功。 |
| `payment-demo` | 通过 HTTP 调用，周期性产生业务失败。 |

`easy4j.rpc.monitor` 采集写入，`easy4j.rpc-monitor.query` 查询同一 H2 库。用 `SERVER_PORT`、`RPC_DEMO_PORT`、`RPC_DEMO_PASSWORD` 覆盖控制台端口 9096、RPC 端口 19296 和密码。

示例关闭 `ResFuture` 日志，超时仍计入趋势。排查失败时开启 `io.github.lbkones.rpcexample.DemoTraffic` 的 DEBUG 日志。
