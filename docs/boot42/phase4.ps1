#requires -Version 7.0
# 在干净副本运行第四阶段用例。另指定隔离 Nacos 和 TC 时，合并第五阶段微服务回归。
[CmdletBinding(DefaultParameterSetName='Base')]
param(
    [Parameter(Mandatory)]
    [ValidatePattern('^redis://(127\.0\.0\.1|localhost):[0-9]+$')]
    [string] $RedisAddress,
    [Parameter(Mandatory, ParameterSetName='Cloud')]
    [ValidatePattern('^127[.]0[.]0[.]1:[0-9]+$')]
    [string] $NacosAddress,
    [Parameter(Mandatory, ParameterSetName='Cloud')]
    [ValidatePattern('^127[.]0[.]0[.]1:[0-9]+$')]
    [string] $SeataAddress,
    [Parameter(ParameterSetName='Cloud')]
    [ValidatePattern('^127[.]0[.]0[.]1:[0-9]+$')]
    [string] $AuthNacosAddress,
    [string] $Settings,
    [switch] $Offline,
    [switch] $Install
)
$ErrorActionPreference = 'Stop'
if (!$env:JAVA_HOME -or !(Select-String -Path "$env:JAVA_HOME/release" -Pattern '^JAVA_VERSION="17[."]')) {
    throw 'JAVA_HOME 必须指向 JDK 17'
}
$root = (Resolve-Path "$PSScriptRoot/../..").Path
$cloud = $PSCmdlet.ParameterSetName -eq 'Cloud'
$phase = if ($cloud) { 'phase5' } else { 'phase4' }
$work = Join-Path $root "target/$phase-$([IO.Path]::GetRandomFileName())"
$repo = Join-Path $root 'target/phase2-repo'
$tests = @(
    'EnvironmentChainTest,GlobalExceptionHandlerTest,ProjectGeneratorTest,InitializrApplicationTest,NacosDocsTest'
    'JpaEnvironmentTest,DataSourceSwitchTest,ScheduleDefaultsTest,DispatchIntegrationTest'
    'CommentIntegratorTest,ContextIsolationTest,SingleEasy4J4jContextTest,ConnectionResolveTest'
    'LogbackApplicationTest,LogbackEnvironmentTest,Easy4jJsonFormatterTest,RedisCacheWithFallbackTest'
    'IdempotentSchedulingTest,ScheduleRegistrationTest,SpringCloudContextRefresherTest,NacosRefreshTest'
    'NacosEnvironmentTest,SeataEnvironmentTest,Easy4jSeataEnvironmentTest,NoDataSourceStarterTest'
    'DisabledDatabaseTest,RpcMonitorWebAutoConfigurationTest,WebMvcSerializationTest,GatewayResponseTest'
    'RoutingTransactionTest,SharedTransactionTest,JpaAuditTimeTest,DatabaseMigrationTest,DynamicDDLDialectTest'
    'DynamicDDLFieldAnnotationTest,DynamicDDLTest,OrmInternalTest,OpDdlCreateTableTest'
    'DdlSqlTest,CommonOpDdlIndexImplTest,AccessUtilsTest,OrmExecutorTest'
    'OrmNamedSqlTest,OrmMapperDialectTest,OrmPluginTest,OrmServiceTest'
    'OrmSqlBuilderTest,OrmMetricsPluginTest,H2DialectTest,DatabaseVariantTest'
    'PageDialectTest,SchemaDirectoryTest,RequestLogTest,RequestLogBatchWriterTest'
    'EncryptionRequestLogIntegrationTest,RedisCompatibilityTest,RedisCacheWithFallbackIntegrationTest,RedisMonitorServiceTest'
    'LogSqlTest,SauthOAuth2Test,SauthAuthorizationTest,SauthPropertiesTest'
    'SauthSchemaMigrationTest,SauthIdentityControllerTest,SauthRouteTest,SauthMvcBoundaryTest'
    'SecuritySessionTest,SauthNacosClientTest,SauthRpcClientTest,SauthManagementTest'
    'QuartzStartupTest,DispatchScheduleTest,Easy4jScheduleThreadPoolTest,ScheduleConsoleControllerTest'
    'ScheduleJobConcurrencyTest,ScheduleShardAlgorithmTest,ScheduleShardingTest,JobHistoryTest'
    'ShardHistoryTest,ShardBatchTest,ReportScheduleExampleTest,EncryptionMvcTest'
    'DecryptionFilterTest,RsaEncryptionProviderTest,MaskingUtilTest,EncryptionPayloadTest'
    'PureCryptoTest,ToolRemovalMigrationTest,DatabaseLockTest,JacksonFormatsTest,JwtUtilsTest,MinioAutoConfigurationTest,StorageTest,SauthOAuthServerTest,SauthAdminApiTest,JaegerAutoConfigurationTest'
) -join ','
if ($cloud) {
    $tests = @(
        $tests
        'DubboFilterTest,ProtobufParsingTest,RpcShutdownTest,RpcProtocolTest'
        'RpcConnectionTest,SpringRpcServiceProcessorTest,Easy4jRpcClientTest,RpcMonitorStoreTest'
        'RpcMonitorQueryTest,ConsoleServletTest,SeataTransactionTest,SeataDisabledTest'
        'ScaNacosLifecycleTest,NacosGatewayTest,NacosNodeRegistryTest,NacosRecoveryTest,NacosRegistryTest'
        'GatewayRoutingTest,FeignSentinelTest,NacosRpcIntegrationTest,DnsIntegrationTest'
        'AlibabaSentinelEnvironmentTest,NacosSentinelTest,JacksonRpcTest,NamingServerInvokerTest'
    ) -join ','
    if ($AuthNacosAddress) {
        if ($AuthNacosAddress -eq $NacosAddress -or [string]::IsNullOrWhiteSpace($env:NACOS_PASSWORD)) {
            throw '鉴权测试需要另一台已初始化的回环实例及其 nacos 用户的 NACOS_PASSWORD'
        }
        $tests += ',ScaNacosEnvironmentIntegrationTest,NacosConfigEnvironmentIntegrationTest'
    } else {
        Write-Host '本轮只验证匿名 Nacos。未指定 AuthNacosAddress，不包含两类账号鉴权测试。'
    }
}
$files = git -C $root -c core.quotepath=false ls-files --cached --others --exclude-standard -- pom.xml ej-modules ej-starter .agents docs/ai/application-agents.md
if ($LASTEXITCODE) { throw '无法获取工作区文件清单' }
Write-Host "源码和 Surefire 报告位于 $work"
foreach ($file in $files) {
    # git ls-files 还会列出工作区已删除、尚未提交的文件。
    $source = Join-Path $root $file
    if (!(Test-Path -LiteralPath $source -PathType Leaf)) { continue }
    $destination = Join-Path $work $file
    [void][IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($destination))
    [IO.File]::Copy($source, $destination)
}
# 只向项目内的隔离仓库安装制品，日常仓库作为已有依赖的只读来源。
$options = @('-B', '-ntp', '-f', "$work/pom.xml", '-fae', '-T', '3',
    '-Dmaven.compiler.showDeprecation=true', '-Dmaven.compiler.showWarnings=true',
    "-Dmaven.repo.local=$repo", "-Dmaven.repo.local.tail=$HOME/.m2/repository",
    "-Dtest=$tests", '-Dsurefire.failIfNoSpecifiedTests=false', "-Deasy4j.test.redis.address=$RedisAddress")
if ($Offline) { $options += '-o' }
if ($Settings) { $options += '-s', (Resolve-Path $Settings).Path }
$options += $(if ($Install) { 'install' } else { 'verify' })
# 匿名注册与带账号的配置测试使用独立的回环地址。仅显式选择后才启用鉴权用例。
$previous = @{}
try {
    if ($cloud) {
        $options += "-Ddns.seata=$SeataAddress", "-Ddns.nacos=$NacosAddress"
        $options += '-Dnacos.logging.default.config.enabled=false'
        foreach ($name in 'EASY4J_TEST_NACOS','NACOS_TEST_ADDRESS') {
            $previous[$name] = [Environment]::GetEnvironmentVariable($name)
        }
        $env:EASY4J_TEST_NACOS = $NacosAddress
        $env:NACOS_TEST_ADDRESS = $AuthNacosAddress
    }
    & mvn @options *> "$work.log"
} finally {
    foreach ($name in $previous.Keys) {
        [Environment]::SetEnvironmentVariable($name, $previous[$name])
    }
}
Get-Content "$work.log" -Tail 8
if ($LASTEXITCODE) { throw "构建失败，详见 $work.log" }

# 拦截本轮已迁移的外部 API 弃用诊断，保留框架自身历史入口的回归测试。
$deprecated = Select-String -LiteralPath "$work.log" -Pattern '^\[WARNING\].*\.java.*(org\.springframework\.|tools\.jackson\.|com\.fasterxml\.jackson\.|jakarta\.persistence\.|io\.netty\.|feign\.).*(过时|弃用|deprecated|marked for removal)'
if ($deprecated) { throw "存在 Spring、Jackson、JPA、Netty 或 Feign 弃用调用，见 $work.log 第 $($deprecated[0].LineNumber) 行" }

# 某个模块缺少目标测试时 Surefire 会放行，需在整个构建结束后核对清单和 Java 版本。
$reports = Get-ChildItem $work -Filter 'TEST-*.xml' -Recurse |
    Where-Object { $_.Directory.Name -eq 'surefire-reports' } |
    ForEach-Object {
        $suite = ([xml](Get-Content $_.FullName -Raw)).testsuite
        $version = ($suite.properties.property | Where-Object name -eq 'java.version').value
        if ($version -notlike '17.*') { throw "测试未使用 Java 17，实际版本 $version" }
        foreach ($case in $suite.testcase) {
            if ($null -ne $case.skipped -and $case.name -notlike 'usesMysqlTypeAttributes*') {
                throw "意外跳过 $($suite.name).$($case.name)"
            }
        }
        [pscustomobject]@{ Name = $suite.name.Split('.')[-1]; Tests = [int]$suite.tests; Skipped = [int]$suite.skipped }
    }
$diff = Compare-Object ($tests.Split(',') | Sort-Object) ($reports.Name | Sort-Object)
if ($diff) { throw "测试清单与报告不一致 $($diff.InputObject -join ', ')" }
$reports | Measure-Object -Property Tests,Skipped -Sum | Format-Table Property,Sum
Write-Host "共 $($reports.Count) 个测试类，构建日志位于 $work.log"
