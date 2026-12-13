# Redis 连接配置

`ej-redis` 通过 Redisson 连接 Redis。以下四种方式任选一种，配置到 `application.yml` 或 `application.properties`。所有示例都使用 `easy4j.*` 配置项，由模块生成 Spring Boot 所需的连接参数。

`REDIS_PASSWORD` 是应用连接 Redis 数据节点使用的密码。`SENTINEL_PASSWORD` 是应用连接 Sentinel 使用的密码，仅在两边密码不同时需要设置。示例中的 `${...}` 从环境变量或其他 Spring 配置源取值。

单机和集群支持 ACL，写法为 `cache:6379@reader:${REDIS_PASSWORD}`。只配置密码且可能含冒号时，使用 `cache:6379@:${REDIS_PASSWORD}`。单机默认端口为 6379。更多写法见[连接简写指南](../../docs/connections.md)。

## 单节点

将 `redis-1:6379` 换成应用可访问的 Redis 地址。单节点未启用密码认证时，将连接串写为 `redis-1:6379`。

### `application.yml`

```yaml
easy4j:
  redis-enable: true
  redis-connection-type: Single
  redis-server-url: "redis-1:6379@:${REDIS_PASSWORD}"
```

### `application.properties`

```properties
easy4j.redis-enable=true
easy4j.redis-connection-type=Single
easy4j.redis-server-url=redis-1:6379@:${REDIS_PASSWORD}
```

## Sentinel 模式，两边密码不同

连接串填写 Sentinel 节点的地址和端口，多个地址用逗号分隔。`mymaster` 填 `sentinel monitor` 配置中的主节点组名。连接串末尾填写 Redis 主从节点的密码，`redis-sentinel-password` 填 Sentinel 自身的密码。

### `application.yml`

```yaml
easy4j:
  redis-enable: true
  redis-connection-type: Sentinel
  redis-server-url: "sentinel-1:26379,sentinel-2:26379,sentinel-3:26379@mymaster:${REDIS_PASSWORD}"
  redis-sentinel-password: "${SENTINEL_PASSWORD}"
```

### `application.properties`

```properties
easy4j.redis-enable=true
easy4j.redis-connection-type=Sentinel
easy4j.redis-server-url=sentinel-1:26379,sentinel-2:26379,sentinel-3:26379@mymaster:${REDIS_PASSWORD}
easy4j.redis-sentinel-password=${SENTINEL_PASSWORD}
```

## Sentinel 模式，两边密码相同

省略 `redis-sentinel-password`，Easy4j 会将连接串末尾的密码用于 Redis 主从节点和 Sentinel。

### `application.yml`

```yaml
easy4j:
  redis-enable: true
  redis-connection-type: Sentinel
  redis-server-url: "sentinel-1:26379,sentinel-2:26379,sentinel-3:26379@mymaster:${REDIS_PASSWORD}"
```

### `application.properties`

```properties
easy4j.redis-enable=true
easy4j.redis-connection-type=Sentinel
easy4j.redis-server-url=sentinel-1:26379,sentinel-2:26379,sentinel-3:26379@mymaster:${REDIS_PASSWORD}
```

## Redis Cluster 模式

连接串填写 Redis Cluster 数据节点的客户端地址和端口，多个地址用逗号分隔。连接串末尾填写集群数据节点的密码。集群未启用密码认证时，保留地址列表即可。

### `application.yml`

```yaml
easy4j:
  redis-enable: true
  redis-connection-type: Cluster
  redis-server-url: "redis-1:6379,redis-2:6379,redis-3:6379@:${REDIS_PASSWORD}"
```

### `application.properties`

```properties
easy4j.redis-enable=true
easy4j.redis-connection-type=Cluster
easy4j.redis-server-url=redis-1:6379,redis-2:6379,redis-3:6379@:${REDIS_PASSWORD}
```

旧写法 `@${REDIS_PASSWORD}` 仍可使用。没有用户名时，建议统一写成 `@:${REDIS_PASSWORD}`，这样密码中的冒号不会被当作用户名分隔符。密码末尾的 `:` 和 `@` 都会保留。

应用启动后，日志出现 `redis server return PONG` 表示 Redis 连通性检查通过。

## 控制台 Redis 监控

在启用 Easy4j 控制台的应用打开「Redis 监控」。总览提供实例与业务趋势，业务缓存页可下钻查看普通和降级缓存，实例页显示最近一次连接和 `INFO` 快照。无需单独部署指标库。

| 配置 | 默认值 | 用途 |
| --- | --- | --- |
| `easy4j.redis-monitor.enabled` | 跟随 `easy4j.console.enabled` | 控制后台监控采样 |
| `easy4j.redis-monitor.interval` | `15s` | 两次采样的间隔，最小 1 秒，最大 5 分钟 |
| `easy4j.redis-monitor.retention` | `1h` | 进程内历史保留时长，最多 1 小时和 361 个采样点 |

采样使用当前应用的 Redis 连接配置。Redis 关闭、掉线或 `INFO` 无权限时，可继续查看已登记的业务缓存数据。应用启动或新增缓存后，需要两个采样点才能计算窗口增量。使用 [降级缓存 Skill](../../.agents/skills/easy4j/references/cache.md) 核对缓存配置与统计口径。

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
