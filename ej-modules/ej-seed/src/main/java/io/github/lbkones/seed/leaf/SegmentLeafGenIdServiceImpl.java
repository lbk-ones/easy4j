/**
 * Copyright (c) 2025, libokun(2100370548@qq.com). All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * <p>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.lbkones.seed.leaf;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.core.LogUtil;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.spring.SpringUtil;
import io.github.lbkones.context.AutoRegisterContext;
import io.github.lbkones.context.Easy4jContext;
import io.github.lbkones.context.api.seed.LeafSeed;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.core.env.Environment;

import jakarta.annotation.Resource;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;


/**
 * 按业务键分配数据库号段。允许自动建表时预加载并定时刷新业务键，
 * 关闭时只在业务显式取号且缓存未命中时读取已部署的表。应用销毁时终止刷新和预取线程。
 *
 * @author bokun.li
 * @date 2025-05
 */
public class SegmentLeafGenIdServiceImpl extends LeafSeed
        implements LeafGenIdService, AutoRegisterContext, DisposableBean {
    @Resource
    private LeafAllocDao leafAllocDao;
    @Resource
    private Environment environment;
    private boolean loadOnDemand;
    private ScheduledExecutorService refreshExecutor;

    private static final Logger logger = LoggerFactory.getLogger(SegmentLeafGenIdServiceImpl.class);

    /**
     * 最大步长不超过100,0000
     */
    private static final int MAX_STEP = 1000000;
    /**
     * 一个Segment维持时间为15分钟
     */
    private static final long SEGMENT_DURATION = 15 * 60 * 1000L;
    private ExecutorService service = Easy4jThreads.newThreadPool(5, Integer.MAX_VALUE, 60L, TimeUnit.SECONDS,
            new SynchronousQueue<>(), new UpdateThreadFactory(), new ThreadPoolExecutor.AbortPolicy());
    private volatile boolean initOK = false;
    private Map<String, SegmentBuffer> cache = new ConcurrentHashMap<>();


    public static class UpdateThreadFactory implements ThreadFactory {

        private static int threadInitNumber = 0;

        private static synchronized int nextThreadNum() {
            return threadInitNumber++;
        }

        @Override
        public Thread newThread(Runnable r) {
            return Easy4jThreads.newThread(r, "Thread-Segment-Update-" + nextThreadNum(), Thread.currentThread().isDaemon());
        }
    }

    /**
     * 启动号段服务。禁用自动建表时同时跳过首次扫描和每分钟刷新线程。
     *
     * @return 允许接受取号请求时返回真
     */
    @Override
    public synchronized boolean init() {
        if (initOK) return true;
        loadOnDemand = Easy4j.isDbAutoDdlDisabled(environment);
        if (!loadOnDemand) {
            updateCacheFromDb();
            refreshExecutor = Easy4jThreads.newSingleThreadScheduledExecutor(
                    "check-idCache-thread-", task -> Easy4jThreads.newThread(task, "check-idCache-thread", true));
            refreshExecutor.scheduleWithFixedDelay(this::updateCacheFromDb, 60, 60, TimeUnit.SECONDS);
        }
        initOK = true;
        logger.info(LogUtil.compact("LEAF分布式主键初始化结束"));
        return initOK;
    }

    /**
     * 容器关闭时停止本实例的后台任务，防止应用重启后旧线程继续访问号段表。
     */
    @Override
    public synchronized void destroy() {
        if (refreshExecutor != null) {
            refreshExecutor.shutdownNow();
        }
        service.shutdownNow();
    }


    /**
     * 对照数据库中的业务键更新缓存。查询失败时保留已有号段，允许下一次刷新重试。
     */
    private void updateCacheFromDb() {
        try {
            List<String> dbTags = leafAllocDao.getAllTags();
            if (dbTags == null || dbTags.isEmpty()) {
                return;
            }
            List<String> cacheTags = new ArrayList<String>(cache.keySet());
            Set<String> insertTagsSet = new HashSet<>(dbTags);
            Set<String> removeTagsSet = new HashSet<>(cacheTags);
            /*
             * 仅初始化新业务键，保留已分配号段的使用进度。
             */
            for (String tmp : cacheTags) {
                if (insertTagsSet.contains(tmp)) {
                    insertTagsSet.remove(tmp);
                }
            }
            for (String tag : insertTagsSet) {
                SegmentBuffer buffer = new SegmentBuffer();
                buffer.setKey(tag);
                Segment segment = buffer.getCurrent();
                segment.setValue(new AtomicLong(0));
                segment.setMax(0);
                segment.setStep(0);
                cache.put(tag, buffer);
                logger.info("Add tag {} from db to IdCache, SegmentBuffer {}", tag, buffer);
            }
            /*
             * 移除已从数据库注销的业务键。
             */
            for (String tmp : dbTags) {
                if (removeTagsSet.contains(tmp)) {
                    removeTagsSet.remove(tmp);
                }
            }
            for (String tag : removeTagsSet) {
                cache.remove(tag);
                logger.info("Remove tag {} from IdCache", tag);
            }
        } catch (Exception e) {
            logger.warn("update cache from db exception", e);
        }
    }

    /**
     * 从业务键的当前号段分配主键，启动期间最多等待三秒。
     *
     * @param key 号段表中配置的非空业务键
     * @return 分配的主键，初始化超时、业务键不存在或号段不可用时返回空
     */
    @Override
    public Long get(final String key) {
        if (!initOK) {
            int count = 1;
            do {
                logger.info("leaf未初始化完毕，尝试等待...." + count + "次");
                try {
                    TimeUnit.SECONDS.sleep(1L);
                    if (initOK) {
                        break;
                    }
                } catch (InterruptedException ignored) {
                } finally {
                    count++;
                }
            } while (count <= 3);
            if (!initOK) {
                return null;
            }
        }
        /*
         * 按需加载时串行处理缓存未命中，避免并发首次取号时覆盖已分配的号段。
         */
        if (loadOnDemand && !cache.containsKey(key)) {
            synchronized (cache) {
                if (!cache.containsKey(key)) {
                    updateCacheFromDb();
                }
            }
        }
        SegmentBuffer buffer = cache.get(key);
        if (buffer != null) {
            if (!buffer.isInitOk()) {
                synchronized (buffer) {
                    if (!buffer.isInitOk()) {
                        try {
                            updateSegmentFromDb(key, buffer.getCurrent());
                            logger.info("Init buffer. Update leafkey {} {} from db", key, buffer.getCurrent());
                            buffer.setInitOk(true);
                        } catch (Exception e) {
                            logger.warn("Init buffer {} exception", buffer.getCurrent(), e);
                        }
                    }
                }
            }
            return getIdFromSegmentBuffer(buffer);
        } else {
            logger.info("leaf未配置该key【" + key + "】");
        }
        return null;
    }

    //  更新Segment
    private void updateSegmentFromDb(String key, Segment segment) {
        SegmentBuffer buffer = segment.getBuffer();
        LeafAllocDomain leafAlloc;
        if (!buffer.isInitOk()) {
            leafAlloc = leafAllocDao.updateMaxIdAndGetLeafAlloc(key);
            buffer.setStep(leafAlloc.getStep());
            buffer.setMinStep(leafAlloc.getStep());//leafAlloc中的step为DB中的step
        } else if (buffer.getUpdateTimestamp() == 0) {
            leafAlloc = leafAllocDao.updateMaxIdAndGetLeafAlloc(key);
            buffer.setUpdateTimestamp(System.currentTimeMillis());
            buffer.setStep(leafAlloc.getStep());
            buffer.setMinStep(leafAlloc.getStep());//leafAlloc中的step为DB中的step
        } else {
            long duration = System.currentTimeMillis() - buffer.getUpdateTimestamp();
            long nextStep = buffer.getStep();
            if (duration < SEGMENT_DURATION) {
                if (nextStep * 2 > MAX_STEP) {
                    //do nothing
                } else {
                    nextStep = nextStep * 2;
                }
            } else if (duration < SEGMENT_DURATION * 2) {
                //do nothing with nextStep
            } else {
                nextStep = nextStep / 2 >= buffer.getMinStep() ? nextStep / 2 : nextStep;
            }
            logger.info("leafKey[{}], step[{}], duration[{}mins], nextStep[{}]", key, buffer.getStep(), String.format("%.2f", ((double) duration / (1000 * 60))), nextStep);
            LeafAllocDomain temp = new LeafAllocDomain();
            temp.setBizTag(key);
            temp.setStep(nextStep);
            leafAlloc = leafAllocDao.updateMaxIdByCustomStepAndGetLeafAlloc(temp);
            buffer.setUpdateTimestamp(System.currentTimeMillis());
            buffer.setStep(nextStep);
            buffer.setMinStep(leafAlloc.getStep());//leafAlloc的step为DB中的step
        }
        // must set value before set max
        long value = leafAlloc.getMaxId() - buffer.getStep();
        segment.getValue().set(value);
        segment.setMax(leafAlloc.getMaxId());
        segment.setStep(buffer.getStep());
    }

    // 从缓存区中获取ID
    private Long getIdFromSegmentBuffer(final SegmentBuffer buffer) {
        while (true) {
            buffer.rLock().lock();
            try {
                final Segment segment = buffer.getCurrent();
                if (!buffer.isNextReady() && (segment.getIdle() < 0.9 * segment.getStep()) && buffer.getThreadRunning().compareAndSet(false, true)) {
                    service.execute(() -> {
                        Segment next = buffer.getSegments()[buffer.nextPos()];
                        boolean updateOk = false;
                        try {
                            updateSegmentFromDb(buffer.getKey(), next);
                            updateOk = true;
                            logger.info("update segment {} from db {}", buffer.getKey(), next);
                        } catch (Exception e) {
                            logger.warn(buffer.getKey() + " updateSegmentFromDb exception", e);
                        } finally {
                            if (updateOk) {
                                buffer.wLock().lock();
                                buffer.setNextReady(true);
                                buffer.getThreadRunning().set(false);
                                buffer.wLock().unlock();
                            } else {
                                buffer.getThreadRunning().set(false);
                            }
                        }
                    });
                }
                long value = segment.getValue().getAndIncrement();
                if (value < segment.getMax()) {
                    return value;
                }
            } finally {
                buffer.rLock().unlock();
            }
            waitAndSleep(buffer);
            buffer.wLock().lock();
            try {
                final Segment segment = buffer.getCurrent();
                long value = segment.getValue().getAndIncrement();
                if (value < segment.getMax()) {
                    return value;
                }
                if (buffer.isNextReady()) {
                    buffer.switchPos();
                    buffer.setNextReady(false);
                } else {
                    logger.error("Both two segments in {} are not ready!", buffer);
                    return null;
                }
            } finally {
                buffer.wLock().unlock();
            }
        }
    }

    private void waitAndSleep(SegmentBuffer buffer) {
        int roll = 0;
        while (buffer.getThreadRunning().get()) {
            roll += 1;
            if (roll > 10000) {
                try {
                    TimeUnit.MILLISECONDS.sleep(10);
                    break;
                } catch (InterruptedException e) {
                    logger.warn("Thread {} Interrupted", Thread.currentThread().getName());
                    break;
                }
            }
        }
    }

    @Override
    public void registerToContext(Easy4jContext easy4jContext) {
        LeafSeed bean = SpringUtil.getBean(LeafSeed.class);
        easy4jContext.register(bean);
    }
}
