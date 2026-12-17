# **说明**

> 将参数easy4j.seata-enable改为true才能完全启动seata
> 如果要启用AT模式则需要将seata.enable-auto-data-source-proxy参数改为true
> AT模式对数据库的性能是有很大影响的

Boot 4.2.0 使用本模块引入的 `ej-seata-boot` 适配 Seata 2.5.0。请在调用方和提供方显式引入事务模块。配置示例见 [Cloud 接入说明](../readme.md#seata-分布式事务)。默认回滚表名为 `UNDO_LOG`，建表时请与 `seata.client.undo.log-table` 的大小写保持一致。可用[双服务 AT 样例](../../../docs/boot42/seata-at/README.md)复现提交和回滚。