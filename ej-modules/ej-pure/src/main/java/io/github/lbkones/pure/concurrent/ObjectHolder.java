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
package io.github.lbkones.pure.concurrent;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 按键和类型查找已注册的对象，适合在一个类加载器内共享基础设施实例。
 * 并发映射支持独立的读写操作，类型查找和随后注册组成的操作需要调用方协调并发。
 * 对象会保留到同键覆盖或类加载器释放，持有对象的资源由注册方管理。
 *
 * @author bokun.li
 * @date 2025-05
 */
public enum ObjectHolder {
    INSTANCE;
    private static final int MAP_SIZE = 8;
    private static final Map<String, Object> OBJECT_MAP = new ConcurrentHashMap<>(MAP_SIZE);

    /**
     * 按对象键读取注册值。
     *
     * @param objectKey 非空对象键
     * @return 注册对象，键不存在时返回 null
     * @throws NullPointerException 对象键为 null 时抛出
     */
    public Object getObject(String objectKey) {
        return OBJECT_MAP.get(objectKey);
    }

    /**
     * 返回与给定类型匹配的任意已注册对象。
     *
     * @param type 非空目标类型，允许传入已注册对象的父类或接口
     * @param <T>  目标类型
     * @return 与类型匹配的对象
     * @throws IllegalArgumentException 没有已注册对象匹配给定类型时抛出
     * @throws NullPointerException 目标类型为 null 时抛出
     */
    public <T> T getObject(Class<T> type) {
        return type.cast(findObject(type).orElseThrow(() ->
                new IllegalArgumentException("Can't find any object of class " + type.getName())));
    }

    /**
     * 查找与给定类型匹配的对象，缺失时将候选对象以其实际类名为键注册。
     *
     * @param type     非空目标类型
     * @param fallback 缺失时注册的对象，需要注册时不能为空
     * @param <T>      目标类型
     * @return 已注册的匹配对象或新注册的候选对象
     * @throws NullPointerException 目标类型为 null 或需要注册的候选对象为 null 时抛出
     */
    public <T> T getOrNewObject(Class<T> type, T fallback) {
        Optional<Object> existing = findObject(type);
        if (existing.isPresent()) {
            return type.cast(existing.get());
        }
        setObject(fallback.getClass().getName(), fallback);
        return fallback;
    }

    /**
     * 通过非空对象键注册对象，同键已有对象时覆盖原值。
     *
     * @param objectKey 对象键
     * @param object    待注册对象，不能为空
     * @return 原注册对象，键首次注册时返回 null
     * @throws NullPointerException 对象键或待注册对象为 null 时抛出
     */
    public Object setObject(String objectKey, Object object) {
        return OBJECT_MAP.put(objectKey, object);
    }

    /**
     * 从当前注册值中查找任意符合类型的对象。
     *
     * @param type 非空目标类型
     * @return 查找结果，缺失时为空
     */
    private static Optional<Object> findObject(Class<?> type) {
        return OBJECT_MAP.values().stream().filter(type::isInstance).findAny();
    }
}
