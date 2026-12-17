#requires -Version 7.4
# 只在回环地址运行，TC 使用调用方显式提供的独立测试实例。
param(
    [Parameter(Mandatory)]
    [ValidatePattern('^127[.]0[.]0[.]1:[0-9]+$')]
    [string] $Tc
)
$ErrorActionPreference = 'Stop'
if (!$env:JAVA_HOME -or !(Select-String -Path "$env:JAVA_HOME/release" -Pattern '^JAVA_VERSION="17[."]')) {
    throw 'JAVA_HOME 必须指向 JDK 17'
}
$jar = (Resolve-Path "$PSScriptRoot/target/easy4j-at-probe-1.0.jar").Path
$run = [guid]::NewGuid().ToString('N')
$dir = New-Item -ItemType Directory "$PSScriptRoot/target/$run"
Write-Host "进程日志位于 $dir"
$container = "easy4j-at-$run"
$children = [System.Collections.Generic.List[System.Diagnostics.Process]]::new()
$secret = [guid]::NewGuid().ToString('N')

function Invoke-ProbeSql([string] $Sql) {
    $rows = $Sql | docker exec -i $container sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot -N -B'
    if ($LASTEXITCODE) { throw '验证库操作失败' }
    return $rows
}

function Start-ProbeService([string] $Name, [string] $Peer) {
    $socket = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, 0)
    $socket.Start()
    $port = $socket.LocalEndpoint.Port
    $socket.Stop()
    $url = "http://127.0.0.1:$port"
    $environment = @{
        PROBE_NAME = $Name
        PROBE_TC = $Tc
        PROBE_PEER = $Peer
        PROBE_DATABASE = "jdbc:mysql://127.0.0.1:${dbPort}/${Name}?allowPublicKeyRetrieval=true&useSSL=false@root:$secret"
    }
    $process = Start-Process "$env:JAVA_HOME/bin/java.exe" -WindowStyle Hidden -PassThru -WorkingDirectory $dir `
        -ArgumentList @('-Dfile.encoding=UTF-8', '-XX:ActiveProcessorCount=3', '-jar', ('"' + $jar + '"'), "--server.port=$port") `
        -RedirectStandardOutput "$dir/$Name.log" -RedirectStandardError "$dir/$Name.err" -Environment $environment
    $children.Add($process)
    for ($i=0; $i -lt 80 -and !$process.HasExited; $i++) {
        Start-Sleep -Seconds 1
        if (Select-String -LiteralPath "$dir/$Name.log" -Pattern 'Started AtApplication' -Quiet) {
            $idle = Invoke-RestMethod "$url/idle" -TimeoutSec 10
            if ($idle.code -ne '0' -or $idle.data -ne $true) { throw "初始线程状态异常 $Name" }
            return $url
        }
    }
    throw "应用未能启动，请检查 $dir/$Name.log"
}

$previousPassword = $env:MYSQL_ROOT_PASSWORD
$started = $false
try {
    $env:MYSQL_ROOT_PASSWORD = $secret
    docker run --pull=never --rm -d --name $container -p 127.0.0.1::3306 -e MYSQL_ROOT_PASSWORD -e MYSQL_ROOT_HOST=% mysql:8.4 | Out-Null
    if ($LASTEXITCODE) { throw '临时 MySQL 启动失败' }
    $started = $true
    $env:MYSQL_ROOT_PASSWORD = $previousPassword
    $dbPort = (docker port $container 3306/tcp).Split(':')[-1]
    for ($attempt=0; $attempt -lt 60; $attempt++) {
        Start-Sleep -Seconds 1
        docker exec $container sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -h127.0.0.1 -uroot -e "SELECT 1"' *> $null
        if (!$LASTEXITCODE) { break }
    }
    if ($LASTEXITCODE) { throw 'MySQL 就绪超时' }
    # 只向本次临时容器的两个新库写入表结构。应用不依赖现有业务库或历史数据。
    foreach ($schema in 'orders','stock') {
        Invoke-ProbeSql @"
CREATE DATABASE $schema;
USE $schema;
CREATE TABLE probe_entry (id BIGINT PRIMARY KEY, xid VARCHAR(128) NOT NULL) ENGINE=InnoDB;
CREATE TABLE undo_log (
    branch_id BIGINT NOT NULL, xid VARCHAR(128) NOT NULL, context VARCHAR(128) NOT NULL,
    rollback_info LONGBLOB NOT NULL, log_status INT NOT NULL, log_created DATETIME(6) NOT NULL,
    log_modified DATETIME(6) NOT NULL, UNIQUE KEY uk_xid_branch(xid, branch_id)
) ENGINE=InnoDB;
"@
    }
    $stock = Start-ProbeService 'stock' 'http://127.0.0.1:1'
    $orders = Start-ProbeService 'orders' $stock
    foreach ($step in @(@{ id=1; cancel='false'; action='commit' }, @{ id=2; cancel='true'; action='rollback' })) {
        $result = Invoke-RestMethod "$orders/transfer/$($step.id)?cancel=$($step.cancel)" -Method Post -TimeoutSec 65
        $action, $xid = "$($result.data)".Split('/', 2)
        if ($result.code -ne '0' -or $action -ne $step.action -or !$xid) {
            throw "全局事务未按预期完成，动作 $($step.action)，业务码 $($result.code)"
        }
        if ($step.id -eq 1) { $committed = $xid }
        if ($step.id -eq 2 -and $xid -eq $committed) { throw '两次全局事务复用了 XID' }
        # 直接从独立连接核对提交记录保留，回滚记录消失，等待异步二阶段提交清理 undo_log。
        foreach ($schema in 'orders','stock') {
            for ($i=0; $i -lt 20; $i++) {
                $rows = @(Invoke-ProbeSql "SELECT id,xid FROM $schema.probe_entry ORDER BY id; SELECT COUNT(*) FROM $schema.undo_log;")
                if ($rows.Count -eq 2 -and $rows[0] -eq "1`t$committed" -and $rows[1] -eq '0') { break }
                Start-Sleep -Milliseconds 500
            }
            if ($i -eq 20) { throw "二阶段数据不一致 $schema" }
        }
        foreach ($url in $orders,$stock) {
            $idle = Invoke-RestMethod "$url/idle" -TimeoutSec 10
            if ($idle.code -ne '0' -or $idle.data -ne $true) { throw "事务上下文残留 $url" }
        }
        Write-Host "$action xid=$xid orders=1 stock=1 undo=0 contexts=clean"
    }
} finally {
    $env:MYSQL_ROOT_PASSWORD = $previousPassword
    foreach ($process in $children) {
        if (!$process.HasExited) { $process.Kill(); $process.WaitForExit() }
        $process.Dispose()
    }
    if ($started) {
        docker stop $container | Out-Null
        if ($LASTEXITCODE) { throw "请核对临时 MySQL 容器 $container 的清理状态" }
        Write-Host '临时 MySQL 已停止并自动删除'
    }
}
