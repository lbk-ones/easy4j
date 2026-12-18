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
package io.github.lbkones.sactuator;

import io.github.lbkones.context.Easy4jContext;
import io.github.lbkones.context.api.cache.Easy4jCache;
import io.github.lbkones.pure.collection.MapUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.actuate.endpoint.annotation.Endpoint;
import org.springframework.boot.actuate.endpoint.annotation.ReadOperation;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 提供只读的缓存统计端点。每次请求构建独立快照，由 Actuator 的 Jackson 3 转换器写出。
 * 端点仅聚合已注册的缓存，不读取缓存键值或改变缓存生命周期。
 *
 * @author bokun.li
 */
@Endpoint(id = "easy4jcache")
@Component
public class CacheEndpoint {

    @Autowired
    Easy4jContext easy4jContext;

    /**
     * 读取当前应用各缓存的统计，重名时保留第一个结果。
     *
     * @return 以缓存名为键的统计映射，无缓存时返回空映射
     */
    @ReadOperation
    public Map<String, Easy4jCache.CacheStats> getCacheInfo() {
        Map<String, Easy4jCache.CacheStats> result = MapUtil.newHashMap();
        for (Easy4jCache cache : easy4jContext.getMapOfType(Easy4jCache.class).values()) {
            result.putIfAbsent(cache.getName(), cache.getStats());
        }
        return result;
    }
}
