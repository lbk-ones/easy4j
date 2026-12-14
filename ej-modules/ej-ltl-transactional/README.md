# 本地消息表

`ej-ltl-transactional` 为使用 Spring JDBC 事务的应用提供本地发件箱。业务写入与消息入表同事务提交，后台投递器从数据库领取已提交的消息，调用应用注册的主题处理器。支持 H2、MySQL、PostgreSQL、Oracle、SQL Server 和 Db2。

## 接入

在应用中引入与项目 Easy4j 版本一致的模块，配置 Spring JDBC 数据源和对应的事务管理器。本文示例使用仓库版本 `2.1.7`。

```xml
<dependency>
    <groupId>io.github.lbk-ones</groupId>
    <artifactId>ej-ltl-transactional</artifactId>
    <version>2.1.7</version>
</dependency>
```

```yaml
easy4j:
  ltl:
    enable: true
```

在通过 Spring 代理调用的事务方法内完成业务写入和发件。示例中的订单和消息使用同一个 JDBC 数据源。多数据源应用需要让业务事务管理器和本地消息模块使用同一个主数据源 Bean。后台线程使用该 Bean 的默认路由，消息表和订单发件应位于同一个实际数据库中。

```java
@Transactional
public String place(Order order) {
    orm.save(order, Order.class);
    return localMessages.publish("order.created.v1", order.getOrderId(),
            Map.of("orderId", order.getOrderId(), "sku", order.getSku()));
}
```

`publish(topic, businessKey, payload)` 将负载转换为 JSON，返回稳定的消息 ID。主题区分大小写，长度为 1 至 255 个 Java 字符。业务键可空，最长 255 个 Java 字符，用于关联业务记录。可用四参数重载为单条消息指定重试次数。业务事务回滚时，业务记录和消息一起撤销。负载大小受数据库字段定义约束，Db2 默认使用 `CLOB(1048576)`。

为每个主题注册一个 `LocalMessageHandler` Bean。通过 `getContent()` 取得 JSON，通过 `getMsgId()` 实现幂等。例如消费端可为消息 ID 建唯一约束，并将去重记录和消费侧业务写入一起提交。处理成功时正常返回，失败时抛出异常。如果调用外部服务，可把消息 ID 作为该服务的幂等键。

完整实现见 [订单示例](../../ej-texample/ej-ltl-example/README.md)。

## 投递与恢复

```mermaid
stateDiagram-v2
    state "待投递" as PENDING
    state "投递中" as PROCESSING
    state "已投递" as SENT
    state "死信" as DEAD
    [*] --> PENDING: 业务事务提交
    PENDING --> PROCESSING: 原子领取
    PROCESSING --> SENT: 确认成功
    PROCESSING --> PENDING: 处理失败且剩余重试
    PROCESSING --> PROCESSING: 租约过期且剩余尝试
    PROCESSING --> DEAD: 尝试用完
    DEAD --> PENDING: 人工重投
    SENT --> [*]: 分批清理
```

- 多实例可共享一张消息表。每次领取更新消息状态、尝试次数及租约令牌，回执必须匹配当前令牌。
- 处理器在领取事务结束后执行。如果进程在产生消费效果后退出，回执可能尚未写入，后续投递会使用同一个消息 ID。因此处理器需要支持重复调用。跨实例和重试期间可能乱序。
- 租期应覆盖处理器的最长执行时间。租约到期后，其他实例可接管，原实例的迟到回执无法覆盖新实例的结果。多实例部署时应同步节点时钟，消息表中的时间统一使用 Unix 毫秒。
- 首次失败等待 `retry-delay`，后续失败间隔翻倍，直到 `max-retry-delay`。例如默认最多尝试四次，三次重试分别等待 2 秒、4 秒和 8 秒。最后一次领取后进程退出的消息会在租约到期后进入死信。
- 缺少对应主题的处理器按投递失败处理。只负责生产的实例可关闭后台投递。启用投递的实例应部署该表所用的全部主题处理器。

## 配置

以下配置均位于 `easy4j.ltl` 下。

| 配置 | 默认值 | 用途 |
| --- | --- | --- |
| `enable` | `false` | 装配模块 |
| `dispatch-enabled` | `true` | 启动本实例的后台投递 |
| `initialize-schema` | `true` | 启动时创建表和补齐索引 |
| `batch-size` | `100` | 每轮扫描的最大候选数 |
| `poll-interval` | `1s` | 一轮处理结束到下一轮开始的间隔 |
| `lease-duration` | `2m` | 每次领取的租期 |
| `retry-delay` | `2s` | 第一次重试前的等待时长 |
| `max-retry-delay` | `5m` | 重试退避上限 |
| `max-retries` | `3` | 首发之外的默认重试次数，`0` 表示只尝试一次 |

如果设置 `easy4j.disabled.db.autoddl=true` 或 `initialize-schema=false`，先在业务数据库执行 [对应方言的初始化脚本](src/main/resources/db/lt)。脚本会创建消息表和三个投递索引。启动时会核对表结构。

全局禁用自动建表还会禁止后台轮询，仍可主动调用 `dispatchOnce()`。预建表后需要继续自动投递时，只设置 `easy4j.ltl.initialize-schema=false`，保持全局开关为默认值。

此版本使用新表结构和显式发件 API。使用新库或空模式开始部署。

## 运维

| 服务入口 | 用途 |
| --- | --- |
| `findById(id)` | 查询状态、尝试次数和失败原因 |
| `findDead(limit)` | 按失败更新时间查询有界数量的死信 |
| `retryDead(id)` | 修复原因后人工重投死信，保留原消息 ID 并重置尝试次数 |
| `purgeSentBefore(instant, limit)` | 分批删除早于指定时间的已投递记录 |

应用根据保留周期调用清理接口。查询死信时可使用消息 ID 和业务键关联业务记录。
