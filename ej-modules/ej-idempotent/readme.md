

# 介绍
    easy4j-idempotent 主要是对web接口幂等的封装，方便使用，是否幂等由key值决定

当 `easy4j.disabled.db.autoddl=true` 时，`@WebIdempotent` 选择数据库存储的请求直接放行，已有幂等表也不会访问。选择 Redis 的请求仍然加锁、防重并在请求结束后释放。只使用 Redis 时无需配置 JDBC 数据源。

# 功能：
    -  使用@WebIdempotent注解即可启用幂等功能
    -  参数解释如下↓
    -       keyWay          （key的生成方式）: header、query、form （代表从header中获取、query中获取、form中获取）
    -       keyName         （key的名称）:    header默认为take take为前台拿取(前台可以放到header，query传参)
    -       storageType     （数据存储方式）默认 NONE，easy4j.redis-enable=true 时选择 REDIS，否则选择 DB。显式指定 DB 或 REDIS 时按指定值处理。
    -       expireTime      （key的过期时间）:默认为5分钟 5分钟之后key值自动过期
# 扩展
  -  扩展key的拿值方式：新增bean实现接口easy4j.module.base.plugin.idempotent.Easy4jIdempotentKeyGenerator  并自定义bean的名称为 xxx + KeyGenerator
  -  扩展数据存储的方式：新增bean实现接口easy4j.module.base.plugin.idempotent.Easy4jIdempotentStorage       并自定义bean的名称为 xxx + IdempotentStorage

    xxx 就是 keyWay的值
