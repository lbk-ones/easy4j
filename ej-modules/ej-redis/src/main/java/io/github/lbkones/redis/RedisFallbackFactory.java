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
package io.github.lbkones.redis;

import io.github.lbkones.pure.core.LogUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.concurrent.DelayExecutor;
import lombok.extern.slf4j.Slf4j;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * redis 降级工厂
 *
 * @author bokun.li
 */
@Slf4j
public class RedisFallbackFactory {

    public final static Map<String, RedisCacheWithFallback<?>> FALLBACK_MAP = new ConcurrentHashMap<>();


    public static <K> Optional<RedisCacheWithFallback<K>> registerAndGet(String key, Supplier<RedisCacheWithFallback<K>> fallback) {
        if (StrUtil.isBlank(key) && fallback != null) return Optional.ofNullable(fallback.get());
        if (fallback == null) return Optional.empty();
        RedisCacheWithFallback<K> redisCacheWithFallback = fallback.get();
        if (redisCacheWithFallback == null) return Optional.empty();
        FALLBACK_MAP.putIfAbsent(key, redisCacheWithFallback);
        RedisCacheWithFallback<K> redisCacheWithFallback1 = (RedisCacheWithFallback<K>) FALLBACK_MAP.get(key);
        if (redisCacheWithFallback1 != null) {
            redisCacheWithFallback1.monitorName(key);
        }
        return Optional.ofNullable(redisCacheWithFallback1);
    }

    public static <K> Optional<RedisCacheWithFallback<K>> getFallback(String key, Class<K> kc) {
        RedisCacheWithFallback<K> redisCacheWithFallback = (RedisCacheWithFallback<K>) FALLBACK_MAP.get(key);
        return Optional.ofNullable(redisCacheWithFallback);
    }

    /**
     * 通过降级函数的KEY拿取降级实例，然后调用降级实例中的清除key的方法
     *
     * @param fallbackKey 降级函数的KEY
     * @param key1        要删除的Key
     * @param key2        如果是hash结构则key2是key1对应的要删除的Key 如果key2要是为空且是hash结构则删除整个hash结构
     */
    public static void clear(String fallbackKey, String key1, String key2) {
        Optional<RedisCacheWithFallback> redisCacheWithFallback = Optional.ofNullable(FALLBACK_MAP.get(fallbackKey));
        if (redisCacheWithFallback
                .isPresent()) {
            boolean redisEnabled = redisCacheWithFallback.get().clearKey(key1, key2);
            if (redisEnabled) {
                DelayExecutor.instance.submit(ListTs.asList(fallbackKey, key1, key2), 1000L, (data) -> {
                    String s = ListTs.get(data, 0);
                    String s1 = ListTs.get(data, 1);
                    String s2 = ListTs.get(data, 2);
                    Optional.ofNullable(FALLBACK_MAP.get(s)).ifPresent(e2 -> e2.clearKey(s1, s2));
                });
            }
        } else {
            if (log.isInfoEnabled()) {
                log.info(LogUtil.compact("not found the fallbackKey instance 【" + fallbackKey + "】 so can't clear cache"));
            }
        }
    }

}
