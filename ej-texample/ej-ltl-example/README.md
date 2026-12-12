# 本地消息表订单示例

示例使用 Java 17、Spring Boot、H2 内存库和 `ej-db-access` ORM。从仓库根目录构建并运行。

```bash
mvn -Pltl-example -pl :ej-ltl-example -am -DskipTests package
java -jar ej-texample/ej-ltl-example/target/ej-ltl-example.jar
```

[订单服务](src/main/java/example/ltl/ExampleOrderService.java)在同一个业务事务中保存订单并调用 `publish`。
[处理器](src/main/java/example/ltl/OrderProjectionHandler.java)接收 `order.created.v1` 消息，按消息 ID 幂等地写入订单投影。
[启动类](src/main/java/example/ltl/LtlExampleApplication.java)验证提交订单被投递，回滚订单及对应消息均被撤销，并模拟一次重复消费。验证完成后应用退出，日志包含“订单消息已投递”。

配置、投递语义、死信重投和清理接口见 [模块文档](../../ej-modules/ej-ltl-transactional/README.md)。
