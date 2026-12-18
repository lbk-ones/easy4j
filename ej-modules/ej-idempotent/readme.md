# Web 接口幂等

在类或方法上标注 `@WebIdempotent`。请求处理期间按键防重，结束后释放锁。

| 参数 | 默认值 | 用途 |
| --- | --- | --- |
| `keyGeneratorType` | `token` | 默认读取 `X-Access-Token`，也支持 `header`、`query`、`form` |
| `storageType` | `NONE` | `easy4j.redis-enable=true` 时选 `REDIS`，否则选 `DB`。显式指定优先 |
| `expireSeconds` | `300` | 键过期时间，单位秒 |
| `globalIdempotent` | `false` | 按 HTTP 方法与路径串行处理 |
| `degradeGlobalIdempotent` | `false` | 无唯一键时降级为全局幂等 |

当 `easy4j.disabled.db.autoddl=true` 时，`@WebIdempotent` 选择数据库存储的请求直接放行，已有幂等表也不会访问。选择 Redis 的请求仍然加锁、防重并在请求结束后释放。只使用 Redis 时无需配置 JDBC 数据源。

## 扩展

实现 `io.github.lbkones.context.api.idempotent` 中的 `Easy4jIdempotentKeyGenerator` 或 `Easy4jIdempotentStorage`。生成器 Bean 名为 `keyGeneratorType + "KeyGenerator"`，存储 Bean 名为 `storageType.getType() + "IdempotentStorage"`。
