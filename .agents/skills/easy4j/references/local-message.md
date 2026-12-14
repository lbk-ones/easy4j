# 本地消息表

本文对应仓库版本 Easy4j `2.1.7` 的 `ej-ltl-transactional`。先核对目标模块实际解析到的 JAR，确认其中存在 `LtlTransactionService.publish` 和 `LocalMessageHandler` 再使用本文 API。需要保存会随 JDBC 业务事务一起提交的出站消息时，引入同版本模块并设置 `easy4j.ltl.enable=true`。

生产者在 Spring `@Transactional` 方法内通过[业务 Mapper](database.md)保存业务记录，再调用 `LtlTransactionService.publish(topic, businessKey, payload)`。Mapper 绑定的 `IDBAccess` 要参与当前事务，业务和发件需要共用同一个数据源 Bean 与物理数据库。投递器使用该数据源的默认路由。主题采用区分大小写的名称，负载由模块序列化为 JSON。

每个主题注册一个 `LocalMessageHandler` Bean。处理成功后返回，失败时抛出异常。重复投递使用同一个 `LocalMessage.getMsgId()`，可通过下游幂等键或数据库唯一约束去重。处理器读取负载使用 `LocalMessage.getContent()`。轮询按尝试次数退避，预算耗尽后的死信可通过 `findDead` 查看、通过 `retryDead` 重投。

`easy4j.ltl.dispatch-enabled=false` 允许只发布消息。使用只具备读写权限的账号时，由管理员先执行对应方言的初始化脚本创建消息表及索引，再设置 `easy4j.ltl.initialize-schema=false`。启用投递的实例应配置该表使用的全部主题处理器，租期应覆盖处理器最长执行时间。

全局 `easy4j.disabled.db.autoddl=true` 时仍校验已部署的消息表，但不启动后台投递，即使 `dispatch-enabled=true` 也一样。需要保留自动投递时，只关闭 `easy4j.ltl.initialize-schema`。

在 Easy4j 源码仓库中，可查看模块目录 `ej-modules/ej-ltl-transactional` 下的 README 及 `ej-texample/ej-ltl-example` 的可运行示例。
