# ej-console

`ej-console` 将运维查询页面嵌入当前 Spring Boot 应用。引入模块后，通过配置显式启用，并设置访问凭据。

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

```properties
easy4j.console.enabled=true
easy4j.console.username=${CONSOLE_USERNAME}
easy4j.console.password=${CONSOLE_PASSWORD}
easy4j.console.max-page-size=200
```

访问 `应用地址/context-path/e4j/console/`。页面和接口使用同一组 HTTP Basic 认证凭据。建议通过 HTTPS 或受信任的反向代理访问。服务启动后修改凭据需要重启应用。

点击首页「开发工具」中的「内网工具集」，会在新标签页打开 SQL、JSON、XML、日志、PDF 等工具。工具页面随控制台部署，输入内容由浏览器处理。

请求日志和操作日志提供列表、详情、时间范围及状态筛选。请求日志支持 Trace ID、标签精确查询，操作日志支持模块、动作、操作人和业务主键精确查询。幂等页面显示数据库当前记录的键摘要，数据库锁页面显示当前锁记录，两者最多读取 `max-page-size` 条且不超过 200 条。RPC 页面通过已配置的 JDBC 注册库连接查看最多 200 条注册数据，展示注册键、节点类型及更新时间。Redis 页面检测当前应用连接的 PING 状态，并在权限允许时读取内存、客户端、命中、未命中和淘汰累计值。

当相关模块没有安装或组件没有启用时，页面会显示不可用。数据库幂等记录不能代表 Redis 存储或历史拒绝次数。RPC 页面展示注册快照，节点心跳状态需要进一步结合服务配置判断。Redis 页面暂未提供命中率趋势或各节点详情。

首页的「微服务 RPC 监控」在新标签页打开实例和调用趋势界面，并沿用控制台认证。采集、数据库及保留设置见 [RPC 监控配置](../ej-rpc-monitor/README.md)。

需要从首页「初始化项目」新建 Maven 工程时，在当前应用手动引入 [ej-initializr](../ej-initializr/README.md)。工具在新标签页打开，沿用控制台账号和上下文路径，支持模板选择、配置预览和 ZIP 下载。未引入时入口显示为未启用。

数据源管理展示已启用的动态路由数据源标识与类型，不显示连接凭据。指标管理展示系统指标快照和 Micrometer 注册表中的指标，支持名称筛选和翻页，id 标签显示其值，其他标签只显示名称。权限管理展示数据库用户及数据库会话的非敏感字段，Redis 会话策略当前不提供会话列表。Flyway 页面展示已启用的迁移信息。以上页面目前提供只读查询，不支持修改用户、注销会话或执行迁移。

日志与操作日志依赖应用已有的数据源与表。控制台使用独立 Servlet，未自动接入应用现有的 Spring MVC 登录与角色权限。请求日志和操作日志的详情可能含业务数据，应只向受授权人员开放凭据。

## 控制台文案

在应用配置的 `easy4j.console.appearance` 下可以分别覆盖顶部和首页的文字。修改应用配置后重新启动应用并刷新控制台页面。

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

在调度中心应用启用 `ej-console` 和 [ej-schedule](../ej-schedule/README.md)，从首页进入「任务调度」。单机应用也使用默认的 `CENTER` 角色。独立的 `WORKER` 只接收执行请求，统一在中心查看分发与历史。工作节点从 `easy4j.schedule.register-type` 指定的注册中心读取，默认 `JDBC`，也可[切换到 Nacos](../ej-schedule/README.md#切换-worker-注册中心)。

### 查看分发和执行结果

| 页面 | 操作与统计口径 |
| --- | --- |
| 任务定义 | 展示当前任务分组、执行入口、并发与恢复设置。开启分发时显示实际生效的 Handler 名，点击「历史」自动按 `分组.实际任务名` 查询。 |
| 执行仪表盘 | 选择最近 1 小时、24 小时、7 天或 30 天。按分发时间汇总当前命名空间中所有已入库的本地和远程执行。成功占比以全部执行为分母，平均耗时只统计有执行耗时的流水。点击状态或执行量前 20 名中的 Handler 可按相同时间段查历史。 |
| 执行历史 | 默认从最近 24 小时开始查询。可按分发时间、任务定义 ID、Handler、工作节点 ID、执行状态精确筛选，时间包含起点、排除终点。列表按分发时间倒序，每页最多 20 条，同时受 `easy4j.console.max-page-size` 限制。点击「明细与日志」查看接收和结束时间、执行耗时、参数与日志。 |
| 工作节点 | 按节点 ID、地址或 Handler 搜索。每 10 秒刷新在线节点，压力为活动任务数除以并发上限。完成数包含失败，均为本次节点启动后的累计值。点击「历史」追踪此节点的执行记录。 |
| 本机指标 | 显示当前进程计数器与计时器的开始次数、异常次数和耗时。趋势图在页面打开期间保留最近 120 个样本。 |

执行历史需要中心提供可用的数据库存储。历史异步写入，刚完成时可以稍后刷新。仪表盘如提示丢弃事件，计数是当前中心进程自启动以来的累计值，独立于时间筛选。业务参数和日志可能包含敏感信息，只向获授权的运维人员开放控制台凭据。

### 控制分发与清理

- 工作节点的「暂停分发」会停止向该节点的所有 Handler 派发新任务。节点保持心跳，在途任务继续执行。「恢复分发」后可再次被选中。停发策略跟随节点 ID，重启后复用原 ID 仍会生效。全部节点停发时应留意中心的本地执行策略。
- 中心配置 `easy4j.schedule.retention-days`，默认 30 天，非正数关闭定时与手动清理。「执行历史」中的「清理过期明细」要求确认，按服务端当前保留策略清理本命名空间内结束时间早于保留期的所有流水及日志，保留运行中的任务。页面筛选条件不限制清理范围。

### 触发和中断

触发器定义展示 Cron 与时区、固定间隔、初始化延时、状态、上次和下次触发时间。选择触发器可查看按 Quartz 规则计算的后续 16 个计划点，暂停和错过触发会影响实际执行。

- 在任务定义中手动触发时可提交 JSON 对象，例如 `{"date":"2026-12-16"}`。同名键仅覆盖本次触发的默认值。具名 Handler 通过 `TaskContext.getParameters()` 读取合并结果。本地 Quartz 任务通过 `JobExecutionContext#getMergedJobDataMap()` 读取本次参数。修改 Cron 立即应用到选中的触发器，应用重启时的注解注册刷新可能重新应用配置。显式声明初始化延时 `delay` 的固定间隔触发器不能改用 Cron，包括 `delay = 0`。
- 进行中任务展示当前 JVM 内的执行。取消只向选中的触发实例发送中断。方法级任务需要响应线程中断，类任务需实现 Quartz `InterruptableJob`。

## 前端开发

前端源码位于 frontend 目录。执行 npm ci 安装依赖，执行 npm run dev 启动开发服务器，执行 npm run build 生成内嵌静态资源。开发服务器的 API 代理默认连接本机 9088 端口。
