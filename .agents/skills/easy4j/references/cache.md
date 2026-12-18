# Redis 缓存

- 沿用应用的缓存抽象、键前缀、序列化及过期策略。手动读写用 `RedisEasy4jCache`，未命中或读失败需回源时用 [RedisCacheWithFallback](#redis-cache-with-fallback)。
- 默认 Redis 实现的 `getOptional` 以空值表示未命中，`put(key, null, ttl)` 删除键。TTL 用 `Duration`。写 DTO 前核对序列化器和历史格式。
- 数据库事务提交成功后失效对应键。沿用应用降级和告警策略，核对并发回源行为。

## Boot 4.2 缓存格式

- Easy4j 3.0.0 使用字符串键和 Jackson 3 `GenericJacksonJsonRedisSerializer`。对象可能读回为 Map，长整型按字符串写入，Redis 会话由 `SessionStrategy` 还原。禁用任意类型反序列化，切换存储格式时隔离旧键。
- 默认 `redisEasy4jCache` 写入使用 30 分钟，Spring Cache 的 `easy4j` 区域为 20 分钟，`easy4j:session` 区域由 `easy4j.sauth.session-expire-time-seconds` 决定。普通缓存显式传空、零或负时长表示永久保存。正 TTL 与值共同写入，`putIfAbsent` 未命中写入条件时保留原值及其剩余期限。带 TTL 的批量写入在单机上使用 Redis 事务，集群不提供跨槽原子性。
- 在同一线程上按获取的逆序释放 `RedissonLock`。嵌套回调结束后外层仍持锁，异步线程需要自行获取并释放。显式租期使用秒，业务超时后锁可能已经交给其他实例。
- 可对独立 Redis 实例运行 `RedisCompatibilityTest` 和 `RedisCacheWithFallbackIntegrationTest`，需显式指定 `-Deasy4j.test.redis.address=redis://127.0.0.1:端口`。显式暴露 Actuator 的 `easy4jcache` 后，通过 `/actuator/easy4jcache` 查询统计，限制访问权限。

## 按业务键读取、填充和失效

直接注入此处的类型需要应用启用 `ej-redis` 并提供 `redisEasy4jCache` Bean，接口类型来自 `ej-context`。

```java
import io.github.lbkones.context.api.cache.RedisEasy4jCache;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;

/**
 * 缓存已查询到的订单状态，调用方负责加载及更新数据库。
 */
@Component
class OrderStatusCache {
    private final RedisEasy4jCache cache;

    /**
     * 注入已启用的 Easy4j Redis 缓存。
     *
     * @param cache 应用用于此业务的 Redis 缓存
     */
    OrderStatusCache(@Qualifier("redisEasy4jCache") RedisEasy4jCache cache) {
        this.cache = cache;
    }

    /**
     * 查询缓存中的订单状态。
     *
     * @param orderId 已校验的订单标识
     * @return 命中时返回状态，缺失时返回空值容器
     */
    Optional<String> find(long orderId) {
        return cache.getOptional(key(orderId)).map(String.class::cast);
    }

    /**
     * 缓存已从数据源读取的状态，五分钟后过期。
     *
     * @param orderId 已校验的订单标识
     * @param status 非空订单状态
     */
    void put(long orderId, String status) {
        cache.put(key(orderId), status, Duration.ofMinutes(5));
    }

    /**
     * 在订单更新成功提交后删除缓存项。
     *
     * @param orderId 已校验的订单标识
     */
    void evict(long orderId) {
        cache.evict(key(orderId));
    }

    /**
     * 生成独立于其他缓存业务的订单状态键。
     *
     * @param orderId 已校验的订单标识
     * @return 订单状态使用的 Redis 键
     */
    private static String key(long orderId) {
        return "orders:status:" + orderId;
    }
}
```

## Redis Cache With Fallback

### 依赖和装配

- 核对 `io.github.lbk-ones:ej-redis` 中 `io.github.lbkones.redis.RedisCacheWithFallback<K>` 的构造器和行为。应用按命名空间创建并复用实例。`K` 为回源参数，`get(K)` 返回 `Object`，由应用封装业务类型。
- 在已绑定 Easy4j 环境中明确配置 `easy4j.redis-enable`。启用时沿用应用现有 Redis 连接配置和序列化设置，Easy4j 的模板 Bean 名为 `redisTemplate`。显式关闭时查询直接回源。如果应用关闭 Redis 时也要正常启动，使用带限定名的 `ObjectProvider` 获取可选模板。
- 四参数构造器默认使用普通键并设置 5 分钟 TTL，五参数构造器可指定至少 1 毫秒的 `Duration`。第六参数传 `true` 才启用 Hash。普通键的命名空间可以带尾冒号，组件仍会拼接业务键。应用若使用旧版，先验证尾冒号前缀是否影响键隔离。

### 按订单 ID 查询

下面的 `OrderStatusReader` 由应用的数据访问组件实现。回源函数按同一个订单 ID 查询数据库，返回状态或 `null`。传入的键生成器只返回业务键，`orders:status:v1` 和 ID `42` 最终生成 `easy4j:orders:status:v1:42`。多租户或查询参数会影响结果时，回源入参和键都应覆盖这些维度。普通键的业务标识可能包含保留后缀 `__empty__` 时，先编码业务键以避免与空结果键冲突。

```java
import io.github.lbkones.redis.RedisCacheWithFallback;
import io.github.lbkones.pure.system.SysConstant;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;

/**
 * 提供订单状态的缓存查询，Redis 不可读时从订单数据源查询。
 */
@Component
class OrderStatusFallbackCache {
    private final RedisCacheWithFallback<Long> cache;

    /**
     * 为订单状态查询创建可复用的缓存实例。
     *
     * @param templates 应用装配的 Redis 模板，关闭 Redis 时允许为空
     * @param reader 应用提供的订单查询入口
     */
    OrderStatusFallbackCache(
            @Qualifier(SysConstant.REDIS_TEMPLATE_BEAN)
            ObjectProvider<RedisTemplate<String, Object>> templates,
            OrderStatusReader reader) {
        this.cache = new RedisCacheWithFallback<>(
                templates.getIfAvailable(),
                reader::findStatus,
                String::valueOf,
                "orders:status:v1",
                Duration.ofMinutes(5)
        );
    }

    /**
     * 通过缓存或数据源查询已校验订单的状态。
     *
     * @param orderId 订单标识
     * @return 已有的订单状态，无对应订单时返回空值容器
     * @throws RuntimeException 回源失败时抛出，原因由降级组件保留
     */
    Optional<String> find(long orderId) {
        return Optional.ofNullable(cache.get(orderId)).map(String.class::cast);
    }

    /**
     * 在数据库事务成功提交后失效普通键及其空结果缓存。
     *
     * @param orderId 已更新的订单标识
     * @return 缓存清除命令执行完成时为 true
     */
    boolean evictAfterCommit(long orderId) {
        return cache.clearKey(String.valueOf(orderId), null);
    }

    /**
     * 应用提供的订单数据源查询契约，可并发查询同一订单。
     */
    interface OrderStatusReader {
        /**
         * 从数据源读取订单状态。
         *
         * @param orderId 已校验的订单标识
         * @return 订单状态，无记录时返回 null
         */
        String findStatus(long orderId);
    }
}
```

### 查询和缓存行为

| 场景 | 参考源码行为 |
| --- | --- |
| 命中缓存 | 先查正常值，再查 `__empty__` 对应的空结果缓存。命中后返回存储值。 |
| 未命中 | 同步执行查询函数，非 `null` 结果尝试回填。各请求独立回源，并发未命中时仍可能发起多次查询。 |
| 无记录 | 查询返回 `null` 时跳过回填。空集合、零长度数组或空白字符串会写入空结果缓存。按业务返回类型选择空值表示，例如列表查询可返回 `List.of()`。 |
| Redis 关闭、读取异常或熔断已打开 | 跳过缓存或在异常后执行查询函数。本次直接回源路径只返回查询结果。键生成器缺失或返回空白值时也直接回源。 |
| 查询函数失败 | 同一次查询最多回源一次。回源异常被包装成 `RuntimeException("Database operation failed", cause)`，Redis 回填失败时仍返回本次已查到的数据。 |
| 强制刷新 | `setForceFlush(true)` 设置实例级状态。查询跳过缓存读取，回源后在 Redis 可用时尝试立即回填。共享实例上的设置会影响其他请求。 |
| Hash 模式 | 前缀对应整个 Hash，业务键对应 field。正常数据写入的 Hash TTL 为 24 小时，空结果写入的 Hash TTL 为 60 秒，写入会刷新整个对应 Hash 的 TTL。普通键构造器的 `Duration` 用于普通键。 |

每实例连续失败 5 次熔断，30 秒后放行一次 Redis 探测，其余直接回源。探测失败重新计时，成功解除熔断。数据库异常不计入 Redis 失败。

### 回填、失效和工厂

- `updateCache(业务键, 非空结果)` 可主动回填，并清理该业务键的另一种结果。两种结果有独立的 Redis 键，回填和清除分步执行。数据库更新后仍按应用策略在事务提交后清除缓存。
- `delete(业务键)` 可清除该键的正常和空结果，Hash 模式只清除同名字段。需要清除结果时，普通键用 `clearKey(业务键, null)`，Hash 单条用 `clearKey(任意非空首参数, field)`。Hash 第二个参数为空时会删除两个完整 Hash。清除命令全部执行完成返回 `true`，Redis 关闭、熔断或异常时返回 `false`。
- 多个业务入口需要按名称失效时，可在应用装配阶段用 `RedisFallbackFactory.registerAndGet(注册名, supplier)` 登记并复用实例。注册名与 Redis 前缀是两种标识，建议用固定且唯一的注册名。同一个注册名保持一致的查询入参类型。`RedisFallbackFactory.clear(注册名, key1, key2)` 在首次清除返回成功后约 1 秒再次清除，调用仍应放在数据库事务提交后。
- 验证命中、未命中、空结果、Redis 关闭或读取异常、数据库异常和提交后失效。使用 Hash 时再覆盖单条与整组清除。调用方依赖自动恢复时，用隔离的应用进程验证连续失败后的恢复窗口。

## 在控制台查看缓存指标

- 启用控制台即启动采样，`easy4j.redis-monitor.enabled` 可覆盖。默认每 15 秒采集，保留本进程最近 1 小时样本。核对实际依赖是否支持。
- 普通缓存和 `RedisCacheWithFallback` 在首次使用后出现在「业务缓存」列表，默认普通缓存 Bean 会在装配时登记。长期复用缓存实例，使用稳定业务前缀或工厂注册名，业务键和值留在缓存中。
- 业务命中率按正常命中和空结果命中计算。读错误、熔断旁路与强制刷新可在业务详情查看。Redis 断开时，查看回源原因、回源失败和熔断状态，再对照 Redis 实例快照。
