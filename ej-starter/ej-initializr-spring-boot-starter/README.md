# 独立项目初始化器

使用 JDK 17，在仓库根目录构建并运行。该工具使用 Spring Boot 4.2.0，提供其余 8 个应用 Starter 的 17 套模板。生成工程也需要同批构建的 Easy4j 模块。已有同版本 Boot 3 制品时，请按[升级指南](../../.agents/skills/easy4j/references/boot4.md)先安装到独立仓库，再为构建命令指定相同的 `-Dmaven.repo.local`。

```shell
mvn -pl :ej-initializr-spring-boot-starter -am package -DskipTests
java -jar ej-starter/ej-initializr-spring-boot-starter/target/ej-initializr-spring-boot-starter-2.1.7-exec.jar
```

打开 [本机初始化器](http://127.0.0.1:8080/)。默认监听本机，无需配置数据库或控制台账号。端口冲突时追加 `--server.port=8090`。也可以直接运行 [InitializrApplication](src/main/java/easy4j/initializr/InitializrApplication.java)。

独立开发模式不提供登录，请保留本机监听。需要共享时先配置 `easy4j.console.enabled=true`、`easy4j.console.username` 和 `easy4j.console.password`，再选择受保护的监听地址，并通过 HTTPS 访问 `/e4j/initializr/index.html`。启用认证后不再提供匿名根路径。

普通 JAR 供依赖使用，带 `-exec` 后缀的是可执行 JAR。已有 Easy4j 应用只需按[初始化器使用说明](../../ej-modules/ej-initializr/README.md)引入 `ej-initializr`。
