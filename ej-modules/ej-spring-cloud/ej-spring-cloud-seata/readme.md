# Seata 分布式事务

Boot 4.2.0 的调用方与提供方均须引入本模块，通过 `ej-seata-boot` 适配 Seata 2.5.0。设置 `easy4j.seata-enable=true` 启用。

AT 模式还需 `seata.enable-auto-data-source-proxy=true`。回滚表默认为 `UNDO_LOG`，大小写须匹配 `seata.client.undo.log-table`。上线前评估数据库开销。

[连接配置](../readme.md#seata-分布式事务) · [双服务 AT 提交与回滚](../../../docs/boot42/seata-at/README.md)
