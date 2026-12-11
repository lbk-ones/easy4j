# 微服务 RPC 监控

`ej-rpc-monitor` 提供内嵌监控页面和只读查询后台，可以随 `ej-console` 单独部署。首页的「微服务 RPC 监控」在新标签页打开，页面和查询接口共用控制台认证。指标由 [ej-rpc 采集与写入](../ej-rpc/readme.md#rpc-指标采集与存储)。

## 前端

监控后台使用 React、TypeScript、Ant Design、React Router 和 Vite，样式使用 Less 与 UnoCSS。

- **监控分析**包含「监控总览」和「调用趋势」，分别查看服务端概况与按服务、实例、口径和时段筛选的趋势。
- **服务资源**包含「实例列表」，从实例详情可直接打开该实例的服务端趋势。

在 `ej-modules/ej-rpc-monitor/frontend` 运行 `npm ci` 和 `npm run build`。构建会生成内嵌入口和带哈希的静态资源，Maven 打包时随模块一起发布。前端开发可运行 `npm run dev`，默认代理到示例的 `http://127.0.0.1:9096/e4j/console`，也可用 `VITE_CONSOLE_BACKEND` 指定控制台地址。

## 查询数据源

```yaml
easy4j:
  rpc-monitor:
    query:
      enabled: true
      environment: production
      datasource:
        type: jdbc
        url: jdbc:postgresql://db-host:5432/rpc_monitor
        username: rpc_reader
        password: ${RPC_MONITOR_READ_PASSWORD}
      interval: 15s
      retention: 7d
      minute-retention: 30d
      five-minute-retention: 90d
```

- 查询端使用独立的 URL、用户名和密码，查询账号只需对 `rpc_monitor_instance` 和 `rpc_monitor_window` 有 SELECT 权限。由写入端初始化表，或预先建好表。
- 关系库查询统一使用 `datasource.type: jdbc`，`ej-db-access` ORM 根据连接识别方言。显式配置 URL 时需要提供对应 JDBC 驱动，省略 URL 时可读取应用的主数据源。旧的 `h2`、`mysql`、`postgresql` 类型名称仍按 `jdbc` 处理。其他查询后端可提供自己的 `RpcMonitorQuery` Bean。
- 查询和写入应指向同一监控库与环境。采集窗口或保留范围偏离默认设置时，独立查询端需使用对应粒度和读取范围。
- 显式配置写入端的 `easy4j.rpc.monitor.storage.type` 或 `storage.url` 时，使用 `easy4j.rpc-monitor.query.enabled` 单独开启查询。两项均省略且查询开关未设置时，查询随采集总开关启用。可省略各自的 URL 来复用应用中可唯一选定的数据源。

独立部署时可引入 [ej-rpc-monitor-spring-boot-starter](../../ej-starter/ej-rpc-monitor-spring-boot-starter/README.md)，入口为 `/e4j/rpc-monitor/`。

## 数据口径

服务端口径记录已解析的 RPC 处理结果。客户端口径记录一次同步传输调用的最终结果，并提供首次发送尝试、同地址重试、跨实例切换、异步发送和进程内调用视图。异步发送视图中的成功率代表发送成功。客户端响应超时与服务端处理成功可能同时出现。

实例视图复用 RPC 心跳字段。连续三个采集周期未收到快照时显示失联。已上报的零流量窗口显示 0 QPS，缺报窗口留空。查询接口通过 `ej-db-access` ORM 按环境和时间段读取窗口，再按展示粒度汇总计数、耗时和去重实例数。`/e4j/console/api/rpc-monitor/instances` 查询快照，`/e4j/console/api/rpc-monitor/trend` 可按 `minutes`、`service`、`instance` 和 `kind` 筛选趋势。
