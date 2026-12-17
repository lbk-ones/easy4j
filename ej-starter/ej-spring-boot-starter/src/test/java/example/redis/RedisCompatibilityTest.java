package example.redis;

import easy4j.infra.base.starter.Easy4JStarter;
import easy4j.infra.common.exception.EasyException;
import easy4j.infra.context.api.cache.RedisEasy4jCache;
import easy4j.infra.context.api.lock.RedissonLock;
import easy4j.module.idempotent.IdempotentHandlerInterceptor;
import easy4j.module.idempotent.WebIdempotent;
import easy4j.module.redis.RedisCacheWithFallback;
import easy4j.module.sauth.domain.SecuritySession;
import easy4j.module.sauth.session.SessionStrategy;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.net.ConnectionString;
import io.github.lbkones.pure.system.SysConstant;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.redisson.Redisson;
import org.redisson.config.Config;
import org.springframework.boot.SpringApplication;
import org.springframework.cache.CacheManager;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.serializer.SerializationException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

/**
 * 用完整应用验证模板、回源缓存与登录会话的数据格式。只连接显式指定的独立测试库。
 * 默认在本次启动内读回。跨版本模式由三个独立的应用进程通过同一随机编号交接测试数据。
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@EnabledIfSystemProperty(named = "easy4j.test.redis.address", matches = ".+")
class RedisCompatibilityTest {
    private ConfigurableApplicationContext context;
    private RedisEasy4jCache cache;
    private RedisTemplate<String, Object> template;
    private StringRedisTemplate strings;
    private SessionStrategy sessions;

    /**
     * 通过 Starter 引导 Redis、缓存和权限组件，禁用数据库建表，避免数据库存储掩盖缓存故障。
     */
    @BeforeAll
    @SuppressWarnings("unchecked")
    void start() {
        context = SpringApplication.run(Application.class,
                "--easy4j.server-name=redis-compatibility",
                "--server.address=127.0.0.1", "--server.port=0",
                "--easy4j.redis-enable=true",
                "--easy4j.redis-server-url=" + System.getProperty("easy4j.test.redis.address"),
                "--easy4j.sauth.enabled=true", "--easy4j.sauth.server=true",
                "--easy4j.sauth.register-to-nacos=false",
                "--easy4j.sauth.session-storage-type=redis",
                "--easy4j.sauth.session-expire-time-seconds=900",
                "--easy4j.disabled.db.autoddl=true",
                "--easy4j.data-source-url=jdbc:h2:mem:redis_test@sa:",
                "--logging.level.root=WARN");
        template = context.getBean(SysConstant.REDIS_TEMPLATE_BEAN, RedisTemplate.class);
        cache = context.getBean(RedisEasy4jCache.class);
        sessions = context.getBean(SessionStrategy.class);
        strings = new StringRedisTemplate(template.getRequiredConnectionFactory());
    }

    /**
     * 无论断言是否成功均交由应用关闭连接池和嵌入式服务。
     */
    @AfterAll
    void stop() {
        if (context != null) {
            context.close();
        }
    }

    /**
     * 旧进程写入，升级进程先读后覆盖，最后由旧进程确认回退可读。标记不同以区分两代数据。
     * 只在交接成功时保留有过期时间的样本，重跑使用新的随机编号。
     */
    @Test
    void exchangeCacheAndSession() {
        String step = System.getProperty("easy4j.test.redis.step", "local");
        String run = System.getProperty("easy4j.test.redis.run");
        String id = "compat-" + (step.equals("local") ? UUID.randomUUID() : UUID.fromString(run));
        boolean handoff = false;
        try {
            switch (step) {
                case "seed" -> write(id, "旧");
                case "upgrade" -> {
                    read(id, "旧");
                    write(id, "新");
                }
                case "rollback" -> read(id, "新");
                case "local" -> {
                    write(id, "本地");
                    read(id, "本地");
                }
                default -> fail("未知交接阶段 " + step);
            }
            handoff = step.equals("seed") || step.equals("upgrade");
        } finally {
            if (!handoff) {
                template.delete(List.of(id, "easy4j:" + id, "easy4j:" + id + ":hash", "easy4j:session:" + id));
            }
        }
    }

    /**
     * 用公共入口写入大整数、十进制数、日期、集合及实际会话对象。
     *
     * @param id 本轮随机键
     * @param owner 写入进程的标记
     */
    private void write(String id, String owner) {
        var values = new LinkedHashMap<String, Object>();
        values.put("owner", owner);
        values.put("id", 9007199254740993L);
        values.put("day", LocalDate.of(2024, 2, 29));
        values.put("cost", new BigDecimal("0.00100"));
        cache.put(id, values);
        var hash = new RedisCacheWithFallback<String>(template, null, key -> key,
                id + ":hash", Duration.ofMinutes(10), true);
        hash.updateCache("rows", List.of(owner, "中文"));
        context.getBean(SysConstant.REDIS_CACHE_MANAGER, CacheManager.class)
                .getCache(SysConstant.PARAM_PREFIX).put(id, owner);
        var session = new SecuritySession();
        session.setShaToken(id);
        session.setUsername(owner);
        session.setTenantId(9007199254740993L);
        sessions.saveSession(session);
        /*
         * 写入后立即验证各区域的默认值与配置覆盖，允许多次网络往返花费少量时间。
         * 读取阶段再检查交接期间 TTL 没有被意外清除。
         */
        Map.of(id, 1800, "easy4j:" + id + ":hash", 86400, "easy4j:" + id, 1200,
                "easy4j:session:" + id, 900).forEach((key, seconds) -> {
            long remaining = template.getExpire(key, TimeUnit.SECONDS);
            assertTrue(remaining > seconds - 15 && remaining <= seconds, key + " TTL=" + remaining);
        });
    }

    /**
     * 读取服务端原文并验证业务接口得到的类型。保留原有无类型标记 JSON 和区域过期策略。
     *
     * @param id 上一轮写入的随机键
     * @param owner 预期的写入进程标记
     */
    private void read(String id, String owner) {
        assertEquals("{\"owner\":\"" + owner
                + "\",\"id\":\"9007199254740993\",\"day\":\"2024-02-29\",\"cost\":0.00100}",
                strings.opsForValue().get(id));
        long previous = template.getExpire(id, TimeUnit.MILLISECONDS);
        var values = assertInstanceOf(Map.class, cache.get(id));
        assertTrue(template.getExpire(id, TimeUnit.MILLISECONDS) <= previous);
        assertEquals(owner, values.get("owner"));
        assertEquals("9007199254740993", values.get("id"));
        assertEquals("2024-02-29", values.get("day"));
        var hash = new RedisCacheWithFallback<String>(template, key -> fail("不应触发回源"), key -> key,
                id + ":hash", Duration.ofMinutes(10), true);
        assertEquals(List.of(owner, "中文"), hash.get("rows"));
        assertEquals(owner, context.getBean(SysConstant.REDIS_CACHE_MANAGER, CacheManager.class)
                .getCache(SysConstant.PARAM_PREFIX).get(id, String.class));
        var session = sessions.getSession(id);
        assertNotNull(session);
        assertEquals(owner, session.getUsername());
        assertEquals(9007199254740993L, session.getTenantId());
        assertTtl(id, 1800);
        assertTtl("easy4j:" + id + ":hash", 86400);
        assertTtl("easy4j:" + id, 1200);
        assertTtl("easy4j:session:" + id, 900);
    }

    /**
     * 查询 Redis 服务端的剩余毫秒数。跨进程构建需要耗时，允许在配置期限内自然递减。
     *
     * @param key 已写入的物理键
     * @param seconds 该缓存区域配置的有效期，单位秒
     */
    private void assertTtl(String key, long seconds) {
        long remaining = template.getExpire(key, TimeUnit.MILLISECONDS);
        assertTrue(remaining > 0 && remaining <= seconds * 1000, key + " TTL=" + remaining);
    }

    /**
     * 用毫秒 TTL 验证单条、批量、首次写入和永久键的边界，拒绝覆盖时不得更改已有期限。
     * 同时核对永久键写入计数以及空值失效行为。
     */
    @Test
    void respectsExpirationAndConditionalWrites() {
        String key = "compat:" + UUID.randomUUID();
        String batch = key + ":batch";
        String other = key + ":other";
        String persistent = key + ":persistent";
        try {
            var ttl = Duration.ofMillis(1500);
            /*
             * 自引用对象应在整批序列化时失败，其他键也不能提前落入 Redis。
             */
            var invalid = new LinkedHashMap<String, Object>();
            invalid.put(batch, 1);
            invalid.put(other, new InvalidValue());
            assertThrows(SerializationException.class, () -> cache.putAll(invalid, ttl));
            assertFalse(template.hasKey(batch));
            assertFalse(template.hasKey(other));
            cache.putAll(Map.of(batch, 1, other, 2), ttl);
            assertEquals(1, cache.get(batch));
            assertEquals(2, cache.get(other));
            assertTtl(batch, 2);
            assertTtl(other, 2);
            assertTrue(cache.putIfAbsent(key, "first", ttl));
            assertFalse(cache.putIfAbsent(key, "second", Duration.ofMinutes(1)));
            assertEquals("first", cache.get(key));
            assertTtl(key, 2);
            await().atMost(Duration.ofSeconds(6)).until(() ->
                    !cache.containsKey(key) && !cache.containsKey(batch) && !cache.containsKey(other));

            long puts = cache.getStats().getPutCount();
            assertTrue(cache.putIfAbsent(persistent, "保留", Duration.ZERO));
            assertEquals(-1L, template.getExpire(persistent));
            assertEquals(puts + 1, cache.getStats().getPutCount());
            cache.put(persistent, "修改", Duration.ofSeconds(5));
            assertTtl(persistent, 5);
            cache.put(persistent, null);
            assertFalse(cache.containsKey(persistent));
        } finally {
            template.delete(List.of(key, batch, other, persistent));
        }
    }

    /**
     * 两个独立的 Redisson 客户端竞争同名资源。内层多锁抛错时应释放自身并保留外层锁，
     * 外层返回后另一个实例立即可获取。反向竞争时验证框架拒绝进入业务。
     *
     * @throws Exception 子线程执行失败、等待抢锁超时或测试线程被中断
     */
    @Test
    void restoresNestedLocksAfterFailure() throws Exception {
        String outer = "compat:" + UUID.randomUUID();
        String inner = outer + ":inner";
        String other = outer + ":other";
        var locks = context.getBean(RedissonLock.class);
        var connection = ConnectionString.parse(System.getProperty("easy4j.test.redis.address"));
        var config = new Config();
        config.setThreads(2).setNettyThreads(2);
        config.useSingleServer().setAddress(connection.url())
                .setUsername(connection.username()).setPassword(connection.password())
                .setConnectionMinimumIdleSize(1).setConnectionPoolSize(4);
        var peer = Redisson.create(config);
        try {
            var competitor = peer.getLock(outer);
            locks.lock(outer, 15);
            try {
                assertFalse(competitor.tryLock());
                /*
                 * 异步线程没有父线程的所有权，不能从它的栈上取走锁。
                 */
                var child = new FutureTask<Void>(() -> {
                    locks.unLock(outer);
                    return null;
                });
                Easy4jThreads.newThread(child, "redis-lock-child", true).start();
                child.get(5, TimeUnit.SECONDS);
                locks.unLock(inner);
                assertFalse(competitor.tryLock());
                var error = assertThrows(IllegalStateException.class, () ->
                        locks.lockSupplier(List.of(inner, other), false, false, 15, () -> {
                            locks.unLock(outer);
                            assertTrue(peer.getLock(inner).isLocked());
                            assertTrue(peer.getLock(other).isLocked());
                            throw new IllegalStateException("业务失败");
                        }));
                assertEquals("业务失败", error.getMessage());
                assertFalse(peer.getLock(inner).isLocked());
                assertFalse(peer.getLock(other).isLocked());
                assertFalse(competitor.tryLock());
            } finally {
                locks.unLock(outer);
            }
            assertTrue(competitor.tryLock(0, 5, TimeUnit.SECONDS));
            try {
                assertThrows(EasyException.class, () -> locks.lock(outer, 5));
                assertTrue(competitor.isHeldByCurrentThread());
            } finally {
                competitor.unlock();
            }
            assertEquals("完成", locks.lockSupplier(List.of(outer), false, true, 5, () -> "完成"));
            assertFalse(competitor.isLocked());
            /*
             * 租期届满后由另一个客户端取得锁，迟到的释放应被拒绝。
             */
            locks.lock(outer, 1);
            assertTrue(competitor.tryLock(4, 5, TimeUnit.SECONDS));
            try {
                assertThrows(IllegalMonitorStateException.class, () -> locks.unLock(outer));
                assertTrue(competitor.isHeldByCurrentThread());
            } finally {
                competitor.unlock();
            }
        } finally {
            peer.shutdown();
        }
    }

    /**
     * 模拟接口锁先到期再由另一个请求接手。原请求延迟结束不能清除新锁，
     * 被拒绝的请求无权释放，当前持有者异常结束后允许重试。
     *
     * @throws NoSuchMethodException 无法解析测试接口时抛出
     */
    @Test
    void lateCompletionCannotReleaseSuccessor() throws NoSuchMethodException {
        var interceptor = new IdempotentHandlerInterceptor();
        var method = new HandlerMethod(this, getClass().getDeclaredMethod("submit"));
        var response = new MockHttpServletResponse();
        String path = "/compat/" + UUID.randomUUID();
        var first = new MockHttpServletRequest("POST", path);
        var second = new MockHttpServletRequest("POST", path);
        var duplicate = new MockHttpServletRequest("POST", path);
        assertTrue(interceptor.preHandle(first, response, method));
        String key = (String) first.getAttribute(IdempotentHandlerInterceptor.IDENTIFY_KEY);
        assertNotNull(key);
        try {
            assertTtl(key, 5);
            assertThrows(EasyException.class, () -> interceptor.preHandle(duplicate, response, method));
            interceptor.afterCompletion(duplicate, response, null, method);
            assertTrue(template.hasKey(key));
            /*
             * 只缩短测试请求的生存期，第二个请求按注解配置获取完整的新租期。
             */
            assertTrue(template.expire(key, Duration.ofMillis(100)));
            await().atMost(Duration.ofSeconds(4)).until(() -> !template.hasKey(key));
            assertTrue(interceptor.preHandle(second, response, method));
            interceptor.afterCompletion(first, response, null, method);
            assertThrows(EasyException.class, () -> interceptor.preHandle(duplicate, response, method));
            interceptor.afterCompletion(second, response, new IllegalStateException("业务失败"), method);
            assertFalse(template.hasKey(key));
            assertTrue(interceptor.preHandle(duplicate, response, method));
            interceptor.afterCompletion(duplicate, response, null, method);
            assertFalse(template.hasKey(key));
        } finally {
            template.delete(key);
        }
    }

    /**
     * 使用真实注解让拦截器按请求路径生成全局幂等键，并从当前应用选择存储。
     */
    @WebIdempotent(globalIdempotent = true, expireSeconds = 5)
    public void submit() {
    }

    /**
     * 仅用于触发 Jackson 自引用保护，验证批次在写入前即报告不可序列化的值。
     */
    static class InvalidValue {
        /**
         * 返回自身，构造无法表示为普通 JSON 树的缓存内容。
         *
         * @return 当前对象
         */
        public InvalidValue getSelf() {
            return this;
        }
    }

    /**
     * 保留应用默认自动配置与组件扫描顺序。
     */
    @Easy4JStarter
    static class Application {
    }
}
