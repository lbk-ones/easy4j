# 验证 OpenFeign 的 XID 传播和 Seata AT 回滚

在仓库根目录使用 Windows 上的 PowerShell 7.4+、JDK 17、Maven 3.9 和本地 Docker。准备 `mysql:8.4`、空闲端口及[独立 Seata 2.5.0 协调器](https://seata.apache.org/docs/ops/deploy-by-docker/)（TC）。**测试会提交和回滚全局事务，禁止使用共享业务 TC。**

先按[迁移记录](../../../SPRING_BOOT_4_MIGRATION.md)加 `-Install` 将当前构件装入 `target/phase2-repo`。示例使用 SCA Starter、Cloud 事务和 OpenFeign，关闭 Nacos 和业务表自动创建。

```powershell
$repo = "$PWD/target/phase2-repo"
mvn -B -ntp -f docs/boot42/seata-at/pom.xml package "-Dmaven.jar.forceCreation=true" `
    "-Dmaven.repo.local=$repo" "-Dmaven.repo.local.tail=$HOME/.m2/repository"
if ($LASTEXITCODE) { throw 'AT 应用构建失败' }

# 示例在 Docker 中新建独立 TC。已有本机隔离 TC 时可直接调用 run.ps1。
$name = "easy4j-test-tc-$([guid]::NewGuid())"
docker run --rm -d --name $name -p 127.0.0.1:18091:18091 `
    -e SEATA_IP=127.0.0.1 -e SEATA_PORT=18091 -e STORE_MODE=file apache/seata-server:2.5.0
if ($LASTEXITCODE) { throw 'TC 启动失败' }
try {
    for ($n=0; $n -lt 60; $n++) {
        if (docker logs $name 2>&1 | Select-String 'Server started, service listen port: 18091') { break }
        Start-Sleep -Seconds 1
    }
    if ($n -eq 60) { throw 'TC 启动超时，请检查容器日志' }
    ./docs/boot42/seata-at/run.ps1 -Tc 127.0.0.1:18091
} finally {
    docker stop $name
}
```

脚本用随机密码启动临时 MySQL。两个 Java 进程分别访问 `orders`、`stock` 库，设置 `seata.enable-auto-data-source-proxy=true` 和 `seata.client.undo.log-table=undo_log`。Cloud 默认表名为 `UNDO_LOG`，迁移前逐库核对大小写和表结构。

1. **提交**　订单开启全局事务，库存通过 OpenFeign 接收并回传 XID。两端用 Spring 本地事务调用 Easy4j ORM，XID 一致，两库都保留主键 1。
2. **回滚**　两分支写入后抛出专用异常，由全局事务切面外的控制器识别。其他故障直接判失败。两库只剩原记录，回滚表清空。
3. **清理**　两端各用一个 Tomcat 工作线程，每轮用无事务请求检查 XID 残留。`commit` 和 `rollback` 两行的 XID 应不同，均含 `orders=1 stock=1 undo=0 contexts=clean`。

按回滚 XID 在本目录 `target/<本次标识>/` 核查二阶段日志。脚本退出时关闭应用和临时 MySQL，自备 TC 由调用方关闭。未覆盖多机故障、跨版本客户端、XA 或 Saga。
