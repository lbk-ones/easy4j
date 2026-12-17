# 验证生成工程升级和原制品回退

这里验证提交 `08ee487b` 的 Spring Boot 3.5.16 与本分支的 4.2.0。两代代码均使用 Easy4j 2.1.7，必须将它们安装到两个不同的 Maven 仓库。脚本会在工作区的 `target` 下生成独立目录并使用临时 H2 文件，不读取业务库。

## 准备制品

在仓库根目录使用 Windows 上的 PowerShell 7.4 或更高版本、JDK 17 和 Maven 3.9.11。将 `JAVA_HOME` 和 `PATH` 指向 JDK 17。需要 Git 历史中的基线提交，尤其是旧版初始化器的模板和技能。已经安装好两份制品可直接跳到下一节。

```powershell
$ErrorActionPreference = 'Stop'
$dir = New-Item -ItemType Directory "target/phase6-rollback-$([guid]::NewGuid().ToString('N').Substring(0,8))"
git archive -o "$dir/old.zip" 08ee487b pom.xml ej-modules ej-starter .agents docs/ai/application-agents.md
if ($LASTEXITCODE) { throw '导出基线失败' }
[IO.Compression.ZipFile]::ExtractToDirectory("$dir/old.zip","$dir/old")
$baseline = "$dir/repo"
$candidate = "$dir/current"
$options = @('-B','-ntp','-am','-pl',':ej-initializr-spring-boot-starter,:ej-spring-boot-starter',
    '-T','2','install','-DskipTests')
mvn -f "$dir/old/pom.xml" "-Dmaven.repo.local=$baseline" @options
if ($LASTEXITCODE) { throw '基线构建失败' }
mvn -f pom.xml "-Dmaven.repo.local=$candidate" @options
if ($LASTEXITCODE) { throw '当前分支构建失败' }
```

也可直接指定已通过[合并回归](../phase4.ps1)安装的候选仓库 `target/phase2-repo`。上面使用全新仓库，首次构建需要能够解析第三方依赖。使用企业镜像时，给两次 Maven 调用添加相同的 `-s` 参数，并将相同的设置路径传给下方脚本的 `-Settings`。只在依赖已就绪时使用 `-Offline`。旧版 flatten 插件会直接打开主仓库里的 BOM 和父 POM，离线场景需将第三方 POM 按原层级预置到基线仓库，仅提供只读缓存路径可能报 `Non-readable POM`。不要复制开发仓库中的 Easy4j 构件。

## 执行验证

```powershell
./docs/boot42/rollback/run.ps1 -BaselineRepository $baseline -CandidateRepository $candidate
```

脚本在随机回环端口依次启动两代初始化器，从各自的 `/generate` 下载标准 JDBC 的 REST 示例并验证 `src` 目录中的源文件、配置与 SQL 一致。两个项目均从原始 ZIP 直接编译。每次打包使用临时 Maven 写仓库，优先读取本代指定的制品仓库，日常 Maven 仓库用于补充第三方缓存。检查启动类为 Java 17 字节码、Boot 核心 JAR 版本正确，并逐个比对内嵌 Easy4j JAR 与指定仓库的 SHA-256。

| 步骤 | 检查点 | 期望行数 |
| --- | --- | --- |
| 旧版 3.5.16 | 新建文件库，写入一条中文笔记 | 1 |
| 升级到 4.2.0 | 读取已有笔记，修改其内容并新增另一条笔记 | 2 |
| 回退到 3.5.16 | 验证旧应用 JAR 的 SHA-256 与第一次启动相同，直接重启该文件，读回新版的两条写入并删除 | 0 |

每次启动还检查实际 Java、Boot 版本、分页、空内容校验码 `A00003` 和 OpenAPI 文档的匿名 401、认证后 200。结果保存在本轮目录的 `verified.log` 中。`baseline` 和 `candidate` 下分别保存 Maven 依赖树 `tree.txt`、实际打包库清单 `libraries.txt` 及两份 SHA-256 清单。

此验证复用同一份隔离 H2 文件，未执行破坏性 DDL。生产回退时需保留原应用制品与配套配置，先检查新写入的数据、结构及消息协议能否由旧节点继续读取，确认在途事务已处理。涉及不可逆结构变化时仍需独立的备份恢复方案。
