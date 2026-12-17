param(
    [ValidateSet("gateway", "service")]
    [string]$Profile = "gateway",
    [ValidateSet("default", "disabled", "type", "file", "absent")]
    [string]$Seata = "default",
    [ValidatePattern('^\d+\.\d+\.\d+$')]
    [string]$SeataVersion,
    [switch]$Boot3,
    [string]$Settings = "$PSScriptRoot/settings.xml",
    [switch]$CheckNacosImport,
    [switch]$Offline
)

$ErrorActionPreference = "Stop"
if (!$env:JAVA_HOME -or !(Select-String -Path "$env:JAVA_HOME/release" -Pattern '^JAVA_VERSION="17[."]')) {
    throw "JAVA_HOME 必须指向 JDK 17"
}
if ($Profile -ne "service" -and ($SeataVersion -or $Seata -ne "default")) {
    throw "Seata 版本和开关对照需要指定 -Profile service"
}
if ($SeataVersion -and $Seata -eq 'absent') { throw '移除 Seata 时不能指定其版本' }
$profiles = if ($Boot3) { "$Profile,boot3" } else { $Profile }
if ($Profile -eq 'service' -and $Seata -ne 'absent') { $profiles += ',seata' }
$case = if ($SeataVersion) { "$profiles-$SeataVersion" } else { $profiles }
$output = [IO.Path]::GetFullPath("$PSScriptRoot/../../../target/boot42-cloud/$case")
New-Item -ItemType Directory -Path $output -Force | Out-Null
$options = @()
if ($SeataVersion) { $options += "-Dprobe.seata.version=$SeataVersion" }
if ($Offline) { $options += "-o" }
mvn @options -B -ntp -s $Settings -f "$PSScriptRoot/pom.xml" "-P$profiles" `
    org.apache.maven.plugins:maven-dependency-plugin:3.7.0:build-classpath "-Dmdep.outputFile=$output/classpath.txt"
if ($LASTEXITCODE) { throw "解析 $Profile 依赖失败" }

Push-Location $output
try {
    # 通过参数文件传递类路径，避免 Windows 命令行长度限制。
    $classpath = (Get-Content classpath.txt -Raw).Trim().Replace('\', '/')
    $utf8 = [Text.UTF8Encoding]::new($false)
    [IO.File]::WriteAllText("$output/java.args", "-cp `".$([IO.Path]::PathSeparator)$classpath`"", $utf8)
    & "$env:JAVA_HOME/bin/javac" --release 17 -encoding UTF-8 -proc:none '@java.args' -d . "$PSScriptRoot/CloudProbe.java"
    if ($LASTEXITCODE) { throw "编译失败" }

    # Nacos 负例不传入任何远程配置，预期在处理缺失的配置导入时终止启动。
    $properties = @()
    if (-not $CheckNacosImport) {
        $properties += "--spring.nacos.config.enabled=false", "--spring.cloud.nacos.config.enabled=false"
    }
    if ($Profile -eq "service" -and $Seata -ne "absent") {
        if ($Seata -eq "disabled") {
            $properties += "--seata.enabled=false"
        } else {
            # 模拟 Easy4j 启用 Seata 时的默认注册方式和事务组，不指定 TC 地址。
            $properties += "--seata.enabled=true", "--seata.registry.type=file",
                "--seata.tx-service-group=default_tx_group", "--seata.service.vgroup-mapping.default_tx_group=default"
            if ($Seata -in "type", "file") { $properties += "--seata.config.type=file" }
            if ($Seata -eq "file") { $properties += "--seata.config.file.name=file.conf" }
        }
    }
    # 只验证容器启动，阻止服务注册、远程配置拉取和全局事务通信。
    & "$env:JAVA_HOME/bin/java" "-Duser.home=$output" "-Dfile.encoding=UTF-8" '@java.args' `
        io.github.lbkones.probe.CloudProbe --spring.application.name=boot42-cloud-probe `
        --server.address=127.0.0.1 --server.port=0 --spring.cloud.compatibility-verifier.enabled=true `
        --spring.cloud.nacos.discovery.register-enabled=false --spring.cloud.service-registry.auto-registration.enabled=false `
        --seata.service.disable-global-transaction=true @properties
    if ($LASTEXITCODE) { throw "启动 $Profile 失败" }
} finally {
    Pop-Location
}
