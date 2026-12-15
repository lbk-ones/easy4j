# 分片算法选用

在注解任务中使用 `ShardInfo.current(context)`，在具名处理器中使用 `task.getShardInfo()`。下文用 `shard` 表示拿到的 `easy4j.infra.schedule.ShardInfo`。分片编号从 0 开始，总数默认 1，最大 16,777,216。业务选择数据的规则与 Worker 的数量、地址和批次号无关。

| 数据布局 | 业务入口 | 适用条件 |
| --- | --- | --- |
| 数值主键 | `shard.matches(id)` | 主键分布较均匀，分片数相对稳定 |
| 字符串业务键 | `shard.matches(orderNo)` | 同一订单、租户等要落到同一片 |
| 分片数会调整的键 | `shard.matchesConsistent(id)` 或 `shard.matchesConsistent(orderNo)` | 希望扩容时尽量保留原有归属 |
| 连续的整数或时间戳区间 | `shard.range(start, end)` | 有范围索引，可直接查询当前区间 |
| 小写十六进制对象键 | `shard.hexPrefix()` | 每个键都以足够长的十六进制字符串开头，分片数为 16 的幂 |

## 避免重复扫描

分片多时，优先在查询阶段缩小数据范围。若每个分片都全量读取后调用 `matches`，总读取量会随片数成倍增加。固定分片数的任务可以写入时计算并索引目标编号，查询时用 `shard.shardIndex()` 精确匹配。

- 数值键取模使用 `Math.floorMod(id, count)`，负数也返回非负编号。字符串键先调用 `ShardInfo.hashKey(orderNo)`，原文按 UTF-8 计算 SHA-256，摘要前八字节按小端序解释为有符号长整数。保留大小写和空白，不接受 `null`。
- 一致性哈希可直接用 `ShardInfo.consistentIndex(key, count)` 求编号，字符串先转为上述数值键。按 [Lamping 和 Veach 的跳跃一致性哈希算法](https://arxiv.org/abs/1406.2294) 从尾部增加分片时，变化的键只会转入新增片。已存储编号的数据仍需由业务迁移，调整分片数前应协调写入、旧批次和新批次的切换。

## 连续区间

所有分片使用同一对左闭右开边界，建议在触发前冻结上界。将 `shard.range(100, 110)` 分为三片会依次得到 `[100, 104)`、`[104, 107)` 和 `[107, 110)`。执行范围查询时取 `range.startInclusive()` 和 `range.endExclusive()`，使用大于等于下界、小于上界的条件。若 `range.isEmpty()` 返回真，可直接跳过。区间按数值宽度均分，数据稀疏时各片的行数仍可能不同。

## 对象键前缀

对象键没有固定前缀时，使用[全桶区间扫描](s3-scan.md)。按 UTF-8 字节序一次性划定相邻的左开右闭区间，以 `StartAfter` 定位本片起点及上次已提交的末键。样本只用来分配工作量，整桶覆盖依靠首尾无界和分界键的唯一归属。扫描期间应保持对象集合不变。

以 S3 对象键 `reports/0af9…` 为例，256 片中的编号 10 返回 `0a`。该片按 `"reports/" + shard.hexPrefix()` 构造列举前缀，在本片内继续分页。总数 1 返回空字符串，最大总数对应 `000000` 到 `ffffff`。若键包含大写十六进制、非十六进制字符或长度不足，先统一键布局或单独处理这些对象，避免遗漏。
