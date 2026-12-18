#requires -Version 7.4
# 启动 phase6.ps1 生成的工程。仅使用本机临时 Nacos、进程内 H2 和随机端口，监控库另见 monitor.ps1。
param(
    [Parameter(Mandatory)][string] $Work,
    [ValidateRange(1024,64535)][int] $NacosPort = 28718
)
$ErrorActionPreference = 'Stop'
if (!$env:JAVA_HOME -or !(Select-String -Path "$env:JAVA_HOME/release" -Pattern '^JAVA_VERSION="17[."]')) {
    throw '请使用 JDK 17'
}
$work = (Resolve-Path $Work).Path
$apps = @(Import-Csv "$work/projects.csv" | Where-Object Starter -ne 'ej-rpc-monitor-spring-boot-starter')
$logs = (New-Item -ItemType Directory "$work/start-$([IO.Path]::GetRandomFileName())").FullName
Write-Host "启动日志 $logs"
$running = @{}
$password = [guid]::NewGuid().ToString('N')
$token = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes("docs:$password"))
$headers = @{Authorization="Basic $token"}
$settings = @{
    NACOS_ADDR="127.0.0.1:$NacosPort"
    KNIFE4J_BASIC_USERNAME='docs'
    KNIFE4J_BASIC_PASSWORD=$password
    NACOS_GROUP='DEFAULT_GROUP'
    CONSOLE_USER='probe'
    CONSOLE_PASSWORD=[guid]::NewGuid().ToString('N')
    SAUTH_JWT_SECRET=[Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(48))
}

function Start-Sample([string]$Name, [string[]]$Options = @()) {
    $project = $Name -replace '-users$',''
    $command = @('-Dfile.encoding=UTF-8','-XX:ActiveProcessorCount=3','-Xmx512m','-jar',"target/$project-1.0.jar",
        '--server.address=127.0.0.1','--server.port=0','--spring.cloud.nacos.discovery.ip=127.0.0.1') + $Options
    $environment = $settings.Clone()
    if ($Name -like 'knife4j-*') {
        $routes = @{}
        foreach ($index in 0,1) {
            $prefix = "knife4j.nacos.routes[$index].route-auth"
            $routes["$prefix.enable"] = $true
            $routes["$prefix.username"] = 'docs'
            $routes["$prefix.password"] = $password
        }
        $environment.SPRING_APPLICATION_JSON = $routes | ConvertTo-Json -Compress
    }
    $running[$Name] = Start-Process "$env:JAVA_HOME/bin/java.exe" -WindowStyle Hidden -PassThru -WorkingDirectory "$work/$project" `
        -ArgumentList $command -Environment $environment -RedirectStandardOutput "$logs/$Name.log" -RedirectStandardError "$logs/$Name.err"
}

function Stop-Sample([string]$Name) {
    $server = $running[$Name]
    if (!$server) { return }
    if (!$server.HasExited) { $server.Kill(); $server.WaitForExit() }
    $server.Dispose()
    $running.Remove($Name)
}

function Wait-Sample([string]$Name) {
    for ($i=0; $i -lt 90 -and !$running[$Name].HasExited; $i++) {
        $log = Get-Content "$logs/$Name.log" -Raw
        if ($log -match 'Started AppApplication' -and $log -match '(?:Tomcat|Netty) started on port (\d+)') {
            return "http://127.0.0.1:$($Matches[1])"
        }
        Start-Sleep -Seconds 1
    }
    throw "启动失败 $Name，见 $logs/$Name.log"
}

function New-SampleLogin([string] $Base) {
    $password=[guid]::NewGuid().ToString('N')
    $basic=[Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes("probe:$($settings.CONSOLE_PASSWORD)"))
    $admin=@{Authorization="Basic $basic"; 'X-Sauth-Admin'='1'}
    foreach ($body in @(
        @{action='createTenant';tenantId=1001;displayName='本地验证'}
        @{action='createUser';tenantId=1001;username='tester';displayName='示例成员';password=$password}
    )) {
        $null=Invoke-RestMethod "$Base/e4j/console/api/sauth" -Method Post -Headers $admin -ContentType 'application/json' `
            -Body ($body | ConvertTo-Json -Compress) -TimeoutSec 15
    }
    $account=@{tenantId=1001;username='tester';password=$password}
    $login=Invoke-RestMethod "$Base/sauth/login" -Method Post -ContentType 'application/json' `
        -Body ($account | ConvertTo-Json -Compress) -TimeoutSec 15
    if (!$login.data.token) { throw "生成工程租户登录失败 $Base" }
    return @{'X-Access-Token'=$login.data.token}
}

function Test-Notes([string]$Base, [hashtable]$Auth = @{}) {
    $response = Invoke-RestMethod "$Base/api/notes/page" -Method Post -Headers $Auth -ContentType 'application/json' `
        -Body '{"pageNo":1,"pageSize":10}' -TimeoutSec 20
    if ($null -eq $response.data -or $response.code -ne 0) { throw "笔记分页失败 $Base" }
}

function Test-Docs([string]$Uri) {
    for ($i=0; $i -lt 12; $i++) {
        $doc = Invoke-RestMethod $Uri -Headers $headers -StatusCodeVariable status -SkipHttpErrorCheck -TimeoutSec 20
        if ($doc.openapi -like '3.*') { return }
        Start-Sleep -Seconds 1
    }
    throw "未读到 OpenAPI 文档 $Uri HTTP $status"
}

function Confirm-Sample([string]$Name, [string]$Result) {
    "$Name $Result" | Tee-Object -FilePath "$logs/results.txt" -Append
}

$container="easy4j-p6-start-"+[guid]::NewGuid().ToString('N').Substring(0,8)
# 容器只需在创建时读取临时凭据，避免覆盖运行脚本的终端或透传给生成应用。
$previous = @{}
foreach ($key in 'NACOS_AUTH_TOKEN','NACOS_AUTH_IDENTITY_KEY','NACOS_AUTH_IDENTITY_VALUE') {
    $previous[$key] = [Environment]::GetEnvironmentVariable($key)
}
try {
    $env:NACOS_AUTH_TOKEN=[Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(50))
    $env:NACOS_AUTH_IDENTITY_KEY='standalone'
    $env:NACOS_AUTH_IDENTITY_VALUE=[guid]::NewGuid().ToString('N')
    $id=docker run --pull=never --rm --name $container -d -p "127.0.0.1:${NacosPort}:8848" -p "127.0.0.1:$($NacosPort+1000):9848" `
        -e MODE=standalone -e NACOS_AUTH_ENABLE=false -e NACOS_AUTH_TOKEN -e NACOS_AUTH_IDENTITY_KEY -e NACOS_AUTH_IDENTITY_VALUE `
        -e JVM_XMS=256m -e JVM_XMX=512m nacos/nacos-server:v3.2.2
    if ($LASTEXITCODE) { throw '启动临时 Nacos 失败' }
} finally {
    foreach ($key in $previous.Keys) { [Environment]::SetEnvironmentVariable($key, $previous[$key]) }
}
try {
    $url="http://127.0.0.1:$NacosPort/nacos/v3"
    for ($i=0;$i -lt 70;$i++){
        Start-Sleep -Seconds 1
        try { if ((Invoke-WebRequest "$url/admin/core/state" -SkipHttpErrorCheck -TimeoutSec 3).StatusCode -eq 200){ break } } catch {}
    }
    if ($i -eq 70) { throw 'Nacos 未就绪' }
    $secret=[guid]::NewGuid().ToString('N')
    $null=Invoke-RestMethod -Method Post -Uri "$url/auth/user/admin" -Body @{password=$secret} -TimeoutSec 10
    $user=Invoke-RestMethod -Method Post -Uri "$url/auth/user/login" -Body @{username='nacos';password=$secret} -TimeoutSec 10
    if (!$user.accessToken) { throw 'Nacos 登录失败' }
    foreach ($kind in ($apps.Format | Sort-Object -Unique)) {
        $registry="sca-registry-$kind"
        $discovery="sca-gateway-discovery-$kind"
        $single="knife4j-nacos-aggregation-single-$kind"
        $multiple="knife4j-nacos-aggregation-group-$kind"
        $dubbo="dubbo3-provider-$kind"
        foreach ($key in 'orders','users',$single,$registry,$discovery,$dubbo) {
            $service=if ($key -eq 'users') {'users'} else {'orders'}
            $body=if ($key -in 'orders','users',$single) {
                "easy4j:`n  knife4j-nacos-routers:`n    - path: '${service}?displayName::${service}'"
            } else { "phase6:`n  marker: $key" }
            $config=@{accessToken=$user.accessToken;groupName='DEFAULT_GROUP';namespaceId='public';content=$body;dataId="$key.yaml";type='yaml'}
            $stored=Invoke-RestMethod -Method Post -Uri "$url/admin/cs/config" -Body $config -TimeoutSec 10
            if ($stored.code -ne 0) { throw "写入测试配置失败 $key" }
        }

        # 两个服务均从此次生成的注册发现应用启动，注册成功后再运行聚合与动态路由。
        $backend="ej-api-$kind"
        $proxy="sca-gateway-proxy-$kind"
        Start-Sample $backend
        Start-Sample $registry @('--easy4j.server-name=orders')
        $api=Wait-Sample $backend
        Test-Notes $api
        Confirm-Sample $backend 'notes'
        $settings.UPSTREAM=$api
        Start-Sample $proxy
        $reg=Wait-Sample $registry
        $anonymous=Invoke-WebRequest "$reg/v3/api-docs" -SkipHttpErrorCheck -TimeoutSec 10
        if ($anonymous.StatusCode -ne 401) { throw '下游文档应要求认证' }
        Test-Docs "$reg/v3/api-docs"
        Test-Notes (Wait-Sample $proxy)
        Confirm-Sample $proxy 'proxy'
        Stop-Sample $proxy
        Stop-Sample $backend
        Start-Sample "$registry-users" @('--easy4j.server-name=users')
        $second=Wait-Sample "$registry-users"
        Test-Docs "$second/v3/api-docs"
        Confirm-Sample $registry 'OpenAPI'
        foreach ($name in $single,$multiple,$discovery) { Start-Sample $name }
        foreach ($name in $single,$multiple) {
            $base=Wait-Sample $name
            $null=Invoke-WebRequest "$base/doc.html" -TimeoutSec 15
            $routes=Invoke-RestMethod "$base/swagger-resources" -TimeoutSec 15
            $swagger=Invoke-RestMethod "$base/v3/api-docs/swagger-config" -TimeoutSec 15
            $expected=if ($name -eq $single) { @('orders') } else { @('orders','users') }
            if ((Compare-Object @($expected) @($routes.name)) -or (Compare-Object @($expected) @($swagger.urls.name))) {
                throw "文档列表异常 $name"
            }
            foreach ($route in $routes) { Test-Docs "$base$($route.location)" }
            $bad=Invoke-WebRequest "$base/swagger-instance?group=bad" -SkipHttpErrorCheck -TimeoutSec 10
            if ($bad.StatusCode -ne 404) { throw '非法路由未拒绝' }
            Confirm-Sample $name "docs $($routes.name -join ',')"
            Stop-Sample $name
        }
        $gw=Wait-Sample $discovery
        Test-Docs "$gw/orders/v3/api-docs"
        Confirm-Sample $discovery 'discovery'
        Stop-Sample $discovery
        Stop-Sample $registry
        Stop-Sample "$registry-users"

        $remaining=@($apps | Where-Object { $_.Format -eq $kind -and $_.Name -notin $backend,$proxy,$registry,$single,$multiple,$discovery })
        for ($index=0; $index -lt $remaining.Count; $index+=3) {
            $batch=$remaining | Select-Object -Skip $index -First 3
            # Dubbo 的 -1 会先探测 20880。多个 JVM 并发探测时可能选中同一端口，逐个启动并释放这些示例。
            foreach ($sample in $batch) {
                if ($sample.Starter -ne 'dubbo3-spring-boot-starter') { Start-Sample $sample.Name }
            }
            foreach ($sample in $batch) {
                $name=$sample.Name
                if ($sample.Starter -eq 'dubbo3-spring-boot-starter') { Start-Sample $name }
                $base=Wait-Sample $name
                $auth=@{}
                if ($name -like '*-storage') {
                    if (!(Test-Path "$work/$name/.easy4j-storage" -PathType Container)) { throw "未创建存储目录 $name" }
                    if ($sample.Starter -ne 'ej-spring-nd-boot-starter') {
                        $login=Invoke-WebRequest "$base/oauth2/login" -TimeoutSec 10
                        if ($login.Content -notmatch '<form') { throw "登录页不可用 $name" }
                        $auth=New-SampleLogin $base
                    }
                }
                if (Test-Path "$work/$name/requests.http") {
                    Test-Notes $base $auth
                    Confirm-Sample $name 'notes'
                } else {
                    Test-Docs "$base/v3/api-docs"
                    if ($sample.Template -eq 'migration' -and !(Select-String -Path "$logs/$name.log" -Pattern 'Successfully applied 1 migration' -Quiet)) {
                        throw "迁移未生效 $name"
                    }
                    if ($sample.Template -eq 'dev') {
                        $path="$base/e4j/console/index.html"
                        $guest=Invoke-WebRequest $path -SkipHttpErrorCheck -TimeoutSec 10
                        $basic=[Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes("probe:$($settings.CONSOLE_PASSWORD)"))
                        $null=Invoke-WebRequest $path -Headers @{Authorization="Basic $basic"} -TimeoutSec 10
                        if ($guest.StatusCode -ne 401) { throw "控制台匿名访问异常 $name" }
                    }
                    Confirm-Sample $name 'OpenAPI'
                }
                Stop-Sample $name
            }
        }
    }
    $started=Get-Content "$logs/results.txt" | ForEach-Object { $_.Split(' ')[0] }
    if (Compare-Object $apps.Name $started) { throw '模板与启动结果不一致' }
} finally {
    foreach ($name in @($running.Keys)) { Stop-Sample $name }
    docker stop $id | Out-Null
}
