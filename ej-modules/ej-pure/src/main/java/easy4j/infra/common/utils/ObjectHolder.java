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
package easy4j.infra.common.utils;

/**
 * 保留旧包和枚举常量，所有对象注册与查询均使用 ej-pure 中同一份注册表。
 * 调用方负责注册对象的资源关闭和跨多次操作的同步。
 */
public enum ObjectHolder {
    INSTANCE;

    /**
     * 按键读取注册对象。
     *
     * @param objectKey 非空对象键
     * @return 已注册对象，键不存在时返回 null
     */
    public Object getObject(String objectKey) {
        return io.github.lbkones.pure.concurrent.ObjectHolder.INSTANCE.getObject(objectKey);
    }

    /**
     * 按类型查找任意已注册对象。
     *
     * @param type 非空目标类型
     * @param <T>  目标类型
     * @return 与类型匹配的对象
     * @throws IllegalArgumentException 没有匹配的注册对象时抛出
     */
    public <T> T getObject(Class<T> type) {
        return io.github.lbkones.pure.concurrent.ObjectHolder.INSTANCE.getObject(type);
    }

    /**
     * 查找匹配对象，缺失时以候选对象的实际类名为键注册。
     *
     * @param type     非空目标类型
     * @param fallback 缺失时注册的非空候选对象
     * @param <T>      目标类型
     * @return 已注册的匹配对象或候选对象
     */
    public <T> T getOrNewObject(Class<T> type, T fallback) {
        return io.github.lbkones.pure.concurrent.ObjectHolder.INSTANCE.getOrNewObject(type, fallback);
    }

    /**
     * 按给定对象键注册对象，同键已有对象时覆盖原值。
     *
     * @param objectKey 非空对象键
     * @param object    非空待注册对象
     * @return 原注册对象，键首次注册时返回 null
     */
    public Object setObject(String objectKey, Object object) {
        return io.github.lbkones.pure.concurrent.ObjectHolder.INSTANCE.setObject(objectKey, object);
    }
}
