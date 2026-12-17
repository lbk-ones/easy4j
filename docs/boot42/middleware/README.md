# Boot 4.2.0 中间件隔离验证

在仓库根目录用 PowerShell 7 逐项运行。`JAVA_HOME` 指向 JDK 17，Maven 加入 `PATH`。可传 `-Settings <settings.xml>` 指定镜像，缓存齐全后用 `-Offline`。依赖下载失败不计入兼容性结论。

```powershell
$probe = './docs/boot42/middleware/probe.ps1'
& $probe dubbo
& $probe dubbo -Version 3.3.7
& $probe springdoc
& $probe knife4j
& $probe knife4j -Version 5.0.0
& $probe redisson -Version 4.9.0
# 复现旧版 Redisson 3.52.0 的启动失败，预期返回非零。
& $probe redisson
```

2026-12-17 使用 Microsoft JDK 17.0.19、Maven 3.9.11 和 Boot 4.2.0 BOM 复测。各组合的 `classpath.txt` 和 `startup.log` 保存在 `target/boot42-middleware` 下。

| 组合 | 结果与边界 |
| --- | --- |
| Dubbo Starter 3.3.1、3.3.7 | 均启动成功并注册 DubboAutoConfiguration。注册中心设为 N/A，关闭 QoS，未验证服务发布、RPC 和序列化 |
| springdoc 3.3.0 | 仅绑定回环地址，GET /v3/api-docs 返回 200 且含 openapi 字段 |
| springdoc 3.3.0 加 Knife4j 4.4.0、5.0.0 | 沿用 ej-bom 排除内置 springdoc UI，两个版本的 /v3/api-docs、/doc.html 均返回 200 并通过正文检查。未验证浏览器渲染、增强功能或 Easy4j 自定义转换器 |
| Redisson Starter 3.52.0 | 引入 redisson-spring-data-35，应用启动时抛出 `ClassNotFoundException: org.springframework.boot.autoconfigure.data.redis.RedisProperties`。脚本仅在捕获此特征时报告已复现 |
| Redisson Starter 4.9.0 | 引入 redisson-spring-data-42，成功取得 RedissonClient。仅启用延迟连接，未执行 Redis 操作，仍须验证历史数据、缓存、锁和连接工厂 |

各组合共用启动类，独立于 Easy4j 构建。表中版本用于隔离对照，完整 Starter 的结果见[迁移记录](../../../SPRING_BOOT_4_MIGRATION.md)。
