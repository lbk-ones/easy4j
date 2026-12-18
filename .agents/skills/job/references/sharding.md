# 分片执行

## 分片调度与单片补跑

先核对构件支持 `io.github.lbkones.schedule.ShardInfo` 及所用方法。同批数据按稳定主键分片，用 `@Easy4jSchedule(shardCount = 4, ...)` 或 `JobInfo.setShardCount(4)`。片数 1～16,777,216，默认 1（关闭），提高上限前升级全部中心、Worker 和控制台。独立任务键、时间或参数用[子任务](dynamic.md#在中心动态拆分和加载任务)。

**筛选数据**。类或方法用 `ShardInfo.current(context)`，Handler 用 `task.getShardInfo()`。无参 Handler 不支持多片。编号从 0 起，用 `shard.shardIndex()`、`shard.shardCount()` 限定源端查询范围。中心回退也须筛选，避免每片处理全量。

| [数据布局](../../../../ej-modules/ej-schedule/docs/shard-algorithms.md) | 选用方法 |
| --- | --- |
| 数值或字符串键 | `shard.matches(id)`，扩容减少迁移用 `matchesConsistent` |
| 范围索引 | `range(start, end)` 左闭右开 |
| 十六进制前缀 | `hexPrefix()`，片数须为 16 的幂 |

**控制并发**。本机按编号串行，远程按容量并行。默认允许同键批次重叠，设 `allowConcurrent=false` 或 `job.setAllowConcurrent(false)` 可禁止。各片独立记流水，共享批次号。多片禁整批立即重试，部分受理后不自动重排。

| 中心配置（`easy4j.schedule.`） | 默认值 | 用途 |
| --- | ---: | --- |
| `shard-max-in-flight` | 128 | 每批在途上限 |
| `shard-retry-limit` | 3 | 仅确认未受理时额外重试次数 |
| `shard-retry-delay-millis` | 100 | 退避基准，毫秒 |
| `shard-failure-threshold` | 32 | 连续未成功达到此片数停派，0 关闭 |
| `shard-history-sample` | 1 | 调大减少成功流水，失败终态和单片补跑仍记 |

**[控制台补跑](../../../../ej-modules/ej-schedule/README.md#分片执行与控制台管理)**。在「任务调度」点片数修改后续触发，重启刷新或重新注册可覆盖。「分片批次」显示本中心完整计数，停派不影响已受理片。最近 100 条结束记录仅存内存。

超时后远端可能仍在执行。先查同批历史、业务结果和幂等性。手动触发单片会按当前定义和本次参数生成新批次，须核对原片数、范围和参数。

**[S3 断点续扫](../../../../ej-modules/ej-schedule/docs/s3-scan.md)**。长任务按业务编号和片号存断点，勿依赖历史采样或内存进度。无固定前缀的通用桶用 `S3RangePlan` 按 UTF-8 字节序划分左开右闭区间，保留原业务编号、计划和片数，以 `StartAfter` 从已提交末键后续扫。重试可能重读页面。仅固定对象集可保证不重不漏，持续写入要同一时点统计须用固定版本完整清单。前缀案例仅适用四位小写十六进制目录。
