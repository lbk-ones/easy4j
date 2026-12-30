# ej-console

引入模块，显式启用并设置控制台账户。

```xml
<dependency>
    <groupId>io.github.lbk-ones</groupId>
    <artifactId>ej-console</artifactId>
</dependency>
```

```yaml
easy4j:
  console:
    enabled: true
    username: ${CONSOLE_USERNAME}
    password: ${CONSOLE_PASSWORD}
    max-page-size: 200
```

访问 `应用地址/context-path/e4j/console/`。页面与接口使用同一 HTTP Basic 凭据，修改后重启。独立 Servlet 不自动继承 Spring MVC 登录与角色。使用 HTTPS 或可信反向代理，凭据仅限获授权人员。

## 页面与权限

未安装或未启用的组件显示不可用。下列查询只读。

| 页面 | 查询范围与限制 |
| --- | --- |
| 请求与操作日志 | 依赖现有库表，按时间和状态查列表、详情。请求按 Trace ID、标签精确匹配，操作按模块、动作、操作人、业务主键匹配。详情可能含业务数据 |
| 幂等与锁 | 当前数据库幂等键摘要与锁记录，受 `max-page-size` 和 200 条双重限制。不含 Redis 记录或历史拒绝次数 |
| RPC | JDBC 注册库最近快照，最多 200 条。按注册键、节点类型和更新时间核实，心跳状态结合服务配置判断。[微服务 RPC 监控](../ej-rpc-monitor/README.md)另开页面查看实例和调用趋势 |
| [Redis](../ej-redis/README.md#控制台-redis-监控) | PING 连接状态、权限允许的 INFO 快照、实例与业务缓存趋势 |
| 数据源和指标 | 动态路由标识与类型，不显示凭据。系统快照和 Micrometer 指标按名称筛选、翻页，只有 id 标签显示值 |
| 权限与迁移 | 数据库用户和会话的非敏感字段、Flyway 迁移信息。仅展示数据库会话，不列出 JVM 内存和 Redis 中的会话。不能修改用户、注销会话或执行迁移 |

「开发工具 → 内网工具集」在浏览器内处理 SQL、JSON、XML、日志、PDF 等。引入 [ej-initializr](../ej-initializr/README.md) 后，可在「初始化项目」预览配置、下载 Maven 工程 ZIP。两个入口均另开标签页。

## 文件存储管理

在同一应用引入 [ej-storage](../ej-storage/README.md)，配置主库与存储实例，保留 `easy4j.storage.metadata-enabled=true`。下面用两个独立目录演示实例切换。

```properties
easy4j.storage.url=local:${user.dir}/.easy4j-storage
easy4j.storage.locations.archive=local:${user.dir}/.easy4j-archive
```

从「运维管理 → 文件存储管理」进入 `/e4j/console/index.html#/storage`。在 `default` 和 `archive` 间切换，按文件名搜索。只列出托管文件，直接写入桶或目录的对象不在此处显示。

![文件存储管理](docs/storage.png)

- **上传**　可多选，按顺序流式提交。同名文件分别生成独立编号。默认私有，选择公开后可复制固定访问地址，任何持有该地址的人都能读取。
- **预览与下载**　支持常见图片、PDF、音视频及文本。文本最多 1 MiB，其他预览最多 32 MiB。HTML、SVG 和 XML 按纯文本显示。下载不受预览上限限制。
- **删除**　移除文件和元数据，已有引用会失效。后端删除失败时，恢复存储后在「待清理」条目上重试。

控制台账号可读写所有已配置实例中的托管文件，包括私有文件和应用图标。删除前请核对业务引用。仅向可信管理员开放控制台，上传大小可在反向代理限制。

## 控制台文案

修改 `easy4j.console.appearance` 后重启应用并刷新页面。

```yaml
easy4j:
  console:
    appearance:
      brand-name: 订单平台
      brand-subtitle: 生产环境
      home-eyebrow: OPERATIONS
      home-title: 订单运维中心
      home-description: 查看订单服务状态和运维工具。
      footer-text: 平台运维团队
```

| 配置键 | 展示位置 | 默认值 |
| --- | --- | --- |
| `brand-name` | 顶部图标右侧的品牌名 | `Easy4j` |
| `brand-subtitle` | 顶部品牌名旁的小字 | `运维工作台` |
| `home-eyebrow` | 首页主标题上方的小字 | `EASY4J CONSOLE` |
| `home-title` | 首页主标题 | `运维工作台` |
| `home-description` | 首页主标题下方的说明 | `应用运行状态与开发工具，一处掌握。` |
| `footer-text` | 首页卡片下方的页脚 | 空字符串 |

将字段设为 `""` 可隐藏对应文字。各字段均按纯文本显示。使用 `application.properties` 时，例如 `easy4j.console.appearance.home-title=订单运维中心`。

## 任务调度

在调度中心启用此模块与 [ej-schedule](../ej-schedule/README.md)。单机默认角色 `CENTER`，`WORKER` 只接收执行请求。中心按 `easy4j.schedule.register-type` 查询节点，默认 `JDBC`，可[切换到 Nacos](../ej-schedule/README.md#切换-worker-注册中心)。

### 查看分发和执行结果

| 页面 | 操作与统计口径 |
| --- | --- |
| 任务定义 | 展示当前任务分组、执行入口、分片数、并发与恢复设置。开启分发时显示实际生效的 Handler 名，点击「历史」自动按 `分组.实际任务名` 查询。 |
| 分片批次 | 每 3 秒刷新当前调度中心执行中和最近结束的批次。按任务、批次 ID、Handler 搜索或按状态筛选。支持查看进度、吞吐、重试、在途分片、自适应并发上限、可用节点及失败、拒绝、超时和未派发数量。展开行可查看最近错误。 |
| 执行仪表盘 | 选择最近 1 小时、24 小时、7 天或 30 天。按分发时间汇总当前命名空间中所有已入库的本地和远程执行。成功占比以全部执行为分母，平均耗时只统计有执行耗时的流水。点击状态或执行量前 20 名中的 Handler 可按相同时间段查历史。 |
| 执行历史 | 默认从最近 24 小时开始查询。可按分发时间、任务定义 ID、批次 ID、Handler、工作节点 ID、执行状态精确筛选，时间包含起点、排除终点。列表按分发时间倒序，每页最多 20 条，同时受 `easy4j.console.max-page-size` 限制。点击「明细与日志」查看接收和结束时间、执行耗时、参数与日志。 |
| 工作节点 | 按节点 ID、地址或 Handler 搜索。每 10 秒刷新在线节点，压力为活动任务数除以并发上限。完成数包含失败，均为本次节点启动后的累计值。点击「历史」追踪此节点的执行记录。 |
| 本机指标 | 显示当前进程计数器与计时器的开始次数、异常次数和耗时。趋势图在页面打开期间保留最近 120 个样本。 |

中心异步写入历史，刚完成的任务可稍后刷新。丢弃事件数按进程启动以来累计，不随筛选变化。参数和日志可能含敏感信息。

### 管理分片

1. 在「任务定义」修改分片数（1 至 16777216，1 关闭）。仅限 Easy4j 管理、可无触发器保留且执行后不写回数据的定义。下次触发生效，重启可能按注解重置。
2. 业务按从 0 开始的编号及总数切分，避免重复处理。大批次先评估负载、耗时和存储。`easy4j.schedule.shard-history-sample` 指定历史采样间隔，默认逐片，失败终态仍记录。仪表盘只计已入库流水。
3. 「分片批次」取自当前进程内存，重启清空。进度 = 已结束 / 计划数，含成功、失败、拒绝与超时，不含未派发。「停止派发」仅阻止本批新片，继续等待在途结果。
4. 点击「同批历史」查询该批次已入库的分片明细，跨天执行也可查看。在「执行历史」点击「查看同批」，可临时移除时间、节点和状态筛选。点「返回查询结果」恢复之前的条件和页码。
5. 「手动触发」默认执行全部分片。补跑前先核对原批次的分片总数与当前设置一致，再选择「仅补跑单片」，输入对应编号和原业务参数。补跑会生成计划数为 1 的新批次，请确保业务支持幂等。

### 控制分发与清理

- 工作节点的「暂停分发」会停止向该节点的所有 Handler 派发新任务。节点保持心跳，在途任务继续执行。「恢复分发」后可再次被选中。停发策略跟随节点 ID，重启后复用原 ID 仍会生效。全部节点停发时应留意中心的本地执行策略。
- 中心配置 `easy4j.schedule.retention-days`，默认 30 天，非正数关闭定时与手动清理。「执行历史」中的「清理过期明细」要求确认，按服务端当前保留策略清理本命名空间内结束时间早于保留期的所有流水及日志，保留运行中的任务。页面筛选条件不限制清理范围。

### 触发和中断

触发器定义展示 Cron 与时区、固定间隔、初始化延时、状态、上次和下次触发时间。选择触发器可查看按 Quartz 规则计算的后续 16 个计划点，暂停和错过触发会影响实际执行。

- 手动触发可传 JSON 对象，如 `{"date":"2026-12-16"}`。同名键仅覆盖本次默认值。Handler 用 `TaskContext.getParameters()`，本地任务用 `JobExecutionContext#getMergedJobDataMap()`。
- Cron 修改立即生效，重启可能按注解重置。显式指定 `delay`（包括 0）的固定间隔触发器不能改用 Cron。
- 进行中任务展示当前 JVM 内的执行。取消只向选中的触发实例发送中断。方法级任务需要响应线程中断，类任务需实现 Quartz `InterruptableJob`。

## 前端开发

在 `frontend` 运行 `npm ci` 安装依赖，`npm run dev` 启动开发服务器（API 代理默认指向本机 9088），`npm run build` 生成内嵌资源。
