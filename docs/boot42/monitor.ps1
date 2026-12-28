#requires -Version 7.4
# 验证 phase6.ps1 生成的独立 RPC 监控应用。每个数据库仅使用本轮创建的临时实例。
param([Parameter(Mandatory)][string] $Work)

$ErrorActionPreference = 'Stop'
if (!$env:JAVA_HOME -or !(Select-String -Path "$env:JAVA_HOME/release" -Pattern '^JAVA_VERSION="17[."]')) {
    throw 'JAVA_HOME 必须指向 JDK 17'
}
$Work = (Resolve-Path -LiteralPath $Work).Path
$projects = Import-Csv -LiteralPath "$Work/projects.csv"
$monitors = @($projects | Where-Object Starter -eq 'ej-rpc-monitor-spring-boot-starter')
$source = $projects | Where-Object { $_.Starter -eq 'ej-spring-boot-starter' -and $_.Template -eq 'api' } |
    Select-Object -First 1
if (!$source -or 'pg' -notin $monitors.Template -or 'mysql' -notin $monitors.Template) {
    throw '需要标准 API 和 PostgreSQL、MySQL 两种监控模板的生成制品'
}
$results = (New-Item -ItemType Directory "$Work/monitor-$([IO.Path]::GetRandomFileName())").FullName
Write-Host "RPC 监控验证日志 $results"

function Get-ApplicationJar([string] $Name) {
    if ($Name -notmatch '^[a-z0-9-]+$') { throw "工程名异常 $Name" }
    return (Resolve-Path -LiteralPath "$Work/$Name/target/$Name-1.0.jar").Path
}

# 标准 API 包提供采集端，两个驱动分别从同批监控模板读取。
# 跳过旧版标准包已带的驱动，避免写入类路径上出现多个版本。
$driverPatterns = @{ pg = 'postgresql-*.jar'; mysql = 'mysql-connector-j-*.jar' }
$libs = (New-Item -ItemType Directory "$results/lib").FullName
$jar = [IO.Compression.ZipFile]::OpenRead((Get-ApplicationJar $source.Name))
try {
    foreach ($entry in $jar.Entries | Where-Object FullName -like 'BOOT-INF/lib/*.jar') {
        if ($entry.Name -like $driverPatterns.pg -or $entry.Name -like $driverPatterns.mysql) { continue }
        [IO.Compression.ZipFileExtensions]::ExtractToFile($entry, "$libs/$($entry.Name)")
    }
} finally {
    $jar.Dispose()
}
foreach ($template in $driverPatterns.Keys) {
    $monitor = $monitors | Where-Object Template -eq $template | Select-Object -First 1
    $jar = [IO.Compression.ZipFile]::OpenRead((Get-ApplicationJar $monitor.Name))
    try {
        $pattern = $driverPatterns[$template]
        $drivers = @($jar.Entries | Where-Object FullName -like "BOOT-INF/lib/$pattern")
        if ($drivers.Count -ne 1) { throw "$($monitor.Name) 监控包应包含一个匹配 $pattern 的驱动" }
        [IO.Compression.ZipFileExtensions]::ExtractToFile($drivers[0], "$libs/$($drivers[0].Name)")
    } finally {
        $jar.Dispose()
    }
}
@'
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.rpc.monitor.JdbcRpcMetricStore;
import io.github.lbkones.rpc.monitor.RpcMetricBatch;
import io.github.lbkones.rpc.monitor.RpcMonitorProperties;
import io.github.lbkones.rpc.monitor.RpcObserver;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;

/**
 * 使用实际采集端创建表并写入已结束的调用窗口。仅连接本轮临时数据库，
 * 每次数据库操作由指标存储在事务结束后归还连接。
 */
public class MonitorWriter {

    /**
     * 为独立监控应用准备实例快照、原始窗口与汇总数据。
     *
     * @param args 无需命令行参数，写入连接由测试进程提供
     * @throws SQLException 建表或写入窗口失败
     */
    public static void main(String[] args) throws SQLException {
        var source = OrmFactory.getTempDataSource(System.getenv("WRITER_URL"), null, null);
        var writer = new JdbcRpcMetricStore(source, new RpcMonitorProperties());
        long now = System.currentTimeMillis();
        /*
         * 查询端忽略尚未结束的窗口，取上一个完整的 15 秒窗口。
         */
        long start = Math.floorDiv(now, 15_000) * 15_000 - 15_000;
        var series = new RpcMetricBatch.Series("orders", "provider", RpcObserver.Kind.SERVER);
        var counts = new RpcMetricBatch.Counters(12, 11, 12, 1_000_000, 1, 0, 0, 0, 0, 0, 0);
        var snapshot = new RpcMetricBatch.Instance("orders", "provider", "127.0.0.1", 9080,
                now - 60_000, now, now + 300_000, RpcMetricBatch.InstanceStatus.NORMAL,
                100, 1, 10.125, 5.25, 30.375, 15.5, 40.625, List.of("easy4j"), List.of("1.0.0"));
        writer.write(new RpcMetricBatch("default", "writer", 15_000,
                Map.of(start, Map.of(series, counts)), List.of(snapshot)));
    }
}
'@ | Set-Content -LiteralPath "$results/MonitorWriter.java" -Encoding utf8NoBOM

function Invoke-MonitorJar([string] $Name, [string] $Address) {
    $jar = Get-ApplicationJar $Name
    $log = "$results/$Name.log"
    $secret = [guid]::NewGuid().ToString('N')
    $settings = @{ MONITOR_DB_URL=$Address; CONSOLE_USER='probe'; CONSOLE_PASSWORD=$secret }
    $process = Start-Process "$env:JAVA_HOME/bin/java.exe" -WindowStyle Hidden -PassThru -WorkingDirectory $results `
        -ArgumentList @('-Dfile.encoding=UTF-8','-jar',('"' + $jar + '"'),'--server.address=127.0.0.1','--server.port=0') `
        -Environment $settings -RedirectStandardOutput $log -RedirectStandardError "$results/$Name.err"
    try {
        $url = $null
        for ($i=0; $i -lt 75 -and !$process.HasExited; $i++) {
            Start-Sleep -Seconds 1
            $text = Get-Content $log -Raw
            if ($text -match 'Started AppApplication' -and $text -match 'Tomcat started on port (\d+)') {
                $url = "http://127.0.0.1:$($Matches[1])/e4j/rpc-monitor"
                break
            }
        }
        if (!$url) { throw "独立监控启动失败，见 $log" }
        $token = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes("probe:$secret"))
        $http = @{Headers=@{Authorization="Basic $token"}; TimeoutSec=20}
        $page = "$url/tools/rpc-monitor.html"
        $api = "$url/api/rpc-monitor"
        foreach ($path in $page,"$api/instances","$api/trend") {
            if ((Invoke-WebRequest $path -SkipHttpErrorCheck -TimeoutSec 20).StatusCode -ne 401) {
                throw "$Name 未拒绝匿名访问 $path"
            }
        }
        $html = Invoke-WebRequest $page @http
        if ($html.Content -notmatch '微服务 RPC 监控' -or $html.Content -notmatch 'rpc-monitor-assets/') {
            throw "$Name 未正确加载监控页"
        }
        $nodes = Invoke-RestMethod "$api/instances" @http
        $trend = Invoke-RestMethod "$api/trend?minutes=10&service=orders&instance=provider&kind=SERVER" @http
        if (!$nodes.available -or $nodes.instances.Count -ne 1 -or $nodes.instances[0].serviceName -ne 'orders' -or
                $nodes.instances[0].instanceId -ne 'provider' -or $nodes.instances[0].cpuPercent -ne 10.125 -or
                'orders' -notin $nodes.services) { throw "$Name 无法读取实例或服务汇总，见 $log" }
        if (!$trend.available -or $trend.points.Count -ne 1 -or $trend.points[0].callCount -ne 12 -or
                $trend.points[0].okCount -ne 11 -or $trend.points[0].timeoutCount -ne 1) {
            throw "$Name 查询调用窗口不符，见 $log"
        }
        "$Name Basic=401/200 services=orders instances=1 calls=12 ok=11 timeout=1" |
            Tee-Object -FilePath "$results/verified.log" -Append
    } finally {
        if (!$process.HasExited) { $process.Kill(); $process.WaitForExit() }
        $process.Dispose()
    }
}

foreach ($engine in 'pg','mysql') {
    $pg = $engine -eq 'pg'
    $image = if ($pg) { 'postgres:16' } else { 'mysql:8.4' }
    $dbPort = if ($pg) { 5432 } else { 3306 }
    $dbUser = if ($pg) { 'postgres' } else { 'root' }
    $key = if ($pg) { 'POSTGRES_PASSWORD' } else { 'MYSQL_ROOT_PASSWORD' }
    $flags = if ($pg) { '-e','POSTGRES_DB=monitor' } else { '-e','MYSQL_DATABASE=monitor','-e','MYSQL_ROOT_HOST=%' }
    $command = if ($pg) { 'PGPASSWORD="$POSTGRES_PASSWORD" exec psql -U postgres -d monitor -v ON_ERROR_STOP=1' }
        else { 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot monitor' }
    $name = "easy4j-monitor-$engine-$([guid]::NewGuid().ToString('N'))"
    $admin = [guid]::NewGuid().ToString('N')
    $reader = [guid]::NewGuid().ToString('N')
    $previous = [Environment]::GetEnvironmentVariable($key)
    try {
        [Environment]::SetEnvironmentVariable($key, $admin)
        $id = docker run --rm --pull=never -d --name $name -p "127.0.0.1::$dbPort" -e $key @flags $image
        if ($LASTEXITCODE) { throw "临时数据库启动失败 $image" }
    } finally {
        [Environment]::SetEnvironmentVariable($key, $previous)
    }
    try {
        $port = (docker port $id "$dbPort/tcp").Split(':')[-1]
        for ($i=0; $i -lt 75; $i++) {
            Start-Sleep -Seconds 1
            'SELECT 1;' | docker exec -i $id sh -c "$command -h127.0.0.1" *> $null
            if (!$LASTEXITCODE) { break }
        }
        if ($LASTEXITCODE) { throw "$image 未就绪" }
        $url = if ($pg) { "jdbc:postgresql://127.0.0.1:${port}/monitor?sslmode=disable" }
            else { "jdbc:mysql://127.0.0.1:${port}/monitor?allowPublicKeyRetrieval=true&sslMode=DISABLED" }
        $writer = Start-Process "$env:JAVA_HOME/bin/java.exe" -WindowStyle Hidden -PassThru -WorkingDirectory $results `
            -ArgumentList @('-Dfile.encoding=UTF-8','-cp','lib/*','MonitorWriter.java') `
            -Environment @{ WRITER_URL="$url@${dbUser}:$admin" } `
            -RedirectStandardOutput "$results/$engine-writer.log" -RedirectStandardError "$results/$engine-writer.err"
        try {
            if (!$writer.WaitForExit(75000) -or $writer.ExitCode -ne 0) { throw "监控写入失败，见 $results/$engine-writer.err" }
        } finally {
            if (!$writer.HasExited) { $writer.Kill(); $writer.WaitForExit() }
            $writer.Dispose()
        }
        # 只给查询端两张采集表的 SELECT 权限，避免配置错误时借用管理凭据。
        $grant = if ($pg) {
            "CREATE ROLE rpc_reader LOGIN PASSWORD '$reader'; GRANT SELECT ON rpc_monitor_instance,rpc_monitor_window TO rpc_reader;"
        } else {
            "CREATE USER 'rpc_reader'@'%' IDENTIFIED BY '$reader'; GRANT SELECT ON monitor.rpc_monitor_instance TO 'rpc_reader'@'%'; GRANT SELECT ON monitor.rpc_monitor_window TO 'rpc_reader'@'%';"
        }
        $grant | docker exec -i $id sh -c $command | Out-Null
        if ($LASTEXITCODE) { throw '监控查询账号授权失败' }
        foreach ($project in $monitors | Where-Object Template -eq $engine) {
            Invoke-MonitorJar $project.Name "$url@rpc_reader:$reader"
        }
    } finally {
        docker stop $id | Out-Null
        if ($LASTEXITCODE) { throw "请核对 $name 清理状态" }
        Write-Host "已停止并自动移除 $name"
    }
}
