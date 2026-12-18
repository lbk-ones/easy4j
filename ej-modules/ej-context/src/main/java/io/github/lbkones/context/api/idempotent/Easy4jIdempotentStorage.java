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
package io.github.lbkones.context.api.idempotent;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 管理请求幂等键的获取和释放。支持校验持有者的存储可将凭据绑定到请求，
 * 由请求完成回调携带该凭据释放，兼容只实现按键释放的存储。
 *
 * @author bokun.li
 * @date 2025-05
 */
public interface Easy4jIdempotentStorage {

    /**
     * 请求成功持有幂等键时写入字符串 1。
     */
    String IS_LOCK = "IDEMPOTENT_IS_LOCK";

    boolean acquireLock(String key, int expireSeconds, HttpServletRequest request);

    void releaseLock(String key);

    /**
     * 在持有幂等键的请求完成时释放。默认沿用已有存储的按键释放行为，
     * 支持过期后重新获取的存储可校验原请求凭据，避免误删后续请求的锁。
     *
     * @param key 加锁成功时使用的幂等键
     * @param request 保存本次加锁信息的请求
     */
    default void releaseLock(String key, HttpServletRequest request) {
        releaseLock(key);
    }
}
