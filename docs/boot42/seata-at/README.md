# 验证 OpenFeign 的 XID 传播和 Seata AT 回滚

在仓库根目录使用 JDK 17、Maven 3.9 和 Windows 上的 PowerShell 7.4 或更高版本。需要本地 Docker、`mysql:8.4` 镜像和独立的 Seata 2.5.0 事务协调器（TC）。请使用空闲的本机测试端口。测试会提交和回滚全局事务，不能使用共享业务协调器。

先按[根目录方案](../../../SPRING_BOOT_4_MIGRATION.md)以 `-Install` 运行回归脚本，确保项目内的 `target/phase2-repo` 已包含本分支同版本构件。示例直接使用 SCA Starter，显式引入 Cloud 事务和 OpenFeign 模块，关闭 Nacos 和业务表自动创建。TC 启动参数可参考 [Apache Seata Docker 部署说明](https://seata.apache.org/docs/ops/deploy-by-docker/)。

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

脚本使用随机密码启动一次性 MySQL 并创建 `orders`、`stock` 两个隔离库。每个库都建有业务表和小写 `undo_log`。两个独立 Java 进程分别持有一个库的连接，均设置 `seata.enable-auto-data-source-proxy=true` 和 `seata.client.undo.log-table=undo_log`。Cloud 模块原有默认表名为 `UNDO_LOG`。生产迁移需按库核对大小写和实际表结构。

1. 请求 1 提交。订单进程开启全局事务，两个服务分别经 Spring 本地事务调用 Easy4j ORM。库存进程用 OpenFeign 收到的 XID 完成写入并回传。两个库均须保留主键 1 且 XID 相同。
2. 请求 2 回滚。两个本地分支都成功后才抛出专用异常。异常越过全局事务切面后由控制器识别，其他故障直接导致测试失败。两库均须只剩原记录，两个回滚表均须清空。
3. 两个应用的 Tomcat 各使用一个工作线程。每轮结束后另发无事务请求，检查工作线程未残留 XID。控制台两行结果应分别以 `commit` 和 `rollback` 开头，XID 不同，均包含 `orders=1 stock=1 undo=0 contexts=clean`。

进程日志保存在本目录的 `target/<本次标识>/`，可以用本次回滚 XID 检查两个分支的二阶段记录。脚本退出时关闭两个 Java 进程及临时 MySQL。自备的 TC 由调用方管理。该样例使用同一 MySQL 实例的两个库，未覆盖多机故障、跨版本事务客户端、XA 或 Saga。
