package io.github.lbkones.seed.leaf;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.context.Easy4jContext;
import io.github.lbkones.dbaccess.OrmInternal;
import io.github.lbkones.seed.CommonKey;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.test.util.ReflectionTestUtils;

import javax.sql.DataSource;
import java.util.List;
import java.util.concurrent.ScheduledExecutorService;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 通过实际号段模块装配验证启动阶段不会使用工作节点表和号段表。
 */
class SegmentLeafGenIdServiceTest {
    /**
     * 默认仍执行首次扫描，重复初始化复用同一任务，容器关闭后不能遗留周期轮询。
     */
    @Test
    void shutsDownDefaultRefreshWithTheApplication() {
        var dao = mock(LeafAllocDao.class);
        var service = new SegmentLeafGenIdServiceImpl();
        ReflectionTestUtils.setField(service, "leafAllocDao", dao);
        try {
            assertTrue(service.init());
            assertTrue(service.init());
            verify(dao).getAllTags();
        } finally {
            service.destroy();
        }
        var executor = (ScheduledExecutorService) ReflectionTestUtils.getField(service, "refreshExecutor");
        assertTrue(executor.isShutdown());
    }

    /**
     * 预建的号段表只在业务主动取号时访问，同一业务键的后续请求复用当前号段。
     */
    @Test
    void loadsExistingSegmentsOnDemand() {
        var dao = mock(LeafAllocDao.class);
        var row = new LeafAllocDomain();
        row.setStep(100L);
        row.setMaxId(500L);
        when(dao.getAllTags()).thenReturn(List.of("order"));
        when(dao.updateMaxIdAndGetLeafAlloc("order")).thenReturn(row);
        new ApplicationContextRunner()
                .withBean(LeafAllocDao.class, () -> dao)
                .withBean(SegmentLeafGenIdServiceImpl.class)
                .withPropertyValues("easy4j.disabled.db.autoddl=true")
                .run(context -> {
                    var service = context.getBean(SegmentLeafGenIdServiceImpl.class);
                    assertTrue(service.init());
                    verifyNoInteractions(dao);
                    assertEquals(400L, service.get("order"));
                    assertEquals(401L, service.get("order"));
                    verify(dao).getAllTags();
                });
    }

    /**
     * 显式指定最大节点号，确认不查询或写入节点表，且号段初始化不会启动刷新线程。
     */
    @Test
    void startsWithoutDatabaseOrRefreshTaskWhenDisabled() {
        DataSource source = mock(DataSource.class);
        new ApplicationContextRunner()
                .withBean(DataSource.class, () -> source)
                .withUserConfiguration(Config.class)
                .withPropertyValues("easy4j.disabled.db.autoddl=true", "easy4j.seed-worker-id=31")
                .run(context -> {
                    try (var ignored = Easy4j.useEnvironment(context.getEnvironment())) {
                        assertTrue(new SeedSqlFileSpi().collect().isEmpty());
                    }
                    var registry = mock(Easy4jContext.class);
                    try (var threads = mockStatic(Easy4jThreads.class);
                         var orm = mockStatic(OrmInternal.class)) {
                        var runner = context.getBean(StarterRunner.class);
                        runner.registerToContext(registry);
                        runner.run();
                        verify(registry).register(CommonKey.getCommonKey());
                        long id = CommonKey.getCommonKey().nextIdLong();
                        assertEquals(31L, (id >>> 12) & 31L);
                        assertEquals(2L, (id >>> 17) & 31L);
                        assertTrue(CommonKey.gennerLong() > id);
                        threads.verifyNoInteractions();
                        orm.verifyNoInteractions();
                        verifyNoInteractions(source);
                    }
                });
    }
}
