# 微服务 RPC 监控

[ej-rpc](../ej-rpc/readme.md#rpc-指标采集与存储) 写入指标，`ej-rpc-monitor` 提供只读查询。随 `ej-console` 部署时，页面与接口共用控制台认证。可在「监控分析」按服务、实例、口径和时段查看趋势，或从「服务资源」进入实例详情。

## 前端

在 `ej-modules/ej-rpc-monitor/frontend` 执行 `npm ci`、`npm run build`，Maven 打包内嵌页面。开发用 `npm run dev`，`VITE_CONSOLE_BACKEND` 默认指向 `http://127.0.0.1:9096/e4j/console`。前端使用 React、TypeScript、Ant Design、React Router、Vite、Less 和 UnoCSS。

## 查询数据源

```yaml
easy4j:
  rpc-monitor:
    query:
      enabled: true
      environment: production
      datasource:
        type: jdbc
        url: "jdbc:postgresql://db-host:5432/rpc_monitor@rpc_reader:${RPC_MONITOR_READ_PASSWORD}"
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

- 服务端统计处理结果，客户端统计同步传输最终结果。响应超时与服务端成功可同时出现。客户端另分首次发送、同址重试、跨实例切换、异步发送和进程内调用。异步成功只表示发送成功。
- 实例快照复用 RPC 心跳，连续三个周期缺报显示失联。零流量显示 0 QPS，缺报留空。按环境与时段汇总计数、耗时和去重实例数。
- `/e4j/console/api/rpc-monitor/instances` 查快照，`/e4j/console/api/rpc-monitor/trend` 按 `minutes`、`service`、`instance`、`kind` 筛选。
