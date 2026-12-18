# S3 全桶分片扫描与断点续扫

[示例](../src/test/java/io/github/lbkones/schedule/example/s3scan/)用 LIST 并行统计当前对象数和总字节，不下载内容。有四位十六进制目录可用[前缀模式](#保留的前缀模式)。

**通用桶在扫描与中断恢复期间须保持不变。** 所有区间完成后每个键只计一次。重试、接管或越界分页可能重复读取元数据。

## 任意键怎样划分

S3 通用桶按 [UTF-8 字节序](https://docs.aws.amazon.com/AmazonS3/latest/userguide/object-keys.html#object-key-sort-order)返回键。[ListObjectsV2](https://docs.aws.amazon.com/AmazonS3/latest/API/API_ListObjectsV2.html) 的 `StartAfter` 排除指定键。以切分点 `a`、`m` 为例，三个 Worker 可以同时从各自的起点开始。

| 分片 | 请求的 StartAfter | 归属范围 | 示例对象 |
| --- | --- | --- | --- |
| 0 | 不传 | 键 ≤ `a` | `003.csv`、`a` |
| 1 | `a` | `a` < 键 ≤ `m` | `a/1.jpg`、`m` |
| 2 | `m` | 键 > `m` | `z.txt`、`图片/春天.png` |

首尾无界，内部边界归左片，切分键可不存在。每页最多 1,000 条，下一页从已提交末键之后开始。服务端无上界参数，[读取器](../src/test/java/io/github/lbkones/schedule/example/s3scan/S3Pages.java)仅累计本片，达到或越过上界即停。保留大小写、空格、斜线、加号、百分号和 Unicode。

目录桶不支持。兼容服务先验证排序、编码和 `StartAfter`。重复、乱序或截断后无法推进时，报错并保留上次断点。

## 接入和运行

1. 参照[节点部署](../README.md#节点部署)启用中心和 Worker，连接同一注册中心和共享业务库。示例基于 Java 17、Easy4j 3.0.0、Quartz 2.5.2，使用 `ej-db-access` 建表和读写。
2. 将 [S3RangePlan](../src/test/java/io/github/lbkones/schedule/example/s3scan/S3RangePlan.java)、[S3KeyOrder](../src/test/java/io/github/lbkones/schedule/example/s3scan/S3KeyOrder.java)、[RangeProgress](../src/test/java/io/github/lbkones/schedule/example/s3scan/RangeProgress.java)、[S3RangeScanHandler](../src/test/java/io/github/lbkones/schedule/example/s3scan/S3RangeScanHandler.java) 和 [S3Pages](../src/test/java/io/github/lbkones/schedule/example/s3scan/S3Pages.java) 放入应用共享源码。仅 Worker 的组件扫描和调度扫描覆盖该包，中心只创建计划并注册任务。
3. Worker 引入 [ej-storage](../../ej-storage/README.md)，示例使用 MinIO 8.6.0 的受保护单页入口。模块提供 OkHttp 的 JVM 实现，调度中心无需存储客户端。
4. Worker 从环境读取 `AWS_ACCESS_KEY_ID`、`AWS_SECRET_ACCESS_KEY` 和可选的 `AWS_SESSION_TOKEN`，只需目标桶的列举权限。不要把凭据或对象键写入调度参数。断点表内的十六进制键可还原为明文，应限制访问权限。

Worker 的应用配置如下。整桶模式会扫描整个桶，`inventory.root` 仅在前缀模式生效。

```properties
easy4j.schedule.role=WORKER
easy4j.schedule.worker-threads=8
inventory.endpoint=${S3_ENDPOINT}
inventory.region=${S3_REGION}
inventory.bucket=${S3_BUCKET}
inventory.requests-per-second=50
```

中心先指定并发上限和成功历史采样间隔。业务表始终保存每一片的完整进度。

```properties
easy4j.schedule.role=CENTER
easy4j.schedule.shard-max-in-flight=64
easy4j.schedule.shard-history-sample=100
```

### 第一次盘点

部署时使用有建表权限的账号调用一次 `S3RangePlan.initializeSchema(dataSource)`。中心使用与 Worker 完全相同的端点、区域和桶名。下列代码中 `scheduler` 是注入的 `Easy4jScheduler`。

```java
var plan = new S3RangePlan(dataSource, endpoint, region, bucket);
String scanId = "inventory-001";
int count = plan.create(scanId, 65_536, List.of());
scheduler.scheduleJob(plan.job(scanId, "0 0 2 * * ?"));
```

- **无样本**用 `List.of()`，按可打印 ASCII、其他基本平面和补充平面字符分界，无需预扫。相同前缀过多可能造成负载倾斜。
- **有样本**传写入日志、业务索引或上轮清单的 `Iterable<String>`，避免只取桶首几页。最多保留目标片数四倍的样本，排序取分位点并合并重复边界。以返回片数为准。样本过期只影响负载。
- 每次用新编号，最长 64 位，以小写字母或数字开头，后续可含点、短横线和下划线。支持 1 至 65,536 片，每 256 行一批，同一事务发布，失败整体回滚，禁止覆盖。

### 停止、补跑和恢复

在「任务调度 → 任务定义」找到 `inventory.s3-range`，可手动触发全部或补跑指定编号。「分片批次 → 停止派发」只阻止后续片，已受理的片继续执行。需要长期停止时同时暂停周期计划。

**恢复沿用同一 scanId 和同一份计划。** 已有定义直接触发即可。中心重启后若需恢复内存调度，只重新构造 `S3RangePlan` 并调用 `scheduler.scheduleJob(plan.job("inventory-001", "0 0 2 * * ?"))`，跳过 `create`。示例每天北京时间 02:00 继续同一次盘点。新一轮盘点先发布新编号，再用新编号注册同一个任务键。

- Worker 领取分片前核对桶、分片总数和边界。运行中可以增减 Worker，不要在控制台修改已发布计划的分片数。
- 每片有 5 分钟租约，每次提交续约。失败时尝试立即释放，进程崩溃后等租约到期再触发接管。各节点需保持时钟同步。已完成的片直接返回，仍有有效租约的片拒绝并发领取。
- 每页用一条条件更新同时提交对象数、总字节、末键和完成状态。领取凭证与页版本必须同时匹配。旧 Worker 的迟到请求无法覆盖新结果。写库前中断会重读未提交页，写库后中断会从下一页继续。不要在 Handler 外包裹跨页长事务。
- 若扩展成逐对象写入，用稳定的业务唯一键防重，并将结果与断点放在同一数据库事务。调用外部服务时还要提供幂等键或事务消息。单靠统计断点无法保障外部副作用只发生一次。

## 验收与容量

通过 `ej-db-access` 的 `db.queryMapListBySql(sql, true, true, scanId)` 绑定完成标志和业务编号。只有 `planned = finished = shard_count` 时才把统计作为最终结果。空区间也应有完成行。

```sql
select shard_count, count(*) as planned,
       sum(case when completed = ? then 1 else 0 end) as finished,
       sum(object_count) as objects, sum(byte_count) as total_bytes
  from demo_s3_range_progress
 where scan_id = ?
 group by shard_count
```

100 亿个对象均匀分成 65,536 片，平均每片约 15.3 万个对象。满页估算约需 1,000 万次 LIST 和相近次数的进度提交。8 个 Worker 各限每秒 50 次，仅请求配额就约需 7 小时。实际还受分布、页面填充率、重试、网络和数据库影响。每个 Worker 最多并发 8 个请求，临时网络故障、429 和服务端错误至多尝试 4 次。中心 `easy4j.schedule.timeout-millis` 应覆盖最慢区间，中心超时不保证远端已经停止。

多次 LIST 无共同快照，游标之前的新键可能遗漏，已统计对象也可能被删除。严格盘点须冻结写入、覆盖、删除及生命周期变更，或对固定版本清单按文件或行组分片续扫。[S3 Inventory](https://docs.aws.amazon.com/AmazonS3/latest/userguide/storage-inventory.html#storage-inventory-contents) 有延迟且最终一致，只能保证选定清单内的结果。实时 LIST 不计历史版本。

## 本地验证

```shell
mvn -pl :ej-schedule -am test "-Dtest=S3Scan*Test" "-Dsurefire.failIfNoSpecifiedTests=false"
```

[回环集成测试](../src/test/java/io/github/lbkones/schedule/example/s3scan/S3ScanIntegrationTest.java)从控制台触发两个完整批次，第二次跳过已完成的区间。[恢复测试](../src/test/java/io/github/lbkones/schedule/example/s3scan/S3ScanRecoveryTest.java)覆盖换节点、租约接管和计划回滚。测试使用真实 MinIO 签名与 XML 解析、模拟 S3 响应及 H2，无需访问云服务。

## 保留的前缀模式

如果所有键都符合 `data/0000/...` 到 `data/ffff/...` 的布局，额外引入 [S3ScanHandler](../src/test/java/io/github/lbkones/schedule/example/s3scan/S3ScanHandler.java) 和 [ScanProgress](../src/test/java/io/github/lbkones/schedule/example/s3scan/ScanProgress.java)。Worker 设置 `inventory.root=data/`，部署时调用 `S3ScanHandler.initializeSchema(dataSource)`，中心注册 `scheduler.scheduleJob(S3ScanHandler.job("prefix-001", "0 0 2 * * ?"))`。原任务 `inventory.s3` 仍使用 65,536 个目录和服务端续扫令牌，进度表为 `demo_s3_scan_progress`。此模式会忽略布局以外的键。
