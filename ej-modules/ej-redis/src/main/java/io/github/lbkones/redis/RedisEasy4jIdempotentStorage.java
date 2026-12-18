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

import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.context.api.idempotent.Easy4jIdempotentStorage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import jakarta.servlet.http.HttpServletRequest;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * 通过带过期时间的 Redis 条件写入防止并发提交。每次获取均生成独立凭据，
 * 凭据只随请求存活，异步完成时也可校验。连接由应用的 Redis 模板统一管理。
 */
@Component("redisIdempotentStorage")
@ConditionalOnBean(RedisTemplate.class)
public class RedisEasy4jIdempotentStorage implements Easy4jIdempotentStorage {

    private static final String OWNER = RedisEasy4jIdempotentStorage.class.getName() + ".owner";
    private static final RedisScript<Long> RELEASE = RedisScript.of("""
            if redis.call('get', KEYS[1]) == ARGV[1] then
                return redis.call('del', KEYS[1])
            end
            return 0
            """, Long.class);

    @Autowired
    private RedisTemplate<String, String> redisTemplate;

    /**
     * 以单条命令获取幂等键，仅在成功时把释放凭据保存到请求。
     *
     * @param key 幂等键，空白时跳过
     * @param expireSeconds 有效期，单位秒，必须为正数
     * @param request 请求对象，负责携带本次凭据
     * @return 获取成功或跳过时为真，同键已存在时为假
     */
    @Override
    public boolean acquireLock(String key, int expireSeconds, HttpServletRequest request) {
        if (StrUtil.isBlank(key)) {
            return true;
        }
        String owner = UUID.randomUUID().toString();
        boolean locked = Boolean.TRUE.equals(redisTemplate.opsForValue()
                .setIfAbsent(key, owner, Duration.ofSeconds(expireSeconds)));
        if (locked) {
            request.setAttribute(OWNER, owner);
            request.setAttribute(IS_LOCK, "1");
        }
        return locked;
    }


    /**
     * 按请求凭据释放已获取的幂等键。旧请求晚于租期完成时保留后续请求持有的新锁。
     *
     * @param key 本次加锁使用的幂等键
     * @param request 成功加锁的原始请求
     */
    @Override
    public void releaseLock(String key, HttpServletRequest request) {
        if (request.getAttribute(OWNER) instanceof String owner) {
            /*
             * 读凭据与删除必须在同一脚本中执行，避免两条命令之间旧键过期又被重新获取。
             */
            redisTemplate.execute(RELEASE, List.of(key), owner);
            request.removeAttribute(OWNER);
        }
    }

    /**
     * 保留仅传入键的历史调用，直接清除对应的幂等键。请求完成时应使用带凭据的重载。
     *
     * @param key 需要主动清除的幂等键
     */
    @Override
    public void releaseLock(String key) {
        redisTemplate.delete(key);
    }
}
