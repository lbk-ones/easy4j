# 分片执行

## 分片调度与单片补跑

先核对实际构件已提供 `easy4j.infra.schedule.ShardInfo` 及所用方法。同一批数据按稳定主键划分时用 `@Easy4jSchedule(shardCount = 4, ...)` 或动态 Handler 定义的 `JobInfo.setShardCount(4)`。当前源码范围 1 到 16,777,216，默认 1。升级所有中心、Worker 和控制台后再提高上限。需要独立任务键、时间和业务参数时，继续按下节创建子任务。

- 编号从 0 开始。原类或方法读取 `ShardInfo.current(context)`，具名 Handler 读取 `task.getShardInfo()`。可以用 `shard.matches(id)` 选择属于本片的数值键，或按 `shard.shardIndex()`、`shard.shardCount()` 在数据源侧划分范围。普通任务为 0 号、共 1 片。业务必须实现筛选，检查中心回退路径也遵守同一规则，避免重复处理全量数据。无参 Handler 不能执行多片。
- 按[数据布局选择算法](../../../../ej-modules/ej-schedule/docs/shard-algorithms.md)。数值和字符串可用 `matches`，扩容时希望减少迁移可用 `matchesConsistent`，有范围索引时优先 `range(start, end)` 左闭右开，十六进制前缀使用 `hexPrefix()`，要求分片总数是 16 的幂。大批次应直接缩小源端查询范围，避免反复全量读取。
- 本机按编号依次执行，远程按容量并行。用注解 `allowConcurrent = false` 或动态处理器 `job.setAllowConcurrent(false)` 防止同键批次重叠，默认允许并发。各片流水独立，共享批次号。多分片不响应整批立即重试，部分受理后不自动重排。超时后远端可能仍在执行，补跑前先核对业务结果并做好幂等。
- 中心配置前缀为 `easy4j.schedule.`。每批在途上限 `shard-max-in-flight` 默认 128，仅确认未受理时额外重试 `shard-retry-limit` 次，默认 3 次，退避基准 `shard-retry-delay-millis` 默认 100 毫秒。连续未成功 `shard-failure-threshold` 默认 32 片后停止新派发，设 0 关闭保护。`shard-history-sample` 默认 1，可调大以降低成功流水写入量，单片补跑和失败终态仍提交。
- 「分片批次」可查看本中心的完整计数并停止后续派发，已受理的片继续收尾。最近 100 条结束记录仅存内存。长时间运行的任务用业务编号和分片编号保存断点，避免依赖历史采样或内存进度续扫。
- S3 通用桶没有固定前缀时，参考[全桶分片扫描与断点续扫](../../../../ej-modules/ej-schedule/docs/s3-scan.md)。示例 `S3RangePlan` 按 UTF-8 字节序发布左开右闭的区间，`StartAfter` 从已提交末键之后继续。恢复时沿用原业务编号、计划与片数。只有固定对象集合才能保证全桶统计不重不漏，失败重试可能重读页面。持续写入且要求同一时点结果时，应改用固定版本完整清单。仅在对象布局确实为四位小写十六进制目录时才使用原前缀案例。
- 在「任务调度」点击分片数修改设置，1 表示关闭。新设置影响后续触发，重启刷新或重新注册可能覆盖。执行历史可查看同批分片。在手动触发中选单片会生成新批次，使用当前定义和本次传参，请核对原分片总数、数据范围及参数。参见[分片示例与限制](../../../../ej-modules/ej-schedule/README.md#分片执行与控制台管理)。
