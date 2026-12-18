package io.github.lbkones.registry.jdbc;

import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.time.SystemClock;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 通过共享存储的正式入口验证实体建表、条件更新和跨批次订阅。
 * 每个用例独占一个内存注册库，不依赖应用容器或预置建表脚本。
 */
class JdbcRegistryStoreTest {

    private static final String PATH = "/test/registry";
    private static final int LARGE_VALUE_LENGTH = 10000;
    private static final int PATH_COUNT = 65;
    private static final int CLIENT_COUNT = 4;
    private static final int WAIT_SECONDS = 15;

    /**
     * 在不同兼容模式下创建实际注册表，检查自增主键、大字段、重复写入和跨客户端复用。
     * 保留旧表和创建时间是节点续约与持久策略重启后仍然可见的前提。
     *
     * @param mode H2 兼容模式，驱动及建表方言仍为 H2
     */
    @ParameterizedTest
    @ValueSource(strings = {"MySQL", "PostgreSQL", "Oracle", "MSSQLServer", "DB2"})
    void createsAndReusesRegistry(String mode) {
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1;MODE=" + mode);
        var database = OrmFactory.getInternal(source, config -> config.setPrintSqlIs(false));
        String payload = "注册".repeat(LARGE_VALUE_LENGTH);
        SysE4jJdbcRegData first;
        try (var store = new JdbcRegistryStore(() -> source)) {
            assertTrue(store.initialize());
            store.put(PATH, payload, false);
            first = database.queryOne(WhereBuild.get(), SysE4jJdbcRegData.class);
            assertNotNull(first.getId());
            assertNotNull(first.getCreateDate());
        }
        try (var reopened = new JdbcRegistryStore(() -> source)) {
            assertTrue(reopened.initialize());
            assertEquals(payload, reopened.get(PATH));
            reopened.put(PATH, "", false);
            var updated = database.queryOne(WhereBuild.get(), SysE4jJdbcRegData.class);
            assertEquals(first.getId(), updated.getId());
            assertEquals(first.getCreateDate(), updated.getCreateDate());
            assertEquals("", reopened.get(PATH));
            assertEquals("", reopened.snapshots(List.of(PATH)).get(PATH).get(PATH));
        }
    }

    /**
     * 模拟不支持身份列的旧版 Oracle，验证显式编号会参与实际插入，
     * 与旧客户端生成的正数主键分离，并且后续更新不会重新分配编号。
     */
    @Test
    void keepsExplicitIdsSeparateFromLegacySequences() {
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        var database = OrmFactory.getInternal(source, config -> config.setPrintSqlIs(false));
        try (var store = new JdbcRegistryStore(() -> source)) {
            assertTrue(store.initialize());
            ReflectionTestUtils.setField(store, "legacyOracle", true);
            store.put(PATH, "original", false);
            Long id = database.queryOne(WhereBuild.get(), SysE4jJdbcRegData.class).getId();
            assertTrue(id < 0);
            store.put(PATH, "updated", false);
            assertEquals(id, database.queryOne(WhereBuild.get(), SysE4jJdbcRegData.class).getId());
        }
    }

    /**
     * 多个独立客户端在同一个空库上同时初始化并写同一路径，确认唯一约束和冲突重试生效。
     *
     * @throws Exception 初始化、并发写入或等待线程退出失败
     */
    @Test
    void initializesAndWritesOnePathConcurrently() throws Exception {
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        var pool = Easy4jThreads.newFixedThreadPool(CLIENT_COUNT, "registry-start-");
        var barrier = new CyclicBarrier(CLIENT_COUNT);
        try {
            var results = IntStream.range(0, CLIENT_COUNT).mapToObj(index -> pool.submit(() -> {
                try (var store = new JdbcRegistryStore(() -> source)) {
                    barrier.await(WAIT_SECONDS, TimeUnit.SECONDS);
                    assertTrue(store.initialize());
                    barrier.await(WAIT_SECONDS, TimeUnit.SECONDS);
                    store.put(PATH, Integer.toString(index), false);
                    return store.exists(PATH);
                }
            })).toList();
            for (var result : results) {
                assertTrue(result.get(WAIT_SECONDS, TimeUnit.SECONDS));
            }
            var database = OrmFactory.getInternal(source, config -> config.setPrintSqlIs(false));
            assertEquals(1, database.count(WhereBuild.get(), SysE4jJdbcRegData.class));
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(WAIT_SECONDS, TimeUnit.SECONDS));
        }
    }

    /**
     * 路径中的通配符必须按字面量匹配，跨批次快照需保留父目录和自身，清理不可误删近似目录及持久记录。
     */
    @Test
    void keepsLiteralPathBoundariesWhenReadingAndExpiring() {
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        List<String> paths = IntStream.range(0, PATH_COUNT).mapToObj(i -> PATH + i + "/!_%[").toList();
        try (var store = new JdbcRegistryStore(() -> source)) {
            assertTrue(store.initialize());
            for (String path : paths) {
                store.put(path, "policy", false);
                store.put(path + "/worker", "live", true);
            }
            var snapshots = store.snapshots(paths);
            assertEquals(paths, List.copyOf(snapshots.keySet()));
            for (String path : paths) {
                assertEquals(Map.of(path, "policy", path + "/worker", "live"), snapshots.get(path));
            }
            String similar = PATH + "0/!xy[/worker";
            store.put(similar, "other", true);
            String first = paths.get(0);
            store.put(first + "/persistent", "policy", false);
            store.deleteExpired(first, SystemClock.now() + TimeUnit.DAYS.toMillis(1));
            assertEquals("other", store.get(similar));
            assertEquals("policy", store.get(first + "/persistent"));
            assertEquals("live", store.get(paths.get(1) + "/worker"));
            assertFalse(store.exists(first + "/worker"));
        }
    }
}
