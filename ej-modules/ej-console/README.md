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

## QRTZ任务调度

同一应用启用 `ej-console` 和 `ej-quartz` 后，可在首页进入 QRTZ任务调度。任务定义展示执行类、目标方法、同键串行和恢复设置。触发器定义展示 Cron 与时区、固定间隔、状态、上次和下次触发时间。选择触发器可查看按 Quartz 规则计算的后续 16 个计划点，暂停和错过触发会影响实际执行。

- 在任务定义中手动触发时可提交 JSON 对象。任务通过 `JobExecutionContext#getMergedJobDataMap()` 读取本次参数。修改 Cron 立即应用到选中的触发器，应用重启时的注解注册刷新可能重新应用配置。
- 进行中任务展示当前 JVM 内的执行。取消只向选中的触发实例发送中断。方法级任务需要响应线程中断，类任务需实现 Quartz `InterruptableJob`。
- 指标图接入现有计数器和计时器，显示本进程的开始次数、异常次数和耗时。趋势图从页面打开时采样并在页面内保留最近 120 个样本。

## 前端开发

前端源码位于 frontend 目录。执行 npm ci 安装依赖，执行 npm run dev 启动开发服务器，执行 npm run build 生成内嵌静态资源。开发服务器的 API 代理默认连接本机 9088 端口。
