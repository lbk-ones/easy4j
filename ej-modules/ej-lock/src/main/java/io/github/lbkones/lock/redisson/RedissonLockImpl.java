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
package io.github.lbkones.lock.redisson;

import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.spring.SpringUtil;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.context.api.lock.RedissonLock;
import org.redisson.RedissonMultiLock;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;

import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 通过 Redisson 在当前线程按嵌套顺序管理单锁及多锁。锁由获取它的线程释放，
 * 客户端的关闭由所属应用负责。
 *
 * @author bokun.li
 * @date 2025-06-07 15:02:57
 */
public class RedissonLockImpl implements RedissonLock {

    /*
     * Redisson 的锁所有权包含线程编号。向异步子任务传递可变栈会让它弹出父线程的锁。
     */
    public ThreadLocal<Deque<RLock>> queueLock = new ThreadLocal<>();

    private volatile RedissonClient redissonClient;

    public void putQueue(RLock rLock) {
        if (null == rLock) return;
        Deque<RLock> rLocks = queueLock.get();
        if (null == rLocks) {
            rLocks = new ConcurrentLinkedDeque<>();
            queueLock.set(rLocks);
        }
        rLocks.addLast(rLock);
    }

    public RLock getLastLock() {
        Deque<RLock> rLocks = queueLock.get();
        if (null != rLocks) {
            return rLocks.pollLast();
        }
        return null;
    }

    public RedissonClient get() {
        if (redissonClient == null) {
            synchronized (RedissonLockImpl.class) {
                if (redissonClient == null) {
                    redissonClient = SpringUtil.getBean(RedissonClient.class);
                }
            }
        }
        if (redissonClient == null) {
            throw new EasyException("redis is not enable!");
        }
        return redissonClient;
    }


    @Override
    public void lock(String key, Integer expire) {
        RLock lock = get().getLock(key);
        boolean b;
        try {
            b = lock.tryLock(-1, expire, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            b = false;
        }
        if (!b) {
            throw EasyException.wrap(BusCode.A00042, key);
        } else {
            putQueue(lock);
        }
    }

    /**
     * 释放当前线程最近取得的一层锁。多锁回调与单锁共用同一栈，需按获取的逆序释放。
     *
     * @param key 单锁的资源标识，不匹配时保留当前锁，多锁及回调方式传空
     * @throws IllegalMonitorStateException 锁已过期或当前线程没有所有权
     */
    @Override
    public void unLock(String key) {
        var locks = queueLock.get();
        if (locks == null || locks.isEmpty()) {
            return;
        }
        /*
         * 内层获取单锁失败后，调用方的 finally 仍可能携带该键请求解锁，不能误释放外层。
         */
        if (key != null && (locks.getLast() instanceof RedissonMultiLock || !key.equals(locks.getLast().getName()))) {
            return;
        }
        RLock lastLock = getLastLock();
        /*
         * 内层回调异常结束时仍由外层 finally 释放外层锁。只清理已弹空的栈，
         * 即使底层解锁抛出异常，也不把空栈留给复用此线程的下一个请求。
         */
        if (locks.isEmpty()) {
            queueLock.remove();
        }
        lastLock.unlock();
    }

    @Override
    public void lock(List<String> key, int expireSecond) {
        if (ListTs.isEmpty(key)) return;
        RLock multiLock = multiLock(key, false);
        if (multiLock == null) return;
        boolean b;
        try {
            b = multiLock.tryLock(-1, expireSecond, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            b = false;
        }
        if (!b) {
            throw EasyException.wrap(BusCode.A00042, Arrays.toString(key.toArray(new String[]{})));
        } else {
            putQueue(multiLock);
        }
    }

    private RLock multiLock(List<String> key, boolean isFair) {
        RedissonClient redissonClient1 = get();
        List<RLock> objects = ListTs.newArrayList();
        for (String s : key) {
            if (StrUtil.isBlank(s)) continue;
            RLock lock;
            if (isFair) {
                lock = redissonClient1.getFairLock(s);
            } else {
                lock = redissonClient1.getLock(s);
            }
            objects.add(lock);
        }
        if (ListTs.isEmpty(objects)) return null;
        if (objects.size() == 1) {
            return ListTs.get(objects, 0);
        }
        return redissonClient1.getMultiLock(objects.toArray(new RLock[]{}));
    }

    @Override
    public void lock(List<String> key, boolean isFaire, int expireSecond) {
        if (ListTs.isEmpty(key)) return;

        RLock multiLock = multiLock(key, isFaire);
        if (null == multiLock) return;
        boolean b;
        try {
            b = multiLock.tryLock(-1, expireSecond, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            b = false;
        }
        if (!b) {
            throw EasyException.wrap(BusCode.A00042, Arrays.toString(key.toArray(new String[]{})));
        } else {
            putQueue(multiLock);
        }
    }

    @Override
    public <R> R lockSupplier(List<String> key, boolean isSpin, boolean isFaire, int expireSecond, Supplier<R> function) {
        RLock rLock = multiLock(key, isFaire);
        if (null == rLock) {
            return function.get();
        }
        boolean b = false;
        try {
            if (isSpin) {
                b = rLock.tryLock(50, expireSecond, TimeUnit.SECONDS);
            } else {
                b = rLock.tryLock(-1, expireSecond, TimeUnit.SECONDS);
            }
        } catch (InterruptedException ignored) {
        }
        R r;
        if (b) {
            putQueue(rLock);
            try {
                r = function.get();
            } finally {
                unLock(null);
            }
        } else {
            throw EasyException.wrap(BusCode.A00042, Arrays.toString(key.toArray(new String[]{})));
        }
        return r;
    }

    @Override
    public <T> void lockConsumer(List<String> key, boolean isSpin, boolean isFaire, int expireSecond, T params, Consumer<T> function) {
        RLock rLock = multiLock(key, isFaire);
        if (null == rLock) {
            function.accept(params);
            return;
        }
        boolean b = false;
        try {
            if (isSpin) {
                b = rLock.tryLock(50, expireSecond, TimeUnit.SECONDS);
            } else {
                b = rLock.tryLock(-1, expireSecond, TimeUnit.SECONDS);
            }
        } catch (InterruptedException ignored) {
        }
        if (b) {
            putQueue(rLock);
            try {
                function.accept(params);
            } finally {
                unLock(null);
            }
        } else {
            throw EasyException.wrap(BusCode.A00042, Arrays.toString(key.toArray(new String[]{})));
        }

    }

    @Override
    public void tryLock(List<String> key, boolean isSpin, boolean isFaire, int expireTime) {
        RLock rLock = multiLock(key, isFaire);
        if (null == rLock) {
            return;
        }
        boolean b = false;
        try {
            if (isSpin) {
                b = rLock.tryLock(50, expireTime, TimeUnit.SECONDS);
            } else {
                b = rLock.tryLock(-1, expireTime, TimeUnit.SECONDS);
            }
        } catch (InterruptedException ignored) {
        }
        if (b) {
            putQueue(rLock);
        } else {
            throw EasyException.wrap(BusCode.A00042, Arrays.toString(key.toArray(new String[]{})));
        }
    }

    @Override
    public void unlock(List<String> key) {
        unLock(null);
    }
}