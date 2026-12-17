#requires -Version 7.0
# 从 Git 快照重放验证。所有替换只在新建的 target 子目录中生效。
param(
    [ValidateSet('Baseline', 'Versions', 'AspectJ', 'Starters', 'Imports', 'Control')]
    [string] $Stage = 'Control',
    [ValidateSet('validate', 'tree', 'compile', 'test-compile', 'test')]
    [string] $Goal = 'compile',
    [string] $Settings,
    [switch] $Offline,
    [switch] $KeepMybatisVersion
)
$ErrorActionPreference = 'Stop'
if (!$env:JAVA_HOME -or !(Select-String -Path "$env:JAVA_HOME/release" -Pattern '^JAVA_VERSION="17[."]')) {
    throw 'JAVA_HOME 必须指向 JDK 17'
}
$root = (Resolve-Path "$PSScriptRoot/../..").Path
$work = New-Item -ItemType Directory "$root/target/b42-$Stage-$([IO.Path]::GetRandomFileName())"
Write-Host "验证副本和日志保存在 $work"
git -C $root archive -o "$work/source.zip" 08ee487bab3f29166c91ac44cb3392c3803a3ca4 pom.xml ej-modules ej-starter .agents docs/ai/application-agents.md
if ($LASTEXITCODE) { throw '导出 Git 快照失败' }
[IO.Compression.ZipFile]::ExtractToDirectory("$work/source.zip", "$work/src")

$options = @('-B', '-ntp', '-fae', '-T', '3', '-Dmaven.compiler.source=17', '-Dmaven.compiler.target=17')
if ($Offline) { $options += '-o' }
if ($Settings) { $options += '-s', (Resolve-Path $Settings).Path }
if ($Stage -ne 'Baseline') {
    $options += '-Dspring-boot.version=4.2.0', '-Dspring-cloud.version=2026.0.0',
        '-Dspring-cloud-alibaba.version=2025.1.0.0', '-Ddruid.version=1.2.28', '-Dspringdoc.version=3.3.0'
    if (!$KeepMybatisVersion) { $options += '-Dmybatis-plus.version=3.5.19' }
}
if ($Goal -eq 'tree') {
    $options += 'org.apache.maven.plugins:maven-dependency-plugin:3.7.0:tree', '-DoutputFile=target/tree.txt'
} else {
    $options += $Goal
}
if ($Goal -eq 'test') {
    # 仅选择不依赖远程服务的测试，按报告逐项核对实际测试数。
    $options += '-Dtest=EnvironmentChainTest,GlobalExceptionHandlerTest,ProjectGeneratorTest,InitializrApplicationTest',
        '-Dsurefire.failIfNoSpecifiedTests=false'
}

function Replace-ProbeText([string] $Path, [string] $From, [string] $To) {
    $content = Get-Content -LiteralPath $Path -Raw
    if (!$content.Contains($From)) { throw "快照内容与预期不符，请核对 $Path 中的 $From" }
    Set-Content -LiteralPath $Path -Value $content.Replace($From, $To) -NoNewline
}

function Add-ProbeDependency([string] $Module, [string] $Group, [string] $Artifact, [string] $Scope = 'compile') {
    $dependency = "<dependency><groupId>$Group</groupId><artifactId>$Artifact</artifactId><scope>$Scope</scope></dependency>"
    $path = "ej-modules/$Module/pom.xml"
    $text = Get-Content $path -Raw
    $pattern = '(</dependencyManagement>\s*<dependencies>)'
    if ($text -notmatch $pattern) { throw "未找到 $Module 的依赖列表" }
    Set-Content $path ($text -replace $pattern, ('$1' + $dependency)) -NoNewline
}

function Set-ProbeImports {
    $moves = [ordered]@{
        'boot.env.EnvironmentPostProcessor'='boot.EnvironmentPostProcessor'
        'boot.ConfigurableBootstrapContext'='boot.bootstrap.ConfigurableBootstrapContext'
        'boot.DefaultBootstrapContext'='boot.bootstrap.DefaultBootstrapContext'
        'boot.DefaultPropertiesPropertySource'='boot.env.DefaultPropertiesPropertySource'
        'boot.web.context.WebServerInitializedEvent'='boot.web.server.context.WebServerInitializedEvent'
        'boot.web.servlet.context.ServletWebServerInitializedEvent'='boot.web.server.servlet.context.ServletWebServerInitializedEvent'
        'boot.autoconfigure.jdbc.'='boot.jdbc.autoconfigure.'
        'boot.autoconfigure.data.redis.'='boot.data.redis.autoconfigure.'
        'RedisAutoConfiguration'='DataRedisAutoConfiguration'
        'RedisReactiveAutoConfiguration'='DataRedisReactiveAutoConfiguration'
        'RedisRepositoriesAutoConfiguration'='DataRedisRepositoriesAutoConfiguration'
        'boot.autoconfigure.flyway.'='boot.flyway.autoconfigure.'
        'boot.autoconfigure.orm.jpa.'='boot.hibernate.autoconfigure.'
        'boot.autoconfigure.quartz.'='boot.quartz.autoconfigure.'
        'boot.autoconfigure.web.servlet.WebMvcAutoConfiguration'='boot.webmvc.autoconfigure.WebMvcAutoConfiguration'
        'boot.autoconfigure.web.reactive.error.'='boot.webflux.autoconfigure.error.'
        'boot.web.reactive.error.ErrorWebExceptionHandler'='boot.webflux.error.ErrorWebExceptionHandler'
        'com.alibaba.druid.spring.boot3.'='com.alibaba.druid.spring.boot4.'
    }
    foreach ($file in ([IO.Directory]::EnumerateFiles($PWD.Path, '*', [IO.SearchOption]::AllDirectories) | Where-Object { $_.EndsWith('.java') -or $_.EndsWith('spring.factories') })) {
        $original = [IO.File]::ReadAllText($file)
        $text = $original
        foreach($key in $moves.Keys){$text = $text.Replace($key, $moves[$key])}
        if($text -cne $original){ [IO.File]::WriteAllText($file, $text) }
    }
}

Push-Location "$work/src"
try {
    if ($Stage -notin 'Baseline','Versions') {
        Replace-ProbeText 'ej-modules/ej-bom/ej-bom-springboot/pom.xml' 'spring-boot-starter-aop' 'spring-boot-starter-aspectj'
    }
    if ($Stage -in 'Starters','Imports','Control') {
        # 原 ej-bom 的旧 Starter 带 provided 管理范围，不能直接改名让它覆盖 MyBatis-Plus BOM。
        Replace-ProbeText 'ej-modules/ej-base/pom.xml' 'mybatis-plus-boot-starter' 'mybatis-plus-spring-boot4-starter'
        Replace-ProbeText 'ej-modules/ej-mybatisplus/pom.xml' 'mybatis-plus-spring-boot3-starter' 'mybatis-plus-spring-boot4-starter'
        foreach ($module in 'ej-bom','ej-db-access','ej-datasource') {
            Replace-ProbeText "ej-modules/$module/pom.xml" 'druid-spring-boot-3-starter' 'druid-spring-boot-4-starter'
        }
        $flyway = 'ej-modules/ej-flyway/pom.xml'
        $text = Get-Content $flyway -Raw
        $text = $text -replace '<groupId>org.flywaydb</groupId>\s*<artifactId>flyway-core</artifactId>', '<groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-flyway</artifactId>'
        Set-Content $flyway $text -NoNewline
        Add-ProbeDependency ej-common com.fasterxml.jackson.datatype jackson-datatype-jsr310
    }
    if ($Stage -in 'Imports','Control') {
        Set-ProbeImports
        Add-ProbeDependency ej-base org.springframework.boot spring-boot-data-redis provided
    }
    if ($Stage -eq 'Control') {
        Add-ProbeDependency ej-schedule org.springframework.boot spring-boot-quartz provided
        Add-ProbeDependency ej-jpa org.hibernate.orm hibernate-community-dialects
        $jaeger = 'ej-modules/ej-jaeger/src/main/java/easy4j/module/jaeger/spring/logback/ApplicationRunListener.java'
        Replace-ProbeText $jaeger 'PatternLayout.DEFAULT_CONVERTER_MAP.put(SysConstant.TRACE_ID_NAME, JaegerTraceIdConvert.class.getName())' 'PatternLayout.DEFAULT_CONVERTER_SUPPLIER_MAP.put(SysConstant.TRACE_ID_NAME, JaegerTraceIdConvert::new)'

        $jpa = 'ej-modules/ej-jpa/src/main/java/easy4j/module/jpa'
        Replace-ProbeText "$jpa/JpaEnvironment.java" 'orm.hibernate5.SpringSessionContext' 'orm.jpa.hibernate.SpringSessionContext'
        Replace-ProbeText "$jpa/JpaEnvironment.java" 'import org.hibernate.dialect.*;' "import org.hibernate.dialect.*;`nimport org.hibernate.community.dialect.DerbyDialect;"
        Replace-ProbeText "$jpa/CommentIntegrator.java" 'import org.hibernate.boot.Metadata;' "import org.hibernate.boot.Metadata;`nimport org.hibernate.boot.spi.BootstrapContext;"
        Replace-ProbeText "$jpa/CommentIntegrator.java" 'Metadata metadata, SessionFactoryImplementor sessionFactory, SessionFactoryServiceRegistry serviceRegistry' 'Metadata metadata, BootstrapContext bootstrapContext, SessionFactoryImplementor sessionFactory'
        Replace-ProbeText "$jpa/CommentIntegrator.java" 'component.getPropertyIterator()' 'component.getProperties().iterator()'

        if (!$KeepMybatisVersion) {
            $mp = 'ej-modules/ej-mybatisplus/src/main/java/easy4j/module/mybatisplus'
            Replace-ProbeText "$mp/base/BaseServiceImpl.java" 'mybatisplus.extension.service.impl.ServiceImpl' 'mybatisplus.spring.service.impl.ServiceImpl'
            Replace-ProbeText "$mp/Config.java" 'mybatisplus.extension.spring.MybatisSqlSessionFactoryBean' 'mybatisplus.spring.MybatisSqlSessionFactoryBean'
            # 当前类已导入同名的 Spring Configuration 注解。
            Replace-ProbeText "$mp/Config.java" 'getMethodList(Class<?> mapperClass, TableInfo tableInfo)' 'getMethodList(org.apache.ibatis.session.Configuration configuration, Class<?> mapperClass, TableInfo tableInfo)'
            Replace-ProbeText "$mp/Config.java" 'super.getMethodList(mapperClass, tableInfo)' 'super.getMethodList(configuration, mapperClass, tableInfo)'
        }
        $mvc = 'ej-modules/ej-webmvc/src/test/java/easy4j/infra/webmvc/GlobalExceptionHandlerTest.java'
        Replace-ProbeText $mvc 'request.MockHttpServletRequestBuilder;' 'request.AbstractMockHttpServletRequestBuilder;'
        Replace-ProbeText $mvc 'failure(MockHttpServletRequestBuilder request' 'failure(AbstractMockHttpServletRequestBuilder<?> request'
        $app = 'ej-starter/ej-initializr-spring-boot-starter/src/test/java/easy4j/initializr/InitializrApplicationTest.java'
        Replace-ProbeText $app 'boot.web.servlet.context.ServletWebServerApplicationContext' 'boot.web.server.servlet.context.ServletWebServerApplicationContext'
        $catalog = 'ej-modules/ej-initializr/src/main/resources/easy4j-initializr/catalog.json'
        Replace-ProbeText $catalog '"boot": "3.5.16"' '"boot": "4.2.0"'
        Replace-ProbeText $catalog 'boot.autoconfigure.jdbc.DataSourceAutoConfiguration' 'boot.jdbc.autoconfigure.DataSourceAutoConfiguration'
    }
    mvn @options 2>&1 | Tee-Object -FilePath "$work/build.log"
    if ($LASTEXITCODE) { throw "$Stage / $Goal 失败，详见 $work/build.log" }
} finally {
    Pop-Location
}
