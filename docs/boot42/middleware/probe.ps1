# 在独立的 JVM 中运行每个组合，避免 Spring、Dubbo 的静态状态相互影响。
param(
    [Parameter(Mandatory)]
    [ValidateSet('redisson', 'dubbo', 'springdoc', 'knife4j')]
    [string] $Component,
    [string] $Version,
    [string] $Settings,
    [switch] $Offline
)
$ErrorActionPreference = 'Stop'
if (!$env:JAVA_HOME -or !(Select-String -Path "$env:JAVA_HOME/release" -Pattern '^JAVA_VERSION="17[."]')) {
    throw 'JAVA_HOME 必须指向 JDK 17'
}
$profile = if ($Component -eq 'knife4j') { 'springdoc,knife4j' } else { $Component }
$options = @()
if ($Version) {
    if ($Component -eq 'springdoc' -or $Version -notmatch '^\d+(\.\d+)+$') {
        throw 'springdoc 固定为 3.3.0，其余组件可指定数字版本'
    }
    $options += "-D$Component.version=$Version"
}
if ($Settings) { $options += @('-s', (Resolve-Path $Settings).Path) }
if ($Offline) { $options += '-o' }
$work = New-Item -ItemType Directory -Force "$PSScriptRoot/../../../target/boot42-middleware/$Component-$Version"
$cp = "$work/classpath.txt"
mvn -B -ntp -f "$PSScriptRoot/pom.xml" "-P$profile" @options org.apache.maven.plugins:maven-dependency-plugin:3.7.0:build-classpath "-Dmdep.outputFile=$cp"
if ($LASTEXITCODE) { throw 'Maven 依赖解析失败' }

# 参数文件规避 Windows 命令行长度限制，类路径用正斜线防止 JDK 将反斜线解释为转义符。
$classpath = ("$work" + [IO.Path]::PathSeparator + (Get-Content $cp -Raw).Trim()).Replace('\', '/')
Set-Content -Encoding utf8NoBOM "$work/java.args" ('-cp "' + $classpath + '"')
& "$env:JAVA_HOME/bin/javac" --release 17 -encoding UTF-8 -proc:none -d "$work" "@$work/java.args" "$PSScriptRoot/MiddlewareProbe.java"
if ($LASTEXITCODE) { throw '探测程序编译失败' }
Push-Location $work
try {
    & "$env:JAVA_HOME/bin/java" "-Duser.home=$work" "@$work/java.args" io.github.lbkones.probe.MiddlewareProbe $Component 2>&1 |
        Tee-Object -FilePath "$work/startup.log"
    if ($LASTEXITCODE) {
        if ($Component -eq 'redisson' -and (Select-String -Path "$work/startup.log" -SimpleMatch 'ClassNotFoundException: org.springframework.boot.autoconfigure.data.redis.RedisProperties')) {
            throw '已复现 Redisson 对 Boot 3 RedisProperties 的引用，详见 startup.log'
        }
        throw "$Component 启动或断言失败，详见 startup.log"
    }
} finally {
    Pop-Location
}
