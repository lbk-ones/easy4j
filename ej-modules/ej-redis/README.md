# Redis 连接配置

`ej-redis` 使用 Redisson。任选一种拓扑，把环境变量占位符填入 `application.yml` 或 `application.properties`。启动日志出现 `redis server return PONG` 即连接成功。

单机和集群支持 ACL，写法为 `cache:6379@reader:${REDIS_PASSWORD}`。只配置密码且可能含冒号时，使用 `cache:6379@:${REDIS_PASSWORD}`。单机默认端口为 6379。更多写法见[连接简写指南](../../docs/connections.md)。

无认证时只写地址列表。旧写法 `@${REDIS_PASSWORD}` 仍可用，无用户名时建议写 `@:${REDIS_PASSWORD}`，避免密码中的冒号被误解析。密码末尾的 `:`、`@` 均保留。

## 单节点

```yaml
easy4j:
  redis-enable: true
  redis-connection-type: Single
  redis-server-url: "redis-1:6379@:${REDIS_PASSWORD}"
```

```properties
easy4j.redis-enable=true
easy4j.redis-connection-type=Single
easy4j.redis-server-url=redis-1:6379@:${REDIS_PASSWORD}
```

## Sentinel 模式，两边密码不同

连接串按逗号列出 Sentinel 地址，`mymaster` 对应 `sentinel monitor` 主节点组名。`REDIS_PASSWORD` 用于数据节点，`SENTINEL_PASSWORD` 用于哨兵。

```yaml
easy4j:
  redis-enable: true
  redis-connection-type: Sentinel
  redis-server-url: "sentinel-1:26379,sentinel-2:26379,sentinel-3:26379@mymaster:${REDIS_PASSWORD}"
  redis-sentinel-password: "${SENTINEL_PASSWORD}"
```

## Sentinel 模式，两边密码相同

省略 `redis-sentinel-password`，Easy4j 会将连接串末尾的密码用于 Redis 主从节点和 Sentinel。

## Redis Cluster 模式

填写数据节点客户端地址，多个节点用逗号分隔。

```yaml
easy4j:
  redis-enable: true
  redis-connection-type: Cluster
  redis-server-url: "redis-1:6379,redis-2:6379,redis-3:6379@:${REDIS_PASSWORD}"
```

## 控制台 Redis 监控

控制台「Redis 监控」可查看实例与业务趋势、普通与降级缓存明细、最近连接及 `INFO` 快照。历史保存在进程内。

| 配置 | 默认值 | 用途 |
| --- | --- | --- |
| `easy4j.redis-monitor.enabled` | 跟随 `easy4j.console.enabled` | 控制后台监控采样 |
| `easy4j.redis-monitor.interval` | `15s` | 两次采样的间隔，最小 1 秒，最大 5 分钟 |
| `easy4j.redis-monitor.retention` | `1h` | 进程内历史保留时长，最多 1 小时和 361 个采样点 |

采样复用应用连接。Redis 关闭、掉线或缺少 `INFO` 权限时，仍可查看已登记的业务缓存。启动或新增缓存后，至少采样两次才有增量。详见[缓存配置](../../.agents/skills/easy4j/references/cache.md)与[指标口径](指标.md)。

## Redis 与控制台回归测试

在已启动的 Kiri 中创建独立 Redis，并取得映射到本机的端口。

```powershell
kiri run --rm -d --name easy4j-fallback-test -p 127.0.0.1::6379 redis:7.4
docker --context kiri exec easy4j-fallback-test redis-cli ping
docker --context kiri port easy4j-fallback-test 6379/tcp
```

在仓库根目录运行测试。将示例中的 `16379` 换成命令输出的端口。测试地址支持简写，例如 `redis://127.0.0.1:16379@reader:password`。省略 Redis 地址时，仅执行无需真实 Redis 的回归测试。

```powershell
mvn -pl :ej-redis,:ej-console -am "-Dtest=RedisMonitorServiceTest,RedisCacheWithFallbackTest,RedisCacheWithFallbackIntegrationTest,ConsoleServletTest,ConsoleDatabaseTest" "-Dsurefire.failIfNoSpecifiedTests=false" "-Deasy4j.test.redis.address=redis://127.0.0.1:16379" test
docker --context kiri stop easy4j-fallback-test
```
