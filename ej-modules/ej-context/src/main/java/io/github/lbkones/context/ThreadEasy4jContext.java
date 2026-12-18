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
package io.github.lbkones.context;

import com.alibaba.ttl.TransmittableThreadLocal;
import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.pure.text.StrUtil;

import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * 保存一次请求内跨组件共享的线程数据。新线程和 TTL 任务继承两层映射的快照，
 * 值对象仍按引用传递，由调用方保证其线程安全。请求入口退出时应调用 clearHash。
 */
public abstract class ThreadEasy4jContext implements Easy4jContextThread {

    private static final ThreadLocal<Map<String, Map<String, Object>>> CONTEXT =
            TransmittableThreadLocal.withInitialAndCopier(() -> null, ThreadEasy4jContext::snapshot);

    /**
     * 在父线程创建子线程或捕获 TTL 任务时复制两层映射，隔离子任务的局部更新与删除。
     *
     * @param source 当前线程的数据，可能尚未初始化
     * @return 独立的映射副本，未初始化时返回 null
     */
    private static Map<String, Map<String, Object>> snapshot(Map<String, Map<String, Object>> source) {
        if (source == null) {
            return null;
        }
        Map<String, Map<String, Object>> copy = MapUtil.newHashMap(source.size());
        source.forEach((key, values) -> copy.put(key, MapUtil.newHashMap(values)));
        return copy;
    }

    /**
     * 在空线程上下文中执行同步调用，嵌套调用正常返回或抛出异常时均恢复上一层身份。
     *
     * @param action 当前线程内执行的非空业务逻辑
     * @param <T> 业务结果类型
     * @return 本次调用的业务结果
     */
    public static <T> T isolated(Supplier<T> action) {
        var previous = CONTEXT.get();
        CONTEXT.remove();
        try {
            return action.get();
        } finally {
            if (previous == null) {
                CONTEXT.remove();
            } else {
                CONTEXT.set(previous);
            }
        }
    }

    /**
     * 按需建立分组。认证模块以 null 撤销缓存，此时直接移除对应键。
     *
     * @param key 一级分组，空白时忽略
     * @param key2 组内名称，空白时忽略
     * @param value 本次请求的值，null 表示清除
     */
    @Override
    public void registerThreadHash(String key, String key2, Object value) {
        if (value == null) {
            clearThreadHash(key, key2);
            return;
        }
        if (StrUtil.isBlank(key) || StrUtil.isBlank(key2)) {
            return;
        }
        var groups = CONTEXT.get();
        if (groups == null) {
            groups = MapUtil.newHashMap();
            CONTEXT.set(groups);
        }
        groups.computeIfAbsent(key, ignored -> MapUtil.newHashMap()).put(key2, value);
    }

    /**
     * 删除指定项并回收空组，最后一项删除时同时解除当前线程的绑定。
     *
     * @param key 一级分组，空白时忽略
     * @param key2 组内名称，空白时忽略
     */
    @Override
    public void clearThreadHash(String key, String key2) {
        var groups = CONTEXT.get();
        if (groups == null || StrUtil.isBlank(key) || StrUtil.isBlank(key2)) {
            return;
        }
        var values = groups.get(key);
        if (values != null) {
            values.remove(key2);
            if (values.isEmpty()) {
                groups.remove(key);
            }
        }
        if (groups.isEmpty()) {
            CONTEXT.remove();
        }
    }

    /**
     * 仅查询当前线程可见的组内数据。
     *
     * @param key 一级分组
     * @param key2 组内名称
     * @return 保存的值，未登记时为空
     */
    @Override
    public Optional<Object> getThreadHashValue(String key, String key2) {
        return Optional.ofNullable(CONTEXT.get()).map(groups -> groups.get(key)).map(values -> values.get(key2));
    }

    /**
     * 返回当前线程的分组映射，沿用原有的可修改视图。
     *
     * @param key 一级分组
     * @return 当前线程的组内映射，未登记时为空
     */
    @Override
    public Optional<Object> getThreadHash(String key) {
        return Optional.ofNullable(CONTEXT.get()).map(groups -> groups.get(key));
    }

    /**
     * 在请求结束时解除绑定，避免线程池复用时沿用已有身份。
     */
    @Override
    public void clearHash() {
        CONTEXT.remove();
    }
}
