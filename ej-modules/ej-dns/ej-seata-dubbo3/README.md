# ej-seata-dubbo3

本模块将 Apache Seata 2.5.0 接入 Dubbo 3。发起端在 `@GlobalTransactional` 所在的线程读取 XID，通过 Dubbo 附件传递给提供端。提供端在调用范围内绑定 XID 和 TCC 分支类型，结束时恢复原事务。跨线程异步业务需自行管理上下文传递。

## 手动引入

在参与全局事务的消费端和提供端分别增加依赖。`ej-dnspom` 和 `dubbo3-spring-boot-starter` 都不会传递引入它。模块直接使用 Apache Seata 的 Spring Boot Starter，无需引入 SCA。

```xml
<dependency>
    <groupId>io.github.lbk-ones</groupId>
    <artifactId>ej-seata-dubbo3</artifactId>
    <version>2.1.7</version>
</dependency>
```

未配置时默认关闭。接入时在两端设置 `easy4j.seata-enable=true`，并为各自的应用设置不同的服务名。以下配置只涉及事务协调器（TC）。Dubbo 服务注册与 Nacos 应用配置仍按 [DNS 指南](../README.md) 配置。

## 方式一 通过 Nacos 查找 TC

假设 TC 在 `public` 命名空间，服务名为 `seata-server`，分组为 `SEATA_GROUP`，集群为 `blue`。应用事务组为 `order_tx`。下列示例会生成 `seata.service.vgroup-mapping.order_tx=blue`。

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

```yaml
easy4j:
  server-name: orders
  seata-enable: true
  seata-registry-type: nacos
  seata-tx-group: order_tx
  seata-nacos-cluster: blue
  seata-nacos-group: SEATA_GROUP
  nacos-url: "127.0.0.1:8848@${NACOS_USERNAME}:${NACOS_PASSWORD}"
  nacos-namespace: public
```

TC 使用独立注册中心时，增加 `easy4j.seata-nacos-url=tc1:8848,tc2:8848@${TC_USERNAME}:${TC_PASSWORD}`。YAML 中在 `easy4j` 下写 `seata-nacos-url: "tc1:8848,tc2:8848@${TC_USERNAME}:${TC_PASSWORD}"`。省略认证时沿用公共凭据。使用无认证的本地实例且没有公共凭据时，直接写地址即可。

## 方式二 直连 TC

```properties
easy4j.server-name=orders
easy4j.seata-enable=true
easy4j.seata-registry-type=file
easy4j.seata-tx-group=order_tx
easy4j.seata-tc-url=${SEATA_TC:127.0.0.1:8091}
```

```yaml
easy4j:
  server-name: orders
  seata-enable: true
  seata-registry-type: file
  seata-tx-group: order_tx
  seata-tc-url: "${SEATA_TC:127.0.0.1:8091}"
```

`default` 是集群名。若 `seata.service.vgroup-mapping.order_tx=blue`，直连地址会写入 `seata.service.grouplist.blue`。多个 TC 以逗号分隔。需要同时定义多个集群时，可配置 `easy4j.seata-grouplist.blue=tc1:8091,tc2:8091` 和 `easy4j.seata-grouplist.green=tc3:8091`。同一集群的原生地址优先，其次为具名地址，最后使用当前事务组的 `easy4j.seata-tc-url`。Nacos 注册方式不派生直连地址。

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
- TCC 示例见 [SeataTransactionTest](src/test/java/easy4j/module/seatadubbo3/SeataTransactionTest.java)。其中 `Client.run` 发起事务，`Provider.read` 调用本地 `Reservation.prepare`，确认与撤销由 TC 触发。示例以原子引用记录终态，生产实现需处理幂等、空回滚和防悬挂。
- 使用 `useTCCFence=true` 时预建 `sys_tcc_fence_log`，表名可由 `seata.tcc.fence.log-table-name` 修改。可参考仓库已有的[各数据库 Fence 脚本](../../ej-spring-cloud/ej-spring-cloud-seata/src/main/resources/fence)。本模块不自动建表，启用 `easy4j.disabled.db.autoddl` 不影响主动发起的分支事务。

## 复现验证

在仓库根目录运行。第一条不需要外部服务。第二条需要测试 TC，第三条额外需要免认证的本机 Nacos。示例端口 18091、18848 对应本机测试映射，请按实际端口调整。

```text
mvn -pl :ej-seata-dubbo3 -am test "-Dtest=SeataEnvironmentTest" "-Dsurefire.failIfNoSpecifiedTests=false"
mvn -pl :ej-seata-dubbo3 -am test "-Dtest=SeataTransactionTest" "-Ddns.seata=127.0.0.1:18091" "-Dsurefire.failIfNoSpecifiedTests=false"
mvn -pl :ej-seata-dubbo3 -am test "-Dtest=SeataTransactionTest" "-Ddns.seata=127.0.0.1:18091" "-Ddns.nacos=127.0.0.1:18848" "-Dsurefire.failIfNoSpecifiedTests=false"
```

Nacos 用例将指定的本地 TC 登记到随机测试分组，通过 Nacos 查询该分组的实例。测试结束撤销登记。两种模式均使用 Dubbo 远程协议，检查 XID 一致、分支确认、分支撤销及下一次调用没有遗留事务。
