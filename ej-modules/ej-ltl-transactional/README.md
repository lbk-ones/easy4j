# 本地消息表

`ej-ltl-transactional` 将业务写入和消息入表放在同一 Spring JDBC 事务中。后台领取已提交消息，交给主题处理器。支持 H2、MySQL、PostgreSQL、Oracle、SQL Server 和 Db2。

## 接入

模块版本与 Easy4j 对齐，下例使用 `3.0.0`。

```xml
<dependency>
    <groupId>io.github.lbk-ones</groupId>
    <artifactId>ej-ltl-transactional</artifactId>
    <version>3.0.0</version>
</dependency>
```

```yaml
easy4j:
  ltl:
    enable: true
```

通过 Spring 代理调用事务方法。业务事务管理器与消息模块须共用主数据源 Bean，后台默认路由也须指向发件的实际数据库。

```java
@Transactional
public String place(Order order) {
    orm.save(order, Order.class);
    return localMessages.publish("order.created.v1", order.getOrderId(),
            Map.of("orderId", order.getOrderId(), "sku", order.getSku()));
}
```

`publish(topic, businessKey, payload)` 将负载转换为 JSON，返回稳定的消息 ID。主题区分大小写，长度为 1 至 255 个 Java 字符。业务键可空，最长 255 个 Java 字符，用于关联业务记录。可用四参数重载为单条消息指定重试次数。业务事务回滚时，业务记录和消息一起撤销。负载大小受数据库字段定义约束，Db2 默认使用 `CLOB(1048576)`。

每个主题注册一个 `LocalMessageHandler` Bean。用 `getContent()` 读取 JSON，`getMsgId()` 作幂等键。去重记录与消费写入同事务提交，外部调用传同一键。成功正常返回，失败抛异常。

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

- 多实例共表时，领取原子更新状态、次数和租约令牌。领取事务结束后才执行处理器。回执必须匹配当前令牌，消费成功但未回执时可能重复投递，跨实例或重试可能乱序。
- 租期应覆盖最长处理时间，到期可接管，迟到回执无效。同步节点时钟，表内时间使用 Unix 毫秒。
- 首次失败等待 `retry-delay`，之后翻倍至 `max-retry-delay`。默认共尝试四次，间隔 2、4、8 秒。最后一次领取后进程退出，租约到期转死信。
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

新表结构和显式发件 API 请从新库或空模式部署。关闭自动建表时先执行[对应方言脚本](src/main/resources/db/lt)，创建消息表和三个投递索引，启动时检查结构。

- `easy4j.ltl.initialize-schema=false` 仅关闭本模块建表，保留后台轮询。
- `easy4j.disabled.db.autoddl=true` 同时禁止轮询，仍可手动 `dispatchOnce()`。

## 运维

| 服务入口 | 用途 |
| --- | --- |
| `findById(id)` | 查询状态、尝试次数和失败原因 |
| `findDead(limit)` | 按失败更新时间查询有界数量的死信 |
| `retryDead(id)` | 修复原因后人工重投死信，保留原消息 ID 并重置尝试次数 |
| `purgeSentBefore(instant, limit)` | 分批删除早于指定时间的已投递记录 |

应用根据保留周期调用清理接口。查询死信时可使用消息 ID 和业务键关联业务记录。
