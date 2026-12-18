# 独立项目初始化器

JDK 17、Boot 4.2.0，支持 8 个应用 Starter、17 套模板。生成工程使用同批构件。若本机有同版本 Boot 3 制品，按[升级指南](../../.agents/skills/easy4j/references/boot4.md)用 `-Dmaven.repo.local` 隔离。仓库根目录执行

```shell
mvn -pl :ej-initializr-spring-boot-starter -am package -DskipTests
java -jar ej-starter/ej-initializr-spring-boot-starter/target/ej-initializr-spring-boot-starter-3.0.0-exec.jar
```

访问[本机初始化器](http://127.0.0.1:8080/)，端口冲突加 `--server.port=8090`。也可运行 [InitializrApplication](src/main/java/io/github/lbkones/initializrstarter/InitializrApplication.java)。普通 JAR 供依赖使用，已有应用见[嵌入接入](../../ej-modules/ej-initializr/README.md)。

默认无需数据库和登录，仅监听本机。共享前设置 `easy4j.console.enabled=true`、`easy4j.console.username` 和 `easy4j.console.password`，限制监听地址并通过 HTTPS 访问 `/e4j/initializr/index.html`。启用认证后匿名根路径关闭。
