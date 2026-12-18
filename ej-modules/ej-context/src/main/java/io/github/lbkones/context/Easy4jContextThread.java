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

import java.util.Optional;

/**
 * 供同一调用线程的模块按分组共享请求数据。新建子线程和 TTL 捕获任务时复制两层映射，
 * 值对象仍按引用传递。最外层请求入口负责在退出时清理当前线程。
 */
public interface Easy4jContextThread {

    /**
     * 更新当前线程指定分组下的一项数据，分组或名称为空白时忽略。
     *
     * @param key 分组名
     * @param key2 组内名称
     * @param value 当前值，传入 null 时删除该项
     */
    void registerThreadHash(String key, String key2, Object value);

    /**
     * 删除指定项并回收空组。分组或名称为空白、记录不存在时忽略。
     *
     * @param key 分组名
     * @param key2 组内名称
     */
    void clearThreadHash(String key, String key2);

    /**
     * 查询本次调用线程可见的值。
     *
     * @param key 分组名
     * @param key2 组内名称
     * @return 已登记的值，分组或名称不存在时为空
     */
    Optional<Object> getThreadHashValue(String key, String key2);

    /**
     * 取得当前线程的分组，返回的映射可修改，不能交给其他线程直接更新。
     *
     * @param key 分组名
     * @return 组内名称到值的映射，未登记时为空
     */
    Optional<Object> getThreadHash(String key);

    /**
     * 清除当前线程的全部分组。请求入口应在 finally 中调用，防止线程复用串入旧身份。
     */
    void clearHash();
}
