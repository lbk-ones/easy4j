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
package easy4j.infra.context;

import io.github.lbkones.pure.text.StrUtil;
import com.alibaba.ttl.TransmittableThreadLocal;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;


/**
 * webmvc 全局本地线程注入
 *
 * @author bokun.li
 * @date 2025/6/9
 */
public abstract class ThreadEasy4jContext implements Easy4jContextThread {

    private static final ThreadLocal<Map<String, Map<String, Object>>> contextThreadLocal = new TransmittableThreadLocal<>();


    /**
     * 在独立的线程上下文中执行一次同步服务调用。进入时隔离调用方的身份缓存，
     * 结束或抛出异常时恢复原上下文，避免线程池复用或本地 RPC 嵌套时串用身份。
     *
     * @param action 只在当前线程内执行的业务
     * @param <T> 业务结果类型
     * @return 本次调用的业务结果
     */
    public static <T> T isolated(java.util.function.Supplier<T> action) {
        var previous = contextThreadLocal.get();
        contextThreadLocal.remove();
        try {
            return action.get();
        } finally {
            if (previous == null) contextThreadLocal.remove();
            else contextThreadLocal.set(previous);
        }
    }

    @Override
    public void registerThreadHash(String key, String key2, Object value) {
        Map<String, Map<String, Object>> contextMap = contextThreadLocal.get();
        if (null == contextMap) {
            contextThreadLocal.set(new HashMap<>());
        }
        if (StrUtil.isNotBlank(key2)) {
            contextMap = contextThreadLocal.get();
            Map<String, Object> stringObjectMap = contextMap.computeIfAbsent(key, (e) -> new HashMap<>());
            stringObjectMap.put(key2, value);
        }
    }

    @Override
    public void clearThreadHash(String key, String key2) {

        Map<String, Map<String, Object>> contextMap = contextThreadLocal.get();
        if (null == contextMap) {
            contextThreadLocal.set(new HashMap<>());
        }
        if (StrUtil.isAllNotBlank(key, key2)) {
            Optional.ofNullable(contextThreadLocal.get().get(key)).ifPresent(e -> {
                e.remove(key2);
            });
        }

    }

    @Override
    public Optional<Object> getThreadHashValue(String key, String key2) {
        return Optional.ofNullable(contextThreadLocal.get()).map(e -> e.get(key)).map(e -> e.get(key2));
    }

    @Override
    public Optional<Object> getThreadHash(String key) {
        return Optional.ofNullable(contextThreadLocal.get()).map(e -> e.get(key));
    }

    @Override
    public void clearHash() {
        contextThreadLocal.remove();
    }

}
