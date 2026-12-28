#requires -Version 7.4
# 从已安装的初始化器制品下载工程。每个子项目保留自己的父 POM，聚合 POM 仅用于并行执行。
param(
    [string] $Repository,
    [string] $Settings,
    [switch] $Offline,
    [Alias('WithMinio')][switch] $WithStorage,
    [ValidateSet('yaml','properties','both')][string] $Format = 'both'
)
$ErrorActionPreference = 'Stop'
if (!$env:JAVA_HOME -or !(Select-String -Path "$env:JAVA_HOME/release" -Pattern '^JAVA_VERSION="17[."]')) {
    throw '请使用 JDK 17'
}
$root = (Resolve-Path "$PSScriptRoot/../..").Path
$env:Path = "$env:JAVA_HOME/bin;$env:Path"
$version = ([xml](Get-Content "$root/pom.xml" -Raw)).project.properties.revision
$boot = ([xml](Get-Content "$root/pom.xml" -Raw)).project.properties.'spring-boot.version'
if (!$Repository) { $Repository = "$root/target/phase2-repo" }
$repo = (Resolve-Path $Repository).Path
$group = "$repo/io/github/lbk-ones"
$tool = "ej-initializr-spring-boot-starter"
$starterIds = ([xml](Get-Content "$root/ej-starter/pom.xml" -Raw)).project.modules.module
$work = (New-Item -ItemType Directory "$root/target/phase6-$([IO.Path]::GetRandomFileName())").FullName
Write-Host "本轮工程目录 $work"
$jar = (Resolve-Path "$group/$tool/$version/$tool-$version-exec.jar").Path
$log = "$work/generator.log"
$server = Start-Process "$env:JAVA_HOME/bin/java.exe" -WindowStyle Hidden -PassThru -WorkingDirectory $work `
    -ArgumentList @('-Dfile.encoding=UTF-8','-jar',('"' + $jar + '"'),'--server.address=127.0.0.1','--server.port=0') `
    -RedirectStandardOutput $log -RedirectStandardError "$work/generator.err"
try {
    for ($i=0; $i -lt 60 -and !$server.HasExited; $i++) {
        Start-Sleep -Seconds 1
        if ((Get-Content $log -Raw) -match 'Tomcat started on port (\d+)') {
            $base = "http://127.0.0.1:$($Matches[1])"
            break
        }
    }
    if (!$base) { throw "初始化器启动失败，见 $log" }
    $catalog = Invoke-RestMethod "$base/catalog" -TimeoutSec 15
    $ids = $catalog.starters.psobject.Properties.Name
    if ($catalog.boot -ne $boot -or $catalog.version -ne $version -or
            (Compare-Object $starterIds (@($ids) + $tool))) {
        throw '生成目录与构建版本或 Starter 列表不一致'
    }
    $applications = foreach ($id in $ids) {
        $templates = $catalog.starters.$id.templates
        # 每种支持对象存储的 Starter 只加一个样本，保留全套默认工程供对照。
        $storagePending = $WithStorage -and 'ej-storage' -in $catalog.starters.$id.modules
        foreach ($template in $templates.psobject.Properties.Name) {
            foreach ($kind in @('yaml','properties')) {
                if ($Format -ne 'both' -and $kind -ne $Format) { continue }
                $name = $id.Replace('-spring-boot-starter','').Replace('-starter','') + "-$template-$kind"
                [pscustomobject]@{Name=$name; Starter=$id; Template=$template; Format=$kind}
                if ($storagePending) {
                    [pscustomobject]@{Name="$name-storage"; Starter=$id; Template=$template; Format=$kind}
                    $storagePending = $false
                }
            }
        }
    }
    foreach ($app in $applications) {
        $selected = $catalog.starters.($app.Starter).templates.($app.Template).selected
        $request = @{starter=$app.Starter; template=$app.Template; artifact=$app.Name; group='org.example'; version='1.0'
            packageName='org.example.demo'; format=$app.Format; port=8080; modules=@(); features=$selected}
        if ($app.Name -like '*-storage') {
            $request.modules = @('ej-storage')
            if ('sauthAdmin' -in $catalog.starters.($app.Starter).features) {
                $request.features = @($selected | Where-Object { $_ -ne 'noDdl' }) + @('sauthAdmin')
            }
        }
        $zip = "$work/$($app.Name).zip"
        Invoke-WebRequest "$base/generate" -Method Post -Body ($request | ConvertTo-Json -Compress) `
            -ContentType 'application/json' -OutFile $zip -TimeoutSec 30
        [IO.Compression.ZipFile]::ExtractToDirectory($zip,$work)
    }
} finally {
    if (!$server.HasExited) { $server.Kill(); $server.WaitForExit() }
    $server.Dispose()
}
$applications | Export-Csv "$work/projects.csv"
$modules = ($applications.Name | ForEach-Object {"<module>$_</module>"}) -join "`n"
@"
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <modelVersion>4.0.0</modelVersion>
  <groupId>org.example</groupId><artifactId>samples</artifactId><version>1.0</version>
  <packaging>pom</packaging>
  <modules>$modules</modules>
</project>
"@ | Set-Content "$work/pom.xml"
$options = @('-B','-ntp','-fae','-T','3','-f',"$work/pom.xml",
    "-Dmaven.repo.local=$repo","-Dmaven.repo.local.tail=$HOME/.m2/repository")
if ($Settings) { $options += '-s',(Resolve-Path $Settings).Path }
if ($Offline) { $options += '-o' }
& mvn @options package *> "$work/build.log"
if ($LASTEXITCODE) { throw "生成工程构建失败，见 $work/build.log" }
Write-Host "$($applications.Count) 个生成工程打包成功"

# 核实安装后的普通 Starter 可用于依赖，独立工具才额外提供可执行包。
$starters = foreach ($id in $starterIds) {
    $file = "$group/$id/$version/$id-$version"
    $model = ([xml](Get-Content "$file.pom" -Raw)).project
    if ($model.parent.artifactId -ne 'ej-starter' -or $model.parent.version -ne $version -or
            $model.groupId -ne 'io.github.lbk-ones' -or $model.artifactId -ne $id -or $model.version -ne $version) {
        throw "安装 POM 坐标异常 $id"
    }
    $archive = [IO.Compression.ZipFile]::OpenRead("$file.jar")
    try {
        if ($archive.Entries.FullName -like 'BOOT-INF/*') { throw "普通 Starter 被重打包 $id" }
    } finally { $archive.Dispose() }
    [pscustomobject]@{Starter=$id; Version=$version; Sha256=(Get-FileHash "$file.jar").Hash}
}
$starters | Export-Csv "$work/starters.csv"

function Test-Archive([string]$Path, [string]$Name, [string]$Starter) {
    $archive = [IO.Compression.ZipFile]::OpenRead($Path)
    try {
        $libraries = @($archive.Entries | Where-Object FullName -like 'BOOT-INF/lib/*.jar')
        $names = $libraries.Name
        if ("spring-boot-$boot.jar" -notin $names -or 'spring-core-7.1.0.jar' -notin $names -or
                $names -match '^(spring-boot-.*-3\.\d|spring-boot-3\.|spring-core-6\.|javax.servlet|knife4j-aggregation-spring-boot|lombok-|junit-|mockito-|mapstruct-processor-)') {
            throw "$Name 运行时依赖不符合 Boot 4.2 基线"
        }
        # Jackson 3 仍使用 2.x 的 annotations。SDK 也可能自带 2.x，核对框架选用的映射器和适配层。
        if (!($names -match '^jackson-databind-3\.') -or !($names -match '^jackson-dataformat-xml-3\.')) {
            throw "$Name 缺少 Jackson 3 JSON 或 XML 依赖"
        }
        $storage = $Name -like '*-storage'
        if ($storage) {
            # Dubbo BOM 曾将 Snappy 标为可选，SCA 能启动却不能创建 MinIO 客户端。
            foreach ($library in 'ej-storage','minio','snappy-java','okhttp') {
                if (!($names -like "$library-*.jar")) { throw "$Name 缺少存储依赖 $library" }
            }
        } elseif ($names -match '^(ej-storage|minio)-\d') {
            throw "$Name 意外引入对象存储"
        }
        if (($names -match '^jackson-databind-2\.') -and !$storage -and !($names -match '^nacos-client-')) {
            throw "$Name 未引入 Nacos 或 MinIO 却携带 Jackson 2 Databind"
        }
        $legacy = $names -match '^(spring-boot-starter-web-\d|spring-boot-jackson2-|jackson-dataformat-xml-2\.|hibernate-community-dialects-)'
        if ($legacy) { throw "$Name 包含已移除的默认依赖 $legacy" }
        if ($names -like 'druid-spring-boot*' -and ('druid-1.2.28.jar' -notin $names -or
                'druid-spring-boot-4-starter-1.2.28.jar' -notin $names)) { throw "$Name Druid 版本不一致" }
        if ($Starter -like 'sca-*' -and 'spring-cloud-commons-5.1.0.jar' -notin $names) { throw "$Name Cloud 版本异常" }
        # 在实际归档检查精简规则，防止新增模块从另一条路径重新带回已排除的依赖。
        $unexpected = $names -match '^(easyexcel-|poi-|ojdbc8-|mssql-jdbc-|jcc-|spring-boot-configuration-processor-)'
        if ($unexpected) { throw "$Name 意外引入 $($unexpected -join ', ')" }
        $mysql = $Name -like 'ej-rpc-monitor-mysql-*'
        if ($mysql -ne [bool]($names -like 'mysql-connector-j-*')) { throw "$Name 的 MySQL 驱动与模板不符" }
        $postgresql = $Name -like 'ej-rpc-monitor-pg-*'
        if ($postgresql -ne [bool]($names -like 'postgresql-*.jar')) { throw "$Name 的 PostgreSQL 驱动与模板不符" }
        $jdbc = $Starter -in 'ej-spring-boot-starter','jpa-spring-boot-starter','dubbo3-spring-boot-starter','sca-spring-boot-starter'
        if (($jdbc -and $storage) -ne [bool]($names -like 'ej-sauth-admin-*')) { throw "$Name 身份管理模块选择与模板不符" }
        if ($jdbc -ne [bool]($names -like 'h2-*')) { throw "$Name 的 H2 驱动与模板不符" }
        if ($Starter -eq 'sca-gateway-spring-boot-starter') {
            if ($names -match '^(spring-webmvc-|springdoc-openapi-starter-webmvc-|knife4j-openapi3-ui-)') {
                throw "$Name 在 WebFlux 网关引入了 MVC 文档组件"
            }
        } elseif ($names -match '^netty-codec-(native-quic|classes-quic|http3)-') {
            throw "$Name 非网关模板不应携带 QUIC"
        }
        if ("ej-rpc-$version.jar" -in $names) {
            foreach ($arch in 'linux-x86_64','linux-aarch_64','linux-riscv64') {
                if (!($names -like "netty-transport-native-epoll-*-$arch.jar")) { throw "$Name 缺少 $arch epoll" }
            }
        }
        if ($Starter -eq 'ej-spring-nd-boot-starter' -and $names -match '^(spring-jdbc-|h2-|ej-datasource-)') {
            throw "$Name 意外引入数据源"
        }
        if ($Starter -eq 'ej-rpc-monitor-spring-boot-starter' -and "ej-rpc-$version.jar" -in $names) {
            throw "$Name 查询应用引入采集端"
        }
        if ($Starter -ne $tool) {
            $entry = $archive.GetEntry('BOOT-INF/classes/org/example/demo/AppApplication.class')
            $stream = $entry.Open()
            try {
                $bytes = [byte[]]::new(8)
                $stream.ReadExactly($bytes,0,8)
                if ([Convert]::ToHexString($bytes) -ne 'CAFEBABE0000003D') { throw "$Name 入口不是 Java 17 字节码" }
            } finally { $stream.Dispose() }
            $actual = @($starterIds | Where-Object { "$_-$version.jar" -in $names })
            if ($actual.Count -ne 1 -or $actual[0] -ne $Starter) { throw "$Name 应用 Starter 异常 $actual" }
        }
        # 逐个比对安装仓库的构件哈希，避免混入同名但来源不同的 JAR。
        $modules = @($libraries | Where-Object { $_.Name -like 'ej-*' -or $_.Name -eq "$Starter-$version.jar" })
        if (!$modules.Count) { throw "$Name 缺少框架模块" }
        foreach ($module in $modules) {
            $suffix = "-$version.jar"
            if (!$module.Name.EndsWith($suffix)) { throw "模块版本异常 $($module.Name)" }
            $artifact = $module.Name.Substring(0,$module.Name.Length-$suffix.Length)
            $expected = (Get-FileHash "$group/$artifact/$version/$($module.Name)").Hash
            $stream = $module.Open()
            try { $actual = (Get-FileHash -InputStream $stream).Hash } finally { $stream.Dispose() }
            if ($actual -ne $expected) { throw "$Name 模块与隔离仓库内容不符 $artifact" }
        }
        [pscustomobject]@{Name=$Name; Starter=$Starter; Boot=$boot; Libraries=$names.Count; Matched=$modules.Count;
            Bytes=(Get-Item -LiteralPath $Path).Length; SHA256=(Get-FileHash $Path).Hash}
    } finally { $archive.Dispose() }
}

$artifacts = @(Test-Archive $jar $tool $tool)
foreach ($application in $applications) {
    $name = $application.Name
    $project = ([xml](Get-Content "$work/$name/pom.xml" -Raw)).project
    if ($project.parent.version -ne $boot -or $project.properties.'java.version' -ne '17' -or
            $project.properties.'easy4j.version' -ne $version) { throw "$name 父 POM 或版本不一致" }
    foreach ($guide in '.agents/skills/easy4j/SKILL.md','.agents/skills/easy4j/references/boot4.md') {
        if ((Get-FileHash "$root/$guide").Hash -ne (Get-FileHash "$work/$name/$guide").Hash) {
            throw "$name 生成包文档不同步 $guide"
        }
    }
    $artifacts += Test-Archive "$work/$name/target/$name-1.0.jar" $name $application.Starter
}
$artifacts | Export-Csv "$work/artifacts.csv"
Write-Host "$($starters.Count) 个 Starter 和 $($artifacts.Count) 个可执行包核对成功"
