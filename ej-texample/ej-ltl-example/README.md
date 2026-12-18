# 本地消息表订单示例

Java 17、Spring Boot、H2 和 `ej-db-access`。在仓库根目录执行。

```bash
mvn -Pltl-example -pl :ej-ltl-example -am -DskipTests package
java -jar ej-texample/ej-ltl-example/target/ej-ltl-example.jar
```

[订单服务](src/main/java/io/github/lbkones/ltlexample/ExampleOrderService.java)在订单事务内调用 `publish`。[处理器](src/main/java/io/github/lbkones/ltlexample/OrderProjectionHandler.java)按消息 ID 幂等写入 `order.created.v1` 的订单投影。

[启动类](src/main/java/io/github/lbkones/ltlexample/LtlExampleApplication.java)验证提交投递、回滚撤销与重复消费。成功时打印“订单消息已投递”并退出。

配置、投递语义、死信重投和清理接口见 [模块文档](../../ej-modules/ej-ltl-transactional/README.md)。
