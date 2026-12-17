#requires -Version 7.4
# 两套独立的本地 Maven 仓库都必须已经安装对应的标准 Starter 和可执行初始化器。
param(
    [Parameter(Mandatory)][string] $BaselineRepository,
    [Parameter(Mandatory)][string] $CandidateRepository,
    [string] $Settings,
    [switch] $Offline
)
$ErrorActionPreference = 'Stop'
if (!$env:JAVA_HOME -or !(Select-String -Path "$env:JAVA_HOME/release" -Pattern '^JAVA_VERSION="17[."]')) {
    throw 'JAVA_HOME 必须指向 JDK 17'
}
$root = (Resolve-Path "$PSScriptRoot/../../..").Path
$work = New-Item -ItemType Directory -Path "$root/target/phase6-rollback-$([IO.Path]::GetRandomFileName())"
$baseline = (Resolve-Path $BaselineRepository).Path
$candidate = (Resolve-Path $CandidateRepository).Path
if ($baseline -eq $candidate) { throw '两代构件同名同版本，不能共用仓库' }
$options = @('-B', '-ntp')
if ($Settings) { $options += '-s', (Resolve-Path $Settings).Path }
if ($Offline) { $options += '-o' }
Write-Host "本轮回退验证目录 $work"

function Invoke-LocalJar([string] $Jar, [string] $Stage, [string[]] $Arguments, [scriptblock] $Verify) {
    $log = "$work/$Stage.log"
    $launch = @('-Dfile.encoding=UTF-8', '-XX:ActiveProcessorCount=3', '-jar', ('"' + $Jar + '"'),
        '--server.address=127.0.0.1', '--server.port=0') + $Arguments
    $process = Start-Process "$env:JAVA_HOME/bin/java.exe" -ArgumentList $launch -WorkingDirectory $work -PassThru `
        -WindowStyle Hidden -RedirectStandardOutput $log -RedirectStandardError "$work/$Stage.err"
    try {
        for ($i=0; $i -lt 100 -and !$process.HasExited; $i++) {
            Start-Sleep -Seconds 1
            $output = Get-Content -LiteralPath $log -Raw
            if ($output -match 'Started (InitializrApplication|AppApplication)' -and
                    $output -match 'Tomcat started on port (\d+)') {
                & $Verify "http://127.0.0.1:$($Matches[1])" $output
                return
            }
        }
        throw "应用启动失败，请检查 $log"
    } finally {
        if (!$process.HasExited) { $process.Kill(); $process.WaitForExit() }
        $process.Dispose()
    }
}

function Build-NotesApplication([string] $Name, [string] $Repo, [string] $Boot) {
    $out = New-Item -ItemType Directory -Path "$work/$Name"
    $group = "$Repo/io/github/lbk-ones"
    $generator = "$group/ej-initializr-spring-boot-starter/2.1.7/ej-initializr-spring-boot-starter-2.1.7-exec.jar"
    if (!(Test-Path $generator)) { throw "缺少初始化器 $generator" }
    # 两次请求使用相同的功能选择与应用坐标，直接编译解压后的原始工程。
    Invoke-LocalJar $generator "$Name-generator" @() {
        param($url)
        $catalog = Invoke-RestMethod "$url/catalog" -TimeoutSec 15
        if ($catalog.boot -ne $Boot -or $catalog.version -ne '2.1.7') { throw "初始化器目录版本异常 $Name" }
        $request = @{
            starter='ej-spring-boot-starter'; template='api'; group='com.example'; artifact='notes'
            version='1.0'; packageName='com.example.notes'; format='yaml'; port=8080
            modules=@(); features=@('crud','docs','noDdl')
        }
        Invoke-WebRequest "$url/generate" -Method Post -ContentType 'application/json' -TimeoutSec 25 `
            -Body ($request | ConvertTo-Json -Compress) -OutFile "$out/notes.zip"
        [IO.Compression.ZipFile]::ExtractToDirectory("$out/notes.zip", $out)
    }
    # 使用空的写仓库。两个传入仓库及开发机已有的第三方依赖均只读，随后逐个验证框架 JAR 的哈希。
    $pom = "$out/notes/pom.xml"
    $project = ([xml](Get-Content -LiteralPath $pom -Raw)).project
    if ($project.parent.version -ne $Boot -or $project.properties.'java.version' -ne '17' -or
            $project.properties.'easy4j.version' -ne '2.1.7') { throw "生成的 POM 版本异常 $Name" }
    & mvn @options -f $pom "-Dmaven.repo.local=$out/cache" "-Dmaven.repo.local.tail=$Repo,$HOME/.m2/repository" `
        package org.apache.maven.plugins:maven-dependency-plugin:3.8.1:tree '-Dscope=runtime' `
        "-DoutputFile=$out/tree.txt" *> "$out/package.log"
    if ($LASTEXITCODE) { throw "生成工程构建失败，请检查 $out/package.log" }
    $jar = "$out/notes/target/notes-1.0.jar"
    $archive = [IO.Compression.ZipFile]::OpenRead($jar)
    try {
        $entry = $archive.GetEntry('BOOT-INF/classes/com/example/notes/AppApplication.class')
        $stream = $entry.Open()
        try {
            $header = [byte[]]::new(8)
            $stream.ReadExactly($header, 0, 8)
            if ($header[6] -ne 0 -or $header[7] -ne 61) { throw "生成应用未使用 Java 17 字节码 $Name" }
        } finally {
            $stream.Dispose()
        }
        $libraries = @($archive.Entries | Where-Object FullName -like 'BOOT-INF/lib/*.jar')
        $libraries.Name | Sort-Object | Set-Content "$out/libraries.txt"
        $bootJar = @($libraries.Name | Where-Object { $_ -match '^spring-boot-[0-9]' })
        if ($bootJar.Count -ne 1 -or $bootJar[0] -ne "spring-boot-$Boot.jar") { throw "Boot 依赖异常 $bootJar" }
        $modules = @($libraries | Where-Object Name -like 'ej-*.jar')
        if ('ej-base-2.1.7.jar' -notin $modules.Name -or 'ej-spring-boot-starter-2.1.7.jar' -notin $modules.Name) {
            throw "生成制品缺少 Starter 或 ej-base"
        }
        foreach ($module in $modules) {
            if ($module.Name -notmatch '^(.+)-2[.]1[.]7[.]jar$') { throw "框架版本异常 $($module.Name)" }
            $expected = (Get-FileHash "$group/$($Matches[1])/2.1.7/$($module.Name)").Hash
            $stream = $module.Open()
            try { $actual = (Get-FileHash -InputStream $stream).Hash } finally { $stream.Dispose() }
            if ($expected -ne $actual) { throw "装入了其他构建的 $($module.Name)" }
            "$actual $($module.Name)" | Add-Content "$out/easy4j.sha256"
        }
    } finally {
        $archive.Dispose()
    }
    Write-Host "$Name Boot $Boot，$($modules.Count) 个 Easy4j 依赖与指定仓库逐个一致"
    return $jar
}

function Invoke-Note([string] $Method, [string] $Url, [hashtable] $Payload) {
    $http = @{ Method=$Method; Uri=$Url; TimeoutSec=20; ContentType='application/json; charset=utf-8' }
    if ($Payload) { $http.Body = $Payload | ConvertTo-Json -Compress }
    $result = Invoke-RestMethod @http
    if ($result.code -ne '0') { throw "示例接口失败 $Method $Url $($result.code)" }
    return $result.data
}

$old = Build-NotesApplication 'baseline' $baseline '3.5.16'
$new = Build-NotesApplication 'candidate' $candidate '4.2.0'
# 排除仅因业务示例、脚本或应用配置变化造成的行为差异。
foreach ($name in 'baseline','candidate') {
    $src = "$work/$name/notes/src"
    Get-ChildItem -LiteralPath $src -File -Recurse | ForEach-Object {
        $checksum = (Get-FileHash -LiteralPath $_.FullName).Hash
        "$checksum $([IO.Path]::GetRelativePath($src, $_.FullName))"
    } | Sort-Object | Set-Content "$work/$name/source.sha256"
}
if ((Get-FileHash "$work/baseline/source.sha256").Hash -ne (Get-FileHash "$work/candidate/source.sha256").Hash) {
    throw '两套示例的源代码或资源不同，请先核对 source.sha256 清单'
}
$hash = (Get-FileHash $old).Hash
if ($hash -eq (Get-FileHash $new).Hash) { throw '新旧制品不应完全相同' }
# 使用同一份 H2 文件验证跨版本写入。关闭延迟写入，进程退出前等待每个请求结束。
$password = [guid]::NewGuid().ToString('N')
$common = @('--easy4j.data-source-url=jdbc:h2:file:./store/notes;WRITE_DELAY=0@sa:',
    '--spring.sql.init.mode=always', '--knife4j.basic.username=probe', "--knife4j.basic.password=$password")
$ids = @{}
foreach ($step in 'before','upgrade','rollback') {
    $jar = if ($step -eq 'upgrade') { $new } else { $old }
    $boot = if ($step -eq 'upgrade') { '4.2.0' } else { '3.5.16' }
    $sha = (Get-FileHash $jar).Hash
    if ($step -eq 'rollback' -and $hash -ne $sha) { throw '旧制品已被修改，拒绝回退' }
    Invoke-LocalJar $jar $step $common {
        param($url, $startup)
        if (!$startup.Contains("(v$boot)") -or $startup -notmatch 'using Java 17[.]') {
            throw "运行版本异常 $step"
        }
        $base = "$url/api/notes"
        $unauth = Invoke-WebRequest "$url/v3/api-docs" -SkipHttpErrorCheck -TimeoutSec 20
        $token = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes("probe:$password"))
        $openapi = Invoke-WebRequest "$url/v3/api-docs" -Headers @{Authorization="Basic $token"} -TimeoutSec 20
        if ($unauth.StatusCode -ne 401 -or $openapi.Content -notmatch '/api/notes') { throw "文档认证异常 $step" }
        $invalid = Invoke-RestMethod $base -Method Post -ContentType 'application/json' -Body '{"content":""}' -TimeoutSec 20
        if ($invalid.code -ne 'A00003') { throw "参数校验异常 $step" }
        switch ($step) {
            'before' {
                $ids.one = (Invoke-Note POST $base @{content='旧版写入'}).id
                if (!$ids.one -or !(Test-Path "$work/store/notes.mv.db")) { throw '旧版未写入隔离文件库' }
            }
            'upgrade' {
                if ((Invoke-Note GET "$base/$($ids.one)").content -ne '旧版写入') { throw '新版读取旧值失败' }
                Invoke-Note PUT "$base/$($ids.one)" @{content='新版更新'}
                $ids.two = (Invoke-Note POST $base @{content='新版新增'}).id
                if (!$ids.two -or $ids.one -eq $ids.two) { throw '新版新增失败' }
            }
            'rollback' {
                if ((Invoke-Note GET "$base/$($ids.one)").content -ne '新版更新' -or
                        (Invoke-Note GET "$base/$($ids.two)").content -ne '新版新增') { throw '回退后读取新版写入失败' }
                foreach ($id in $ids.Values) { Invoke-Note DELETE "$base/$id" }
            }
        }
        $page = Invoke-Note POST "$base/page" @{pageNo=1; pageSize=10}
        $expected = @{before=1; upgrade=2; rollback=0}
        if ($null -eq $page.total -or [int]$page.total -ne $expected[$step]) { throw "分页结果异常 $step" }
        "$step Boot=$boot Java=17 SHA256=$sha rows=$($page.total) validation=A00003 OpenAPI=401/200" |
            Tee-Object -FilePath "$work/verified.log" -Append
    }
}
