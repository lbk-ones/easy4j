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
package io.github.lbkones.config.api;

import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.collection.TupleUtil.Tuple;
import io.github.lbkones.pure.math.RandomUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.concurrent.MonitoredBlockingQueue;
import io.github.lbkones.pure.text.SP;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * 配置中心监听默认实现
 * 可以监听配置中心的值变化，一个key可以被重复监听
 *
 * @author bokun.li
 * @date 2025/9/24
 */
public abstract class AbstractConfigCenter implements ConfigCenter {

    // logger
    private final Logger logger = LoggerFactory.getLogger(this.getClass());

    // callback cache
    protected final Map<String, ConfigCallbackFunction> cacheKeyMap = new ConcurrentHashMap<>();

    // last key map
    protected final Map<String, String> oldKeyMap = new ConcurrentHashMap<>();

    protected final Map<String, String> newKeyMap = new ConcurrentHashMap<>();

    // key vs List<String>
    protected final Map<String, List<String>> keyVsKey = new ConcurrentHashMap<>();

    // queue
    protected final MonitoredBlockingQueue<Tuple> queue = new MonitoredBlockingQueue<>(new LinkedBlockingQueue<>());

    // is init
    private boolean init = false;
    private final Thread consumer;


    /**
     * 启动配置中心专用的异步回调线程。
     */
    public AbstractConfigCenter() {
        consumer = Easy4jThreads.startThread(() -> {
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    Tuple take = queue.take();
                    if (logger.isDebugEnabled()) {
                        logger.debug(queue.getMetrics().toString());
                    }
                    String key = take.get(0, String.class);
                    String value = take.get(1, String.class);
                    String operateType = take.get(2, String.class);
                    String keyName = take.get(3, String.class);
                    ConfigCallbackFunction configCallbackFunction = cacheKeyMap.get(key);
                    if (null != configCallbackFunction) {
                        try {
                            invokeCallback(configCallbackFunction, keyName, value, operateType);
                        } catch (Throwable e) {
                            if (logger.isErrorEnabled()) {
                                logger.error("take thread result handler ", e);
                            }
                        }
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }catch (Exception e2){
                    if (logger.isErrorEnabled()) {
                        logger.error("config-center-queue-take-thread appear unknown exception", e2);
                    }
                }
            }
        }, "config-center-queue-take-thread", true);
    }

    /**
     * 默认获取值的方式
     *
     * @author bokun.li
     * @date 2025/9/24
     */
    public abstract String defaultGet(String key);

    /**
     * 合并本次收到的配置键值并通知发生变化的订阅者。
     *
     * @param values 待写入的配置键值
     */
    public synchronized void change(Map<String, String> values) {
        if (values != null && !values.isEmpty()) {
            values.forEach(this::update);
            init = true;
        }
    }

    /**
     * 删除已失效的订阅键，再合并本次读取的配置值。
     *
     * @param removed 候选删除的订阅键集合
     * @param values 待写入的配置键值
     */
    public synchronized void replace(Set<String> removed, Map<String, String> values) {
        for (String key : removed) {
            if (!values.containsKey(key)) {
                update(key, null);
            }
        }
        change(values);
    }

    /**
     * 更新单个缓存键，值发生变化时将对应回调加入队列。
     *
     * @param key 配置键或待更新数据标识
     * @param value 配置值，删除键时为空
     */
    private void update(String key, String value) {
        String previous;
        if (value == null) {
            previous = newKeyMap.remove(key);
            oldKeyMap.remove(key);
        } else {
            previous = newKeyMap.put(key, value);
            oldKeyMap.put(key, value);
        }
        if (!StrUtil.equals(previous, value)) {
            List<String> subscriptions = keyVsKey.get(key);
            if (subscriptions != null) {
                for (String subscription : subscriptions) {
                    // 回调通过队列执行，避免订阅者阻塞配置写入。
                    String changeType = init ? SysConstant.CONFIG_CHANGE_UPDATE : SysConstant.CONFIG_CHANGE_INITIAL;
                    queue.add(new Tuple(subscription, value, changeType, key));
                }
            }
        }
    }

    /**
     * 执行单条订阅回调，供子类绑定其所属环境后调用。
     *
     * @param callback 要执行的配置订阅回调
     * @param key 配置键或待更新数据标识
     * @param value 配置值，删除键时为空
     * @param kind 配置通知类型，例如初始化或后续变更
     */
    protected void invokeCallback(ConfigCallbackFunction callback, String key, String value, String kind) {
        callback.callback(key, value, kind);
    }

    /**
     * 中断回调线程并清理待处理任务与订阅记录。
     */
    public void close() {
        consumer.interrupt();
        queue.clear();
        cacheKeyMap.clear();
        keyVsKey.clear();
    }

    public synchronized String subscribe(String key, ConfigCallbackFunction configCallbackFunction) {
        final String originKey = key;
        if (null != key) {
            List<String> strings = keyVsKey.get(originKey);
            if (null == strings) {
                strings = new CopyOnWriteArrayList<>();
                keyVsKey.put(originKey, strings);
            }
            key = key + SP.DOT + System.currentTimeMillis() + SP.DOT + RandomUtil.randomString(5);
            strings.add(key);
            cacheKeyMap.putIfAbsent(key, configCallbackFunction);
        }
        return get(originKey);
    }

    @Override
    public synchronized Map<String, String> subscribe(List<String> key, ConfigCallbackFunction configCallbackFunction) {
        Map<String, String> resMap = MapUtil.newHashMap();
        for (String s : key) {
            String s1 = get(s);
            resMap.put(s, s1);
        }
        for (String s : key) {
            subscribe(s, configCallbackFunction);
        }
        return resMap;
    }

    @Override
    public Map<String, String> get(List<String> keys) {
        Map<String, String> res = MapUtil.newHashMap();
        if (ListTs.isEmpty(keys)) return res;
        for (String key : keys) {
            String s = newKeyMap.get(key);
            if (null == s) {
                String s1 = defaultGet(s);
                res.put(key, s1);
            }
        }
        return res;
    }

    @Override
    public String get(String keys) {
        if (StrUtil.isBlank(keys)) return null;
        String res = newKeyMap.get(keys);
        if (res == null) {
            res = defaultGet(keys);
        }
        return res;
    }
}
