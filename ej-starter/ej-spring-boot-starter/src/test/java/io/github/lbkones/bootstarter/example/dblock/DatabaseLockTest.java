package io.github.lbkones.bootstarter.example.dblock;

import com.github.benmanes.caffeine.cache.Cache;
import io.github.lbkones.base.starter.Easy4JStarter;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.context.Easy4jContextFactory;
import io.github.lbkones.context.api.idempotent.Easy4jIdempotentStorage;
import io.github.lbkones.context.api.lock.DbLock;
import io.github.lbkones.dbaccess.OrmInternal;
import io.github.lbkones.dbaccess.domain.SysLock;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.idempotent.IdempotentToolFactory;
import io.github.lbkones.idempotent.StorageTypeEnum;
import io.github.lbkones.idempotent.rules.DbEasy4jIdempotentStorage;
import io.github.lbkones.idempotent.rules.datajdbc.Easy4jKeyIdempotent;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.system.SysConstant;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.boot.SpringApplication;
import org.springframework.cache.CacheManager;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.mock.web.MockHttpServletRequest;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Date;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 通过单体 Starter 启动独立 H2 库，在同一主库中验证锁竞争和请求幂等。
 * 应用上下文按测试类关闭，并发用例自行回收工作池。
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DatabaseLockTest {
    private ConfigurableApplicationContext context;
    private IDBAccess database;
    private DbLock lock;

    /**
     * 使用实际的框架建表和锁服务，禁用外部 Redis，保留本地缓存。
     */
    @BeforeAll
    void start() {
        context = SpringApplication.run(Application.class,
                "--server.address=127.0.0.1", "--server.port=0", "--easy4j.server-name=db-lock-test",
                "--easy4j.data-source-url=jdbc:h2:mem:locks_" + UUID.randomUUID() + "@sa:",
                "--spring.quartz.job-store-type=memory", "--easy4j.redis-enable=false",
                "--logging.level.root=WARN");
        database = OrmInternal.getNoTransactionOrm();
        lock = Easy4jContextFactory.sysLock();
    }

    /**
     * 测试结束后释放连接池和调度资源。
     */
    @AfterAll
    void close() {
        if (context != null) {
            context.close();
        }
    }

    /**
     * 竞争失败不能清除原锁，无过期时间的旧记录也只允许显式释放。
     */
    @Test
    void preservesActiveAndPermanentLocksAfterContention() {
        String key = "active";
        lock.lock(key, 2, "owner");
        var lookup = new SysLock();
        lookup.setId(key);
        var original = database.queryById(lookup, SysLock.class);
        for (int i = 0; i < 2; i++) {
            var denied = assertThrows(EasyException.class, () -> lock.lock(key, 1));
            assertEquals(BusCode.A00039, denied.getCode());
            assertEquals(original, database.queryById(lookup, SysLock.class));
        }
        lock.unLock(key);
        assertNull(database.queryById(lookup, SysLock.class));
        original.setExpireDate(null);
        database.save(original, SysLock.class);
        assertThrows(EasyException.class, () -> lock.lock(key, 1));
        assertEquals(original, database.queryById(lookup, SysLock.class));
        lock.unLock(key);
    }

    /**
     * 多个线程同时抢占过期记录，只有一个调用成功，租期应当采用本次指定的时长。
     *
     * @throws Exception 工作线程执行失败、等待抢占结果超时或被中断
     */
    @Test
    void onlyOneContenderRenewsAnExpiredLease() throws Exception {
        var expired = new SysLock();
        expired.setId("expired");
        expired.setCreateDate(new Date(0));
        expired.setExpireDate(new Date(1));
        expired.setRemark("previous");
        database.save(expired, SysLock.class);
        int count = 6;
        var pool = Easy4jThreads.newFixedThreadPool(count, "lock-contender");
        try {
            var ready = new CyclicBarrier(count);
            var attempts = new ArrayList<Future<Boolean>>();
            for (int i = 0; i < count; i++) {
                String owner = "worker-" + i;
                attempts.add(pool.submit(() -> {
                    ready.await(10, TimeUnit.SECONDS);
                    try {
                        lock.lock(expired.getId(), 7, owner);
                        return true;
                    } catch (EasyException failure) {
                        assertEquals(BusCode.A00039, failure.getCode());
                        return false;
                    }
                }));
            }
            /*
             * 胜者暂不释放，其他线程的冲突处理不能删除或覆盖刚刚写入的新租期。
             */
            var owners = new ArrayList<String>();
            for (int i = 0; i < count; i++) {
                if (attempts.get(i).get(15, TimeUnit.SECONDS)) {
                    owners.add("worker-" + i);
                }
            }
            assertEquals(1, owners.size());
            var current = database.queryById(expired, SysLock.class);
            assertEquals(owners.get(0), current.getRemark());
            assertEquals(TimeUnit.MINUTES.toMillis(7),
                    current.getExpireDate().getTime() - current.getCreateDate().getTime());
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    /**
     * 过期请求返回较慢时，新请求不应等待定时清理，也不应被旧请求的完成回调释放。
     */
    @Test
    void releasesOnlyTheAcquiredRequestAndCleansExpiredRows() {
        var storage = context.getBean(IdempotentToolFactory.class).getStorage(StorageTypeEnum.DB);
        String key = "order";
        var first = new MockHttpServletRequest();
        var next = new MockHttpServletRequest();
        var rejected = new MockHttpServletRequest();
        assertTrue(storage.acquireLock(key, 0, first));
        assertTrue(storage.acquireLock(key, 120, next));
        assertEquals("1", next.getAttribute(Easy4jIdempotentStorage.IS_LOCK));
        assertFalse(storage.acquireLock(key, 120, rejected));
        assertNull(rejected.getAttribute(Easy4jIdempotentStorage.IS_LOCK));
        storage.releaseLock(key, first);
        storage.releaseLock(key, rejected);

        /*
         * 另一个节点留下的过期记录不在本地缓存中。清理必须按实际过期时间判断，
         * 同时排除已经由新请求接管的键。
         */
        var stale = new Easy4jKeyIdempotent();
        stale.setIdeKey("stale");
        stale.setExpireDate(new Date(1));
        database.save(stale, Easy4jKeyIdempotent.class);
        context.getBean(DbEasy4jIdempotentStorage.class).scheduleIdempotentDb();
        assertNull(database.queryById(stale, Easy4jKeyIdempotent.class));
        assertFalse(storage.acquireLock(key, 120, rejected));
        storage.releaseLock(key, next);
        assertTrue(storage.acquireLock(key, 120, rejected));
        storage.releaseLock(key);
    }

    /**
     * 未开启 Redis 时两个默认 Caffeine 区域独立读写、失效，并保留十分钟写入过期策略。
     */
    @Test
    void keepsLocalCachesSeparateWhenRedisIsOff() {
        var manager = context.getBean(SysConstant.CAFFEINE_CACHE_MANAGER, CacheManager.class);
        var local = manager.getCache("localCache");
        var session = manager.getCache("sessionCache");
        assertNotNull(local);
        assertNotNull(session);
        local.put("user", "local");
        session.put("user", "session");
        assertEquals("local", local.get("user", String.class));
        local.evict("user");
        assertNull(local.get("user"));
        assertEquals("session", session.get("user", String.class));
        Cache<?, ?> cache = assertInstanceOf(Cache.class, local.getNativeCache());
        assertEquals(Duration.ofMinutes(10), cache.policy().expireAfterWrite().orElseThrow().getExpiresAfter());
    }

    /**
     * 使用单体应用默认开关和当前测试包内的扫描范围。
     */
    @Easy4JStarter
    static class Application {
    }
}
