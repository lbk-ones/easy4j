# S3 全桶分片扫描与断点续扫

[可运行案例](../src/test/java/example/s3scan/)按对象键的顺序并行盘点当前对象数和总字节数。无需改名、迁移对象或约定目录结构，也不下载对象内容。已有四位十六进制目录的桶仍可选用文末的[前缀模式](#保留的前缀模式)。

**适用边界**　通用 S3 桶在整个盘点期间保持不变，包含中断到恢复之间的时间。此时所有区间完成后，每个键的统计结果恰好提交一次。网络重试、故障接管和分页越界可能再次读到同一条元数据，因此不能承诺每个键在网络上只返回一次。

## 任意键怎样划分

S3 通用桶按 [UTF-8 字节序](https://docs.aws.amazon.com/AmazonS3/latest/userguide/object-keys.html#object-key-sort-order)返回键。[ListObjectsV2](https://docs.aws.amazon.com/AmazonS3/latest/API/API_ListObjectsV2.html) 的 `StartAfter` 排除指定键。以切分点 `a`、`m` 为例，三个 Worker 可以同时从各自的起点开始。

| 分片 | 请求的 StartAfter | 归属范围 | 示例对象 |
| --- | --- | --- | --- |
| 0 | 不传 | 键 ≤ `a` | `003.csv`、`a` |
| 1 | `a` | `a` < 键 ≤ `m` | `a/1.jpg`、`m` |
| 2 | `m` | 键 > `m` | `z.txt`、`图片/春天.png` |

首尾没有外侧边界，每个内部边界只归左片。某个切分键不存在也不影响覆盖。服务端没有上界参数，某页可能返回下一片的键，[读取器](../src/test/java/example/s3scan/S3Pages.java)只累计本片内容，达到或越过上界就结束。每次请求最多读 1,000 条，后续页从已提交末键之后开始。键的大小写、空格、斜线、加号、百分号和 Unicode 原样保留。

目录桶不支持这套有序定位方式。对其他 S3 兼容服务，先验证其排序、编码和 `StartAfter` 语义。检测到重复、乱序或截断却无法推进的页面时，处理器报错并保留上次断点。

## 接入和运行

1. 参照[节点部署](../README.md#节点部署)启用中心和 Worker，连接同一注册中心和共享业务库。示例基于 Java 17、Easy4j 2.1.7、Quartz 2.5.2，使用 `ej-db-access` 建表和读写。
2. 将 [S3RangePlan](../src/test/java/example/s3scan/S3RangePlan.java)、[S3KeyOrder](../src/test/java/example/s3scan/S3KeyOrder.java)、[RangeProgress](../src/test/java/example/s3scan/RangeProgress.java)、[S3RangeScanHandler](../src/test/java/example/s3scan/S3RangeScanHandler.java) 和 [S3Pages](../src/test/java/example/s3scan/S3Pages.java) 放入应用共享源码。仅 Worker 的组件扫描和调度扫描覆盖该包，中心只创建计划并注册任务。
3. Worker 使用 MinIO 8.6.0 的受保护单页入口。本仓 `ej-schedule` 解析到 `com.squareup.okhttp3:okhttp:4.12.0`。若应用依赖树选中了缺少 `okhttp3.Callback` 的多平台包，请在 Worker 显式引入已验证的 OkHttp 4.12.0，或选用兼容的 JVM 构件后重跑测试。中心不加载存储客户端。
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

- **没有样本**时传入 `List.of()`，直接生成有序分界，覆盖全部键，无需预扫。冷启动按可打印 ASCII、其他基本平面字符和补充平面字符分配切分点。若键集中在相同开头，少数分片可能承担大部分工作。
- **有键样本**时，将第三个参数换成来自写入日志、业务索引或上轮清单的 `Iterable<String>`。规划端最多保留目标片数四倍的样本，排序后取分位点。样本缺失、过期只影响负载分布。重复分界会合并，以返回的实际片数为准。避免只拿桶首几页作样本。
- 每次盘点创建一个新编号，最长 64 位，首位为小写字母或数字，其余可包含点、短横线和下划线。示例一次计划支持 1 到 65,536 片，每 256 行批量写入，同一事务发布全部边界。插入失败整体回滚，已发布的编号禁止覆盖。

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

**桶一直有写入怎么办？** 多次 LIST 之间没有共用的快照。已经越过游标才写入的键可能遗漏，扫描前半程读到的对象之后也可能被删除。要求严格时间点结果时，应冻结写入、覆盖、删除及生命周期变更直到盘点完成，或改为读取业务侧固定版本的完整清单，按文件或行组分片并保存对应断点。[S3 Inventory](https://docs.aws.amazon.com/AmazonS3/latest/userguide/storage-inventory.html#storage-inventory-contents) 存在生成延迟和最终一致性，使用时只能对选定清单中的内容作保证。此案例使用实时 LIST，统计当前可见对象，不统计历史版本。

## 本地验证

```shell
mvn -pl :ej-schedule -am test "-Dtest=S3Scan*Test" "-Dsurefire.failIfNoSpecifiedTests=false"
```

[回环集成测试](../src/test/java/example/s3scan/S3ScanIntegrationTest.java)从控制台触发两个完整批次，第二次跳过已完成的区间。[恢复测试](../src/test/java/example/s3scan/S3ScanRecoveryTest.java)覆盖换节点、租约接管和计划回滚。测试使用真实 MinIO 签名与 XML 解析、模拟 S3 响应及 H2，无需访问云服务。

## 保留的前缀模式

如果所有键都符合 `data/0000/...` 到 `data/ffff/...` 的布局，额外引入 [S3ScanHandler](../src/test/java/example/s3scan/S3ScanHandler.java) 和 [ScanProgress](../src/test/java/example/s3scan/ScanProgress.java)。Worker 设置 `inventory.root=data/`，部署时调用 `S3ScanHandler.initializeSchema(dataSource)`，中心注册 `scheduler.scheduleJob(S3ScanHandler.job("prefix-001", "0 0 2 * * ?"))`。原任务 `inventory.s3` 仍使用 65,536 个目录和服务端续扫令牌，进度表为 `demo_s3_scan_progress`。此模式会忽略布局以外的键。
