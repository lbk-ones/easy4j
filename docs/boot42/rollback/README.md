# 验证生成工程升级和原制品回退

基线 `08ee487b` 为 Easy4j 2.1.7 / Boot 3.5.16，当前分支为 Easy4j 3.0.0 / Boot 4.2.0。两者使用独立 Maven 仓库，在 `target` 下复用临时 H2 文件。

> **复跑限制**　[run.ps1](run.ps1) 按 `3.0.0` 查找两代制品，却用 `2.1.7` 匹配 JAR 名。复跑前须按上述版本分别校验初始化器、生成的 POM 和依赖。下表记录原演练的预期结果。

## 准备制品

在仓库根目录使用 Windows 上的 PowerShell 7.4+、JDK 17（`JAVA_HOME` 和 `PATH`）和 Maven 3.9.11。Git 历史须包含基线提交。已有两份制品可跳至下一节。

```powershell
$ErrorActionPreference = 'Stop'
$dir = New-Item -ItemType Directory "target/phase6-rollback-$([guid]::NewGuid().ToString('N').Substring(0,8))"
git archive -o "$dir/old.zip" 08ee487b pom.xml ej-modules ej-starter .agents docs/ai/application-agents.md
if ($LASTEXITCODE) { throw '导出基线失败' }
[IO.Compression.ZipFile]::ExtractToDirectory("$dir/old.zip","$dir/old")
$baseline = "$dir/repo"
$candidate = "$dir/current"
$options = @('-B','-ntp','-am','-T','2','install','-DskipTests')
$modules = ':ej-initializr-spring-boot-starter,:ej-spring-boot-starter'
mvn -f "$dir/old/pom.xml" "-Dmaven.repo.local=$baseline" -pl $modules @options
if ($LASTEXITCODE) { throw '基线构建失败' }
# 新生成工程导入精简 BOM，单独指定它以确保下游构建能从候选仓库解析。
mvn -f pom.xml "-Dmaven.repo.local=$candidate" -pl "$modules,:ej-bom-slim" @options
if ($LASTEXITCODE) { throw '当前分支构建失败' }
```

- 候选库可复用[合并回归](../phase4.ps1)安装的 `target/phase2-repo`。首次构建需解析第三方依赖。企业镜像通过两次 Maven 的 `-s` 和脚本的 `-Settings` 传入同一设置文件。
- `-Offline` 要求依赖齐全。旧版 flatten 直接读取主仓库，须按原路径预置第三方 BOM 和父 POM，否则可能报 `Non-readable POM`。勿复制开发库的 Easy4j 构件。

## 执行验证

```powershell
./docs/boot42/rollback/run.ps1 -BaselineRepository $baseline -CandidateRepository $candidate
```

脚本在随机回环端口分别启动初始化器，从 `/generate` 下载 JDBC REST 示例。比对 `src` 后直接编译原始 ZIP。每次使用临时写仓库，优先读取对应制品库，再补第三方缓存。检查 Java 17 字节码、Boot 版本及每个内嵌 Easy4j JAR 的 SHA-256。

| 步骤 | 检查点 | 期望行数 |
| --- | --- | --- |
| 旧版 3.5.16 | 新建文件库，写入一条中文笔记 | 1 |
| 升级到 4.2.0 | 读取已有笔记，修改其内容并新增另一条笔记 | 2 |
| 回退到 3.5.16 | 核对旧 JAR 的 SHA-256 后原样重启，读回两条记录并删除 | 0 |

每轮检查 Java、Boot 版本、分页、空内容校验码 `A00003` 和 OpenAPI 匿名 401、认证 200。结果见 `verified.log`。`baseline` 和 `candidate` 各保留 `tree.txt`、`libraries.txt` 和两份 SHA-256 清单。

演练未执行破坏性 DDL。生产回退须保留原制品和配置，确认旧节点能读取新数据、结构及消息，处理完在途事务。不可逆变更需单独备份和恢复。
