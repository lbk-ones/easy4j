# {{artifact}}

使用 Spring Boot {{boot}} 和 Easy4j {{easy4j}} 的 `{{starter}}`，模板为「{{template}}」。

请先核对 [Spring Boot 4 升级与回退指南](.agents/skills/easy4j/references/boot4.md)。构建时请使用与初始化器同批的 Easy4j 制品。若本地保留了同版本的 Boot 3 制品，请给下面的 Maven 命令加上 `-Dmaven.repo.local=/absolute/path/boot4-repo`。

## 运行

使用 JDK 17 和 Maven 3.9，在项目根目录执行以下命令。确认本地或远程 Maven 仓库能解析 Easy4j {{easy4j}}。

```shell
mvn clean package
java -jar target/{{artifact}}-{{version}}.jar
```

入口类为 `{{package}}.AppApplication`，默认端口为 {{port}}。在 `src/main/resources/application.{{format}}` 中检查连接地址与环境变量，启动前准备所需的外部服务。请通过环境变量提供凭据。

根目录的 [AGENTS.md](AGENTS.md) 包含应用编码约定。开发时可参考 [Easy4j Skill](.agents/skills/easy4j/SKILL.md) 和 [任务调度 Skill](.agents/skills/job/SKILL.md)。

## 模板与功能

{{notes}}

如果生成了 `requests.http`，可使用 IDE HTTP 客户端按顺序测试笔记接口。编译后可在 `target/generated-sources/annotations` 检查 MapStruct 生成的转换器。部署前检查示例接口、认证和开发工具的访问范围。
