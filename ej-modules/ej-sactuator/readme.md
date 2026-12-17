# Micrometer 指标速查

先按现象选指标，再对比同一时间段和实例。指标是否可用取决于组件、绑定器和统计配置。

| 现象 | 先看 | 再查 |
| --- | --- | --- |
| 请求变慢 | `http.server.requests` 的请求量、耗时，按 URI 和状态码分组 | P95 与 GC 暂停、队列积压是否同步上升 |
| 启动变慢 | `application.started.time` 启动耗时、`application.ready.time` 就绪耗时 | 两者差值与预热工作 |
| 实例重启 | `process.start.time` 启动时间、`process.uptime` 运行时长 | `logback.events` 按级别统计的错误数 |
| CPU 紧张 | `process.cpu.usage` 进程占用、`system.cpu.usage` 系统占用（0～1） | `system.cpu.count` 可用处理器数 |
| 磁盘告警 | `disk.free` 剩余、`disk.total` 总字节数 | 使用率与剩余空间趋势 |

## JVM

| 指标 | 用途 |
| --- | --- |
| `jvm.memory.used`、`jvm.memory.committed`、`jvm.memory.max` | 分内存区比较已用、已提交和上限（字节） |
| `jvm.memory.usage.after.gc` | GC 后内存使用率 |
| `jvm.gc.live.data.size`、`jvm.gc.max.data.size` | 对比存活数据量与容量上限 |
| `jvm.gc.memory.allocated`、`jvm.gc.memory.promoted` | 分配与晋升老年代的字节数，关注增长速率 |
| `jvm.gc.overhead`、`jvm.gc.pause` | GC 时间占比和暂停耗时，排查长尾延迟 |
| `jvm.buffer.count`、`jvm.buffer.memory.used`、`jvm.buffer.total.capacity` | 缓冲区数量、已用字节和总容量 |
| `jvm.classes.loaded`、`jvm.classes.unloaded` | 当前加载数与累计卸载数，排查类加载器泄漏 |
| `jvm.threads.live`、`jvm.threads.daemon`、`jvm.threads.peak` | 存活线程总数、守护线程数、存活峰值 |
| `jvm.threads.states` | 分状态查看线程数，关注持续增长的 BLOCKED 与 WAITING |

## 线程池、缓存和会话

| 指标 | 用途 |
| --- | --- |
| `executor.active`、`executor.completed` | 执行中的线程数与已完成的任务数 |
| `executor.pool.size`、`executor.pool.core`、`executor.pool.max` | 对比当前、核心和最大线程数 |
| `executor.queued`、`executor.queue.remaining` | 排队任务数和剩余容量，队列接近满时检查拒绝策略 |
| `cache.gets` | 按 hit 与 miss 分组，命中率为命中数除以总读取数 |
| `cache.puts`、`cache.size` | 写入次数和当前条目数 |
| `cache.evictions`、`cache.eviction.weight` | 淘汰次数和权重，结合命中率检查缓存容量 |
| `tomcat.sessions.active.current`、`tomcat.sessions.active.max` | 当前活跃会话数和历史峰值 |
| `tomcat.sessions.alive.max` | 最长会话存活时间 |
| `tomcat.sessions.created`、`tomcat.sessions.expired` | 创建和过期总数，比较增长速率 |
| `tomcat.sessions.rejected` | 被拒绝的会话数，非零时排查上限与多余会话 |
