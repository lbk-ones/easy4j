package io.github.lbkones.config.api;

import io.github.lbkones.pure.Easy4jThreads;
import cn.hutool.core.lang.Tuple;
import cn.hutool.core.util.RandomUtil;
import cn.hutool.core.util.StrUtil;
import com.google.common.collect.Maps;
import easy4j.infra.common.utils.ListTs;
import easy4j.infra.common.utils.MonitoredBlockingQueue;
import easy4j.infra.common.utils.SP;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;
import java.util.Set;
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
    protected final Map<String, ConfigCallbackFunction> cacheKeyMap = Maps.newConcurrentMap();

    // last key map
    protected final Map<String, String> oldKeyMap = Maps.newConcurrentMap();

    protected final Map<String, String> newKeyMap = Maps.newConcurrentMap();

    // key vs List<String>
    protected final Map<String, List<String>> keyVsKey = Maps.newConcurrentMap();

    // queue
    protected final MonitoredBlockingQueue<Tuple> queue = new MonitoredBlockingQueue<>(new LinkedBlockingQueue<>());

    // is init
    private boolean init = false;
    private final Thread consumer;


    public AbstractConfigCenter() {
        consumer = Easy4jThreads.startThread(() -> {
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    Tuple take = queue.take();
                    if (logger.isDebugEnabled()) {
                        logger.debug(queue.getMetrics().toString());
                    }
                    String key = take.get(0);
                    String value = take.get(1);
                    String operateType = take.get(2);
                    String keyName = take.get(3);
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

    public synchronized void change(Map<String, String> values) {
        if (values != null && !values.isEmpty()) {
            values.forEach(this::update);
            init = true;
        }
    }

    public synchronized void replace(Set<String> removed, Map<String, String> values) {
        for (String key : removed) {
            if (!values.containsKey(key)) {
                update(key, null);
            }
        }
        change(values);
    }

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
                    queue.add(new Tuple(subscription, value, init ? "2" : "1", key));
                }
            }
        }
    }

    protected void invokeCallback(ConfigCallbackFunction callback, String key, String value, String kind) {
        callback.callback(key, value, kind);
    }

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
        Map<String, String> resMap = Maps.newHashMap();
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
        Map<String, String> res = Maps.newHashMap();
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
