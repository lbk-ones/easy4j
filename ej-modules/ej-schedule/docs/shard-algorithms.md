# 分片算法选用

`shard` 即 `io.github.lbkones.schedule.ShardInfo`。注解任务用 `ShardInfo.current(context)`，处理器用 `task.getShardInfo()`。编号从 0 开始，默认 1 片，最大 16,777,216，与 Worker 数量、地址及批次号无关。

| 数据布局 | 业务入口 | 适用条件 |
| --- | --- | --- |
| 数值主键 | `shard.matches(id)` | 主键分布较均匀，分片数相对稳定 |
| 字符串业务键 | `shard.matches(orderNo)` | 同一订单、租户等要落到同一片 |
| 分片数会调整的键 | `shard.matchesConsistent(id)` 或 `shard.matchesConsistent(orderNo)` | 希望扩容时尽量保留原有归属 |
| 连续的整数或时间戳区间 | `shard.range(start, end)` | 有范围索引，可直接查询当前区间 |
| 小写十六进制对象键 | `shard.hexPrefix()` | 每个键都以足够长的十六进制字符串开头，分片数为 16 的幂 |

## 避免重复扫描

在查询阶段限制范围，避免每片全表扫描后才用 `matches` 过滤。片数固定时可在写入时建立分片编号索引，用 `shard.shardIndex()` 查询。

- 数值键取模使用 `Math.floorMod(id, count)`，负数也返回非负编号。字符串键先调用 `ShardInfo.hashKey(orderNo)`，原文按 UTF-8 计算 SHA-256，摘要前八字节按小端序解释为有符号长整数。保留大小写和空白，不接受 `null`。
- 一致性哈希可直接用 `ShardInfo.consistentIndex(key, count)` 求编号，字符串先转为上述数值键。按 [Lamping 和 Veach 的跳跃一致性哈希算法](https://arxiv.org/abs/1406.2294) 从尾部增加分片时，变化的键只会转入新增片。已存储编号的数据仍需由业务迁移，调整分片数前应协调写入、旧批次和新批次的切换。

## 连续区间

触发前统一冻结上下界，按 `[range.startInclusive(), range.endExclusive())` 查询。`shard.range(100, 110)` 分三片得到 `[100, 104)`、`[104, 107)`、`[107, 110)`。`range.isEmpty()` 时跳过。均分数值宽度不保证行数均衡。

## 对象键前缀

无固定前缀用[全桶扫描](s3-scan.md)。按 UTF-8 字节序划分左开右闭区间，`StartAfter` 定位起点或已提交末键。样本仅调整负载，扫描期间保持对象不变。

以 S3 对象键 `reports/0af9…` 为例，256 片中的编号 10 返回 `0a`。该片按 `"reports/" + shard.hexPrefix()` 构造列举前缀，在本片内继续分页。总数 1 返回空字符串，最大总数对应 `000000` 到 `ffffff`。若键包含大写十六进制、非十六进制字符或长度不足，先统一键布局或单独处理这些对象，避免遗漏。
