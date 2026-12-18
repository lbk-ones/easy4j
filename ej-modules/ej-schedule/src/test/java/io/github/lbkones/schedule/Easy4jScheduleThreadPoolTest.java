package io.github.lbkones.schedule;

import io.github.lbkones.pure.concurrent.Easy4jThreads;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.quartz.SchedulerConfigException;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 验证 Quartz 工作池保留平台线程属性，并按任务容量和关闭选项管理线程生命周期。
 */
class Easy4jScheduleThreadPoolTest {
    /**
     * 占满唯一工作线程，确认池等待容量，关闭会唤醒等待者并允许已接收的任务完成。
     *
     * @throws Exception 初始化、等待同步信号或读取线程状态失败
     */
    @Test
    void keepsPlatformThreadSettingsAndDrainsWorkWhenClosed() throws Exception {
        var pool = new Easy4jScheduleThreadPool();
        pool.setThreadCount(1);
        pool.setThreadNamePrefix("schedule-test");
        pool.setThreadPriority(Thread.NORM_PRIORITY + 1);
        pool.setMakeThreadsDaemons(true);
        pool.setThreadsInheritContextClassLoaderOfInitializingThread(true);
        pool.initialize();

        var running = new CompletableFuture<Thread>();
        var release = new CountDownLatch(1);
        try {
            assertEquals(1, pool.blockForAvailableThreads());
            assertTrue(pool.runInThread(() -> {
                running.complete(Thread.currentThread());
                try {
                    release.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
            Thread worker = running.get(5, TimeUnit.SECONDS);
            assertSame(Thread.class, worker.getClass());
            assertTrue(worker.getName().startsWith("schedule-test-"));
            assertTrue(worker.isDaemon());
            assertEquals(Thread.NORM_PRIORITY + 1, worker.getPriority());
            assertSame(Thread.currentThread().getThreadGroup(), worker.getThreadGroup());
            assertSame(Thread.currentThread().getContextClassLoader(), worker.getContextClassLoader());
            assertFalse(pool.runInThread(() -> {}));

            var waiting = new CompletableFuture<Integer>();
            Easy4jThreads.startThread(() -> waiting.complete(pool.blockForAvailableThreads()),
                    "schedule-test-wait", true);
            assertThrows(TimeoutException.class, () -> waiting.get(100, TimeUnit.MILLISECONDS));
            pool.shutdown(false);
            assertEquals(0, waiting.get(5, TimeUnit.SECONDS));
            assertTrue(worker.isAlive());
            assertFalse(pool.runInThread(() -> {}));

            var terminated = new CountDownLatch(1);
            Easy4jThreads.startThread(() -> {
                pool.shutdown(true);
                terminated.countDown();
            }, "schedule-test-shutdown", true);
            assertFalse(terminated.await(100, TimeUnit.MILLISECONDS));
            release.countDown();
            assertTrue(terminated.await(5, TimeUnit.SECONDS));
            worker.join(5_000);
            assertFalse(worker.isAlive());
        } finally {
            release.countDown();
            pool.shutdown(true);
        }
    }

    /**
     * 验证线程数和优先级不符合 Quartz 工作池要求时，初始化直接报告配置错误。
     *
     * @param count 工作线程数，至少为 1
     * @param priority 工作线程优先级，有效范围为 1 到 10
     */
    @ParameterizedTest
    @CsvSource({"0, 5", "1, 11"})
    void rejectsInvalidWorkerSettings(int count, int priority) {
        var pool = new Easy4jScheduleThreadPool();
        pool.setThreadCount(count);
        pool.setThreadPriority(priority);
        assertThrows(SchedulerConfigException.class, pool::initialize);
        assertEquals(0, pool.blockForAvailableThreads());
    }
}
