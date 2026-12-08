package io.github.lbkones.pure;

import java.lang.reflect.Method;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

public final class Easy4jThreads {
    public static final String ENABLE_PROPERTY = "easy4j.virtual-threads.enable";

    private static final ThreadFactory VIRTUAL_THREADS = loadVirtualThreadFactory();

    private Easy4jThreads() {
    }

    public static boolean isNotSupportVirtual() {
        return VIRTUAL_THREADS == null || !Boolean.getBoolean(ENABLE_PROPERTY);
    }

    public static Thread newThread(Runnable task, String name, boolean daemon) {
        return newThread(task, name, () -> {
            Thread thread = new Thread(task, name);
            thread.setDaemon(daemon);
            return thread;
        });
    }

    public static Thread newThread(Runnable task, String name, Supplier<Thread> platformThread) {
        if (isNotSupportVirtual()) {
            return platformThread.get();
        }
        Thread thread = VIRTUAL_THREADS.newThread(task);
        thread.setName(name);
        return thread;
    }

    public static Thread startThread(Runnable task, String name, boolean daemon) {
        Thread thread = newThread(task, name, daemon);
        thread.start();
        return thread;
    }

    public static void addShutdownHook(Runnable task, String name) {
        Runtime.getRuntime().addShutdownHook(newThread(task, name, false));
    }

    public static ThreadFactory threadFactory(String prefix, ThreadFactory platformFactory) {
        if (isNotSupportVirtual()) {
            return platformFactory;
        }
        AtomicLong number = new AtomicLong(1);
        return task -> {
            Thread thread = VIRTUAL_THREADS.newThread(task);
            thread.setName(prefix + number.getAndIncrement());
            return thread;
        };
    }

    public static ThreadFactory threadFactory(String prefix, boolean daemon) {
        AtomicLong number = new AtomicLong(1);
        ThreadFactory platformFactory = Executors.defaultThreadFactory();
        return threadFactory(prefix, task -> {
            Thread thread = platformFactory.newThread(task);
            thread.setName(prefix + number.getAndIncrement());
            thread.setDaemon(daemon);
            return thread;
        });
    }

    public static ExecutorService newFixedThreadPool(int size, String prefix) {
        return Executors.newFixedThreadPool(size, threadFactory(prefix, Executors.defaultThreadFactory()));
    }

    public static ExecutorService newCachedThreadPool(String prefix) {
        return Executors.newCachedThreadPool(threadFactory(prefix, Executors.defaultThreadFactory()));
    }

    public static ExecutorService newSingleThreadExecutor(String prefix, ThreadFactory platformFactory) {
        return Executors.newSingleThreadExecutor(threadFactory(prefix, platformFactory));
    }

    public static ScheduledExecutorService newSingleThreadScheduledExecutor(String prefix, ThreadFactory platformFactory) {
        return Executors.newSingleThreadScheduledExecutor(threadFactory(prefix, platformFactory));
    }

    public static ThreadPoolExecutor newThreadPool(int coreSize, int maxSize, long keepAlive, TimeUnit unit,
                                                   BlockingQueue<Runnable> queue, ThreadFactory factory,
                                                   RejectedExecutionHandler rejectionHandler) {
        return new ThreadPoolExecutor(coreSize, maxSize, keepAlive, unit, queue, factory, rejectionHandler);
    }

    private static ThreadFactory loadVirtualThreadFactory() {
        try {
            Method ofVirtual = Thread.class.getMethod("ofVirtual");
            // Invoke the public builder interface so no access to JDK internals is needed.
            Method factory = ofVirtual.getReturnType().getMethod("factory");
            return (ThreadFactory) factory.invoke(ofVirtual.invoke(null));
        } catch (NoSuchMethodException e) {
            return null;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Failed to initialize the virtual thread factory", e);
        }
    }
}
