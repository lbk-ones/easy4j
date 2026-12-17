# 本地消息表

用 Easy4j `3.0.0` 的 `ej-ltl-transactional` 将出站消息与 JDBC 业务一起提交。确认 JAR 含下列 API，设置 `easy4j.ltl.enable=true`。

1. 在 Spring `@Transactional` 方法内先用[业务 Mapper](database.md)写业务记录，再调用 `LtlTransactionService.publish(topic, businessKey, payload)`。`IDBAccess` 必须加入同一事务，发件与业务共用数据源 Bean 和物理库。投递走默认路由。主题区分大小写，负载自动转 JSON。

2. 投递实例为表中每个主题注册 `LocalMessageHandler` Bean，租期覆盖最长处理时间。用 `LocalMessage.getContent()` 读取负载，以 `LocalMessage.getMsgId()` 作幂等键或唯一约束。成功返回，失败抛异常。重试逐次退避，耗尽后用 `findDead` 查死信、`retryDead` 重投。

3. 仅发布时设 `easy4j.ltl.dispatch-enabled=false`。账号只有读写权限时，由管理员用方言脚本预建表和索引，再设 `easy4j.ltl.initialize-schema=false`。

**保留投递只关模块建表。** 全局 `easy4j.disabled.db.autoddl=true` 仍校验表，但强制停用投递，优先于 `dispatch-enabled=true`。

详见 `ej-modules/ej-ltl-transactional/README.md` 和可运行示例 `ej-texample/ej-ltl-example`。
