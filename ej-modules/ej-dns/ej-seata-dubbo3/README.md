# ej-seata-dubbo3

Apache Seata 2.5.0 在 `@GlobalTransactional` 线程读取 XID，经 Dubbo 3 附件传递。提供端在调用期间绑定 XID 和 TCC 分支类型，结束后恢复原事务。跨线程须自行传递上下文。

## 手动引入

消费端和提供端都要显式添加下列依赖。`ej-dnspom` 与 `dubbo3-spring-boot-starter` 均不传递此模块，无需 SCA。

```xml
<dependency>
    <groupId>io.github.lbk-ones</groupId>
    <artifactId>ej-seata-dubbo3</artifactId>
    <version>3.0.0</version>
</dependency>
```

两端设置不同服务名，均开启 `easy4j.seata-enable=true`。事务协调器（TC）连接二选一，注册与应用配置见 [DNS 指南](../README.md)。

## 方式一 通过 Nacos 查找 TC

TC 注册名为 `seata-server`。下例生成 `seata.service.vgroup-mapping.order_tx=blue`。

```properties
easy4j.server-name=orders
easy4j.seata-enable=true
easy4j.seata-registry-type=nacos
easy4j.seata-tx-group=order_tx
easy4j.seata-nacos-cluster=blue
easy4j.seata-nacos-group=SEATA_GROUP
easy4j.nacos-url=127.0.0.1:8848@${NACOS_USERNAME}:${NACOS_PASSWORD}
easy4j.nacos-namespace=public
```

独立注册中心可设 `easy4j.seata-nacos-url=tc1:8848,tc2:8848@${TC_USERNAME}:${TC_PASSWORD}`。省略认证时沿用公共凭据。

## 方式二 直连 TC

```properties
easy4j.server-name=orders
easy4j.seata-enable=true
easy4j.seata-registry-type=file
easy4j.seata-tx-group=order_tx
easy4j.seata-tc-url=${SEATA_TC:127.0.0.1:8091}
```

按集群配置多个 TC 时用 `easy4j.seata-grouplist.blue=tc1:8091,tc2:8091`。若 `seata.service.vgroup-mapping.order_tx=blue`，直连地址写入 `seata.service.grouplist.blue`。同集群优先级为原生地址、具名地址、`easy4j.seata-tc-url`。Nacos 模式不派生直连地址。

## 参数优先级

原生 `seata.*` 配置优先于下列简写生成的默认值。连接、事务组和 Dubbo 过滤器在启动时确定，变更后重新启动应用。

| 简写或来源 | 原生属性 | 缺省行为 |
| --- | --- | --- |
| `easy4j.seata-enable` | `seata.enabled` | `false`。关闭时不追加过滤器 |
| Dubbo 应用名、Spring 应用名、`easy4j.server-name` | `seata.application-id` | 按左侧顺序选择 |
| `easy4j.seata-registry-type` | `seata.registry.type` | 配了专用 `seata-nacos-url` 时推断 `nacos`，否则使用 `file` |
| `easy4j.seata-tx-group` | `seata.tx-service-group` | `default_tx_group` |
| `easy4j.seata-tc-url` | `seata.service.grouplist.<当前集群>` | 未设置时沿用 Seata 默认值 |
| `easy4j.seata-grouplist.<集群>` | `seata.service.grouplist.<集群>` | 可分别配置多个集群 |
| `easy4j.seata-nacos-cluster` | `seata.registry.nacos.cluster`、`seata.service.vgroup-mapping.<事务组>` | `default` |
| `easy4j.seata-nacos-url` | `seata.registry.nacos.server-addr`、`username`、`password` | 缺少的分项继承公共 Nacos 地址和凭据。直接指定原生地址时，认证也使用原生分项 |
| `easy4j.seata-nacos-group` | `seata.registry.nacos.group` | 复用 `easy4j.nacos-group`，默认 `DEFAULT_GROUP`。TC 使用 `SEATA_GROUP` 时显式填写 |
| `easy4j.nacos-namespace` | `seata.registry.nacos.namespace` | 使用公共命名空间 ID |
| TC 服务名 | `seata.registry.nacos.application` | `seata-server` |

启用后在原有 `dubbo.consumer.filter`、`dubbo.provider.filter` 中分别补充 `ejSeataConsumer` 和 `ejSeataProvider`。接口级自定义过滤器时检查是否排除了这些名称，尤其要避免同时加载另一套传递同一 XID 的插件。

## 业务接入

- 入口使用 `org.apache.seata.spring.annotation.GlobalTransactional`。从其他 Spring Bean 调用被代理的方法。需要回滚时向外抛出符合回滚规则的异常。仅返回失败对象不会自动触发全局回滚。
- AT 模式在所有需要加入分支的数据库服务设置 `seata.enable-auto-data-source-proxy=true` 和 `seata.data-source-proxy-mode=AT`。本模块默认关闭自动代理。先在各业务库准备与 Seata 版本匹配的 `undo_log` 表，已有代理时避免重复代理。
- TCC 示例见 [SeataTransactionTest](src/test/java/io/github/lbkones/seatadubbo3/SeataTransactionTest.java)。其中 `Client.run` 发起事务，`Provider.read` 调用本地 `Reservation.prepare`，确认与撤销由 TC 触发。示例以原子引用记录终态，生产实现需处理幂等、空回滚和防悬挂。
- 使用 `useTCCFence=true` 时预建 `sys_tcc_fence_log`，表名可由 `seata.tcc.fence.log-table-name` 修改。可参考仓库已有的[各数据库 Fence 脚本](../../ej-spring-cloud/ej-spring-cloud-seata/src/main/resources/fence)。本模块不自动建表，启用 `easy4j.disabled.db.autoddl` 不影响主动发起的分支事务。

## 复现验证

在仓库根目录依次验证本地逻辑、直连测试 TC、经本机免认证 Nacos 发现 TC。按实际映射替换端口 `18091` 和 `18848`。

```text
mvn -pl :ej-seata-dubbo3 -am test "-Dtest=SeataEnvironmentTest" "-Dsurefire.failIfNoSpecifiedTests=false"
mvn -pl :ej-seata-dubbo3 -am test "-Dtest=SeataTransactionTest" "-Ddns.seata=127.0.0.1:18091" "-Dsurefire.failIfNoSpecifiedTests=false"
mvn -pl :ej-seata-dubbo3 -am test "-Dtest=SeataTransactionTest" "-Ddns.seata=127.0.0.1:18091" "-Ddns.nacos=127.0.0.1:18848" "-Dsurefire.failIfNoSpecifiedTests=false"
```

Nacos 用例在随机测试分组注册 TC，结束后注销。两种远程用例均检查 XID、分支确认与撤销，以及后续调用的事务隔离。
