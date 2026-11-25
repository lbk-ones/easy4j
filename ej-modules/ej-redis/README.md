# Redis 连接配置

`ej-redis` 通过 Redisson 连接 Redis。以下四种方式任选一种，配置到 `application.yml` 或 `application.properties`。所有示例都使用 `easy4j.*` 配置项，由模块生成 Spring Boot 所需的连接参数。

`REDIS_PASSWORD` 是应用连接 Redis 数据节点使用的密码。`SENTINEL_PASSWORD` 是应用连接 Sentinel 使用的密码，仅在两边密码不同时需要设置。示例中的 `${...}` 从环境变量或其他 Spring 配置源取值。

## 单节点

将 `redis-1:6379` 换成应用可访问的 Redis 地址。单节点未启用密码认证时，将连接串写为 `redis-1:6379`。

### `application.yml`

```yaml
easy4j:
  redis-enable: true
  redis-connection-type: Single
  redis-server-url: "redis-1:6379@${REDIS_PASSWORD}"
```

### `application.properties`

```properties
easy4j.redis-enable=true
easy4j.redis-connection-type=Single
easy4j.redis-server-url=redis-1:6379@${REDIS_PASSWORD}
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
  redis-server-url: "redis-1:6379,redis-2:6379,redis-3:6379@${REDIS_PASSWORD}"
```

### `application.properties`

```properties
easy4j.redis-enable=true
easy4j.redis-connection-type=Cluster
easy4j.redis-server-url=redis-1:6379,redis-2:6379,redis-3:6379@${REDIS_PASSWORD}
```

单节点和集群的密码中间如果有 `:`，将连接串中的 `@${REDIS_PASSWORD}` 改为 `@:${REDIS_PASSWORD}`，显式留空用户名。当前连接串解析会丢弃密码末尾的 `:` 或 `@`，这些字符应避免出现在连接串密码的末尾。

应用启动后，日志出现 `redis server return PONG` 表示 Redis 连通性检查通过。
