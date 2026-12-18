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
package io.github.lbkones.rpc.integrated.config;

import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.collection.TupleUtil.Tuple;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.math.RandomUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.rpc.integrated.IRpcConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;

public abstract class AbstractRpcConfig implements IRpcConfig {
    /**
     * 配置变更元组中用于定位订阅回调的唯一标识位置。
     */
    private static final int SUBSCRIPTION_INDEX = 0;
    /**
     * 配置变更元组中的新值位置。
     */
    private static final int VALUE_INDEX = 1;
    /**
     * 首次绑定或后续更新的操作标记位置。
     */
    private static final int OPERATION_INDEX = 2;
    /**
     * 原始配置名在元组中的位置。
     */
    private static final int KEY_INDEX = 3;
    /**
     * 同一毫秒内订阅同一个配置时，用随机后缀区分回调。
     */
    private static final int SUBSCRIPTION_SUFFIX_LENGTH = 5;


    private final Logger logger = LoggerFactory.getLogger(this.getClass());

    /**
     * 按订阅标识保存的回调。
     */
    protected final Map<String, RpcConfigCallbackFunction> cacheKeyMap = new ConcurrentHashMap<>();

    /**
     * 本次变更前各配置的值，用于过滤内容未变的通知。
     */
    protected final Map<String, String> oldKeyMap = new ConcurrentHashMap<>();

    protected final Map<String, String> newKeyMap = new ConcurrentHashMap<>();

    /**
     * 原始配置名对应的全部订阅标识。
     */
    protected final Map<String, List<String>> keyVsKey = new ConcurrentHashMap<>();

    /**
     * 配置通知按入队顺序在后台线程中消费。
     */
    protected final LinkedBlockingQueue<Tuple> queue = new LinkedBlockingQueue<>();

    /**
     * 已完成首次配置绑定后，后续差异统一发送更新事件。
     */
    private boolean init = false;


    /**
     * 创建独立的后台线程消费配置变更，单个回调抛出异常不会阻断后续订阅。
     */
    public AbstractRpcConfig() {
        Class<? extends AbstractRpcConfig> aClass = this.getClass();
        synchronized (aClass){
            Easy4jThreads.startThread(() -> {
                while (!Thread.currentThread().isInterrupted()) {
                    try {
                        Tuple take = queue.take();
                        String key = take.get(SUBSCRIPTION_INDEX, String.class);
                        String value = take.get(VALUE_INDEX, String.class);
                        String operateType = take.get(OPERATION_INDEX, String.class);
                        String keyName = take.get(KEY_INDEX, String.class);
                        RpcConfigCallbackFunction configCallbackFunction = cacheKeyMap.get(key);
                        if (null != configCallbackFunction) {
                            try {
                                configCallbackFunction.callback(keyName, value, operateType);
                            } catch (Throwable e) {
                                if (logger.isErrorEnabled()) {
                                    logger.error("take thread result handler ", e);
                                }
                            }
                        }
                    } catch (InterruptedException e) {
                        if (logger.isErrorEnabled()) {
                            logger.error("config-center-queue-take-thread appear exception", e);
                        }
                        Thread.currentThread().interrupt();
                    }catch (Exception e2){
                        if (logger.isErrorEnabled()) {
                            logger.error("config-center-queue-take-thread appear unknown exception", e2);
                        }
                    }
                }
            }, "config-center-queue-take-thread", true);
        }
    }

    /**
     * 默认获取值的方式
     *
     * @author bokun.li
     * @date 2025/9/24
     */
    public abstract String defaultGet(String key);

    /**
     * 合并本轮配置并按值差异通知订阅者，首次应用的事件沿用初始化操作码。
     *
     * @param newMap 本次提交的配置，空映射不会触发事件
     */
    public void change(Map<String, String> newMap) {
        if (ListTs.isEmpty(newMap)) return;
        newKeyMap.putAll(newMap);
        for (String newKey : newKeyMap.keySet()) {
            String oldValue = oldKeyMap.get(newKey);
            String newValue = newKeyMap.get(newKey);
            if (!StrUtil.equals(newValue, oldValue)) {
                List<String> strings = keyVsKey.get(newKey);
                if (ListTs.isNotEmpty(strings)) {
                    for (String key : strings) {
                        if(key == null) continue;
                        String operation = this.init ? SysConstant.CONFIG_CHANGE_UPDATE
                                : SysConstant.CONFIG_CHANGE_INITIAL;
                        queue.add(new Tuple(key, newValue, operation, newKey));
                    }
                }
            }
        }
        oldKeyMap.putAll(newMap);
        this.init = true;
    }

    /**
     * 为配置登记独立的订阅标识，允许同一配置被多个回调监听。
     *
     * @param key 原始配置名，为空时不登记回调
     * @param configCallbackFunction 非空变更回调
     * @return 订阅时读取到的当前配置值
     */
    public synchronized String subscribe(String key, RpcConfigCallbackFunction configCallbackFunction) {
        final String originKey = key;
        if (null != key) {
            List<String> strings = keyVsKey.get(originKey);
            if (null == strings) {
                strings = new CopyOnWriteArrayList<>();
                keyVsKey.put(originKey, strings);
            }
            key = key + SP.DOT + System.currentTimeMillis() + SP.DOT + RandomUtil.randomString(SUBSCRIPTION_SUFFIX_LENGTH);
            strings.add(key);
            cacheKeyMap.putIfAbsent(key, configCallbackFunction);
        }
        return get(originKey);
    }

    @Override
    public synchronized Map<String, String> subscribe(List<String> key, RpcConfigCallbackFunction configCallbackFunction) {
        Map<String, String> resMap = new HashMap<>();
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
        Map<String, String> res = new HashMap<>();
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
