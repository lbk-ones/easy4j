# {{artifact}}

Spring Boot {{boot}} · Easy4j {{easy4j}} · `{{starter}}` · {{template}}

## 运行

使用 JDK 17 和 Maven 3.9。先在 `src/main/resources/application.{{format}}` 核对外部服务和所需环境变量，凭据通过环境变量提供。

确认 Maven 能解析与初始化器同批的 Easy4j {{easy4j}}。本地保留同版本 Boot 3 制品时加 `-Dmaven.repo.local=/absolute/path/boot4-repo`。[升级与回退](.agents/skills/easy4j/references/boot4.md)

```shell
mvn clean package
java -jar target/{{artifact}}-{{version}}.jar
```

入口 `{{package}}.AppApplication`，默认端口 `{{port}}`。

## 运行依赖

数据库驱动按模板显式声明。换库时请替换为对应驱动，例如 MySQL 使用 `com.mysql:mysql-connector-j`。使用 `EasyExcelUtils` 时请在 POM 中添加 POI 和 EasyExcel。[依赖说明](.agents/skills/easy4j/references/boot4.md#精简-spring-boot-4-应用的运行依赖)

## 模板与功能

{{notes}}

如有 `requests.http`，按顺序验证笔记接口。MapStruct 输出在 `target/generated-sources/annotations`。部署前检查示例、认证与开发工具的访问范围。

[编码约定](AGENTS.md) · [Easy4j](.agents/skills/easy4j/SKILL.md) · [任务调度](.agents/skills/job/SKILL.md)
