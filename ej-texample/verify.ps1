#requires -Version 7.4
# 在单独构建 ej-texample 后运行。只用回环地址、内存库和进程级密码，关闭外部中间件。
$ErrorActionPreference = 'Stop'
if (!$env:JAVA_HOME -or !(Select-String -Path "$env:JAVA_HOME/release" -Pattern '^JAVA_VERSION="17[."]')) {
    throw '请使用 JDK 17'
}
$root = ([xml](Get-Content "$PSScriptRoot/../pom.xml" -Raw)).project.properties
$version = $root.revision
$boot = $root.'spring-boot.version'
$work = (New-Item -ItemType Directory "$PSScriptRoot/target/verification-$([IO.Path]::GetRandomFileName())").FullName
Write-Host "示例日志目录 $work"
$sca = 'ej-example-sca/template-service'
$scaVersion = ([xml](Get-Content "$PSScriptRoot/$sca/pom.xml" -Raw)).project.version
$examples = @(
    @('api',     "$sca/template-api",     ''),
    @('monitor', "$sca/template-monitor", '/easy4j/login'),
    @('ltl',     'ej-ltl-example',        ''),
    @('auth',    "$sca/template-auth",    '/auth-apply/isOnline'),
    @('account', "$sca/template-account", '/account-apply/list'),
    @('order',   "$sca/template-order",   '/advice-order/list'),
    @('storage', "$sca/template-storage", '/advice-storage/list'),
    @('gateway', "$sca/template-gateway", '/api/order/advice-order/list'),
    @('console', 'ej-console-example',    '/e4j/console/index.html'),
    @('rpc',     'ej-rpc-example/ej-rpc-example-main', '/e4j/console/index.html')
)

foreach ($example in $examples) {
    $name,$module,$path = $example
    # 监控示例曾单独按 Boot 版本命名，不能将旧 target 中的制品当成本轮验证对象。
    $artifact = Split-Path $module -Leaf
    if ($module.StartsWith("$sca/")) { $artifact += "-$scaVersion" }
    if ($name -eq 'rpc') { $artifact += "-$version" }
    $jar = (Resolve-Path "$PSScriptRoot/$module/target/$artifact.jar").Path
    $zip = [IO.Compression.ZipFile]::OpenRead($jar)
    try {
        $libs = $zip.Entries.Where({$_.FullName.StartsWith('BOOT-INF/lib/')}).Name
        if ($name -eq 'api') {
            if ($libs -or !($zip.Entries.Name -like '*.class')) { throw 'template-api 应为普通接口库' }
            Write-Host 'api OK'
            continue
        }
        if ("spring-boot-$boot.jar" -notin $libs -or ($libs -match '^(spring-boot-3\.|spring-core-6\.)') -or
                !($libs -like "ej-*-$version.jar") -or (($libs -like 'ej-*') -notlike "*-$version.jar")) {
            throw "$name 的 Boot 或 Easy4j 运行依赖与根 POM 不一致"
        }
    } finally {
        $zip.Dispose()
    }

    $log = "$work/$name.log"
    $secret = [guid]::NewGuid().ToString('N')
    $envs = @{SPRING_SECURITY_USER_PASSWORD=$secret; EASY4J_CONSOLE_PASSWORD=$secret; EASY4J_CONSOLE_USERNAME='user'}
    $opts = @('-Dfile.encoding=UTF-8','-XX:ActiveProcessorCount=3','-Dnacos.logging.default.config.enabled=false',
        '-jar',('"' + $jar + '"'),'--server.address=127.0.0.1','--server.port=0','--easy4j.server-port=0',
        '--spring.boot.admin.client.enabled=false','--easy4j.nacos-config-enable=false','--easy4j.nacos-discovery-enable=false',
        '--easy4j.nacos-url=127.0.0.1:1','--easy4j.seata-enable=false','--seata.enabled=false',
        '--spring.cloud.sentinel.enabled=false','--easy4j.redis-enable=false','--easy4j.rpc.server.bind-address=127.0.0.1')
    if ($name -in 'order','account','storage','auth') {
        $opts += '--easy4j.h2-enable=true',"--easy4j.h2-url=jdbc:h2:mem:demo_$name;DB_CLOSE_DELAY=-1@sa:"
        if ($name -eq 'auth') {
            $opts += '--easy4j.sauth.enabled=true','--easy4j.sauth.server=true','--easy4j.sauth.register-to-nacos=false',
                '--easy4j.druid-enable=false'
        } else {
            $opts += '--easy4j.flyway-enable=true'
        }
    }
    if ($name -eq 'gateway') {
        Copy-Item "$PSScriptRoot/$sca/config/config/gateway-common.yaml" -Destination $work
        $opts += '--spring.config.additional-location=file:./gateway-common.yaml'
    }
    if ($name -eq 'console') { $opts += '--spring.profiles.active=sauth-demo' }
    if ($name -eq 'rpc') {
        $socket = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback,0)
        $socket.Start()
        try { $opts += "--easy4j.rpc.server.port=$($socket.LocalEndpoint.Port)" } finally { $socket.Stop() }
    }
    $process = Start-Process "$env:JAVA_HOME/bin/java.exe" -ArgumentList $opts -WorkingDirectory $work `
        -WindowStyle Hidden -PassThru -RedirectStandardError "$work/$name.err" -RedirectStandardOutput $log -Environment $envs
    try {
        if ($name -eq 'ltl') {
            if (!$process.WaitForExit(60000) -or $process.ExitCode -ne 0 -or
                    !(Select-String -Path $log -SimpleMatch '订单消息已投递' -Quiet)) { throw "消息验证失败，见 $log" }
            Write-Host 'ltl OK'
            continue
        }

        $base = $null
        for ($i=0; $i -lt 75 -and !$process.HasExited; $i++) {
            Start-Sleep -Seconds 1
            $text = Get-Content $log -Raw
            if ($text -match 'Started \w+ in [0-9.]+' -and $text -match '(?:Tomcat|Netty) started on port (\d+)') {
                $base = "http://127.0.0.1:$($Matches[1])"
                break
            }
        }
        if (!$base) { throw "$name 启动失败，见 $log" }
        $res = Invoke-WebRequest "$base$path" -SkipHttpErrorCheck -TimeoutSec 15
        if ($name -in 'console','rpc') {
            if ($res.StatusCode -ne 401) { throw "$name 未拒绝匿名访问" }
            $basic = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes("user:$secret"))
            $headers = @{Authorization="Basic $basic"}
            $res = Invoke-WebRequest "$base$path" -Headers $headers -TimeoutSec 15
            if ($name -eq 'rpc') {
                # 监控窗口默认 15 秒，等待首个实际产生调用的窗口落库。
                for ($i=0; $i -lt 20; $i++) {
                    Start-Sleep -Seconds 2
                    $trend = Invoke-RestMethod "$base/e4j/console/api/rpc-monitor/trend" -Headers $headers -TimeoutSec 15
                    if ($trend.available -and ($trend.points | Where-Object { [long]$_.okCount -gt 0 })) { break }
                }
                if ($i -eq 20) { throw "未读到 RPC 调用，见 $log" }
            }
        } elseif ($name -eq 'monitor') {
            $private = Invoke-WebRequest "$base/easy4j/instances" -TimeoutSec 15
            if ($private.BaseResponse.RequestMessage.RequestUri.AbsolutePath -ne '/easy4j/login') {
                throw '匿名访问实例列表应跳转登录页'
            }
        } else {
            $dto = $res.Content | ConvertFrom-Json
            $expected = switch ($name) { 'auth' {'A00029'} 'gateway' {'A00061'} default {'0'} }
            if ([string]$dto.code -ne $expected) { throw "$name 响应码错误，见 $log" }
            # 未注册上游节点时，已加载的订单路由应报服务不可用，不能误判为路径不存在。
            if ($name -eq 'gateway' -and $dto.message -ne '503 SERVICE_UNAVAILABLE') { throw '网关未匹配订单路由' }
            if (($name -eq 'account' -and $dto.data.Count -ne 2) -or ($name -eq 'storage' -and $dto.data.Count -ne 4)) {
                throw "$name 演示数据条数不符"
            }
        }
        if ($res.StatusCode -ne 200) { throw "$name 响应状态错误，见 $log" }
        Write-Host "$name OK"
    } finally {
        if (!$process.HasExited) { $process.Kill(); $process.WaitForExit() }
        $process.Dispose()
    }
}
