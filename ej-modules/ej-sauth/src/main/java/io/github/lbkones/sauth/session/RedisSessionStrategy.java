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
package io.github.lbkones.sauth.session;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.pure.core.LogUtil;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.time.SystemClock;
import io.github.lbkones.sauth.domain.SecuritySession;
import jakarta.annotation.Resource;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.BeanFactoryAware;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.data.redis.cache.RedisCache;
import org.springframework.data.redis.connection.ReturnType;
import org.springframework.data.redis.util.ByteUtils;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 使用所属应用的 Redis 缓存管理器读写认证会话。续期仅对仍有效且未被替换的会话做原子更新。
 * 请求间不共享会话快照，连接由缓存写入器获取和释放。
 *
 * @author bokun.li
 * @date 2025-05
 */
public class RedisSessionStrategy extends AbstractSessionStrategy implements BeanFactoryAware {

    /*
     * 一次读取同一时刻的记录和毫秒级剩余时间。窗口外只读，不改动键的过期时间。
     */
    private static final byte[] READ_SESSION = """
            local value = redis.call('GET', KEYS[1])
            if not value then return {} end
            return {value, redis.call('PTTL', KEYS[1])}
            """.getBytes(StandardCharsets.UTF_8);

    /*
     * 比较原始字节，避免并发续期覆盖新值。写入前再次核对有效期和独立变更的 TTL。
     * 返回 -1 表示失效，0 表示需要读取其他请求的结果，1 表示本次完成更新。
     */
    private static final byte[] RENEW_SESSION = """
            local current = redis.call('GET', KEYS[1])
            if not current then return -1 end
            if current ~= ARGV[1] then return 0 end
            local clock = redis.call('TIME')
            local now = clock[1] * 1000 + math.floor(clock[2] / 1000)
            local remaining = tonumber(ARGV[3]) - now
            local window = tonumber(ARGV[4])
            local lifetime = tonumber(ARGV[5]) - now
            local ttl = redis.call('PTTL', KEYS[1])
            if ttl == -2 or ttl == 0 or remaining <= 0 or lifetime <= 0 then return -1 end
            if remaining > window and (ttl == -1 or ttl > window) then return 0 end
            if redis.call('SET', KEYS[1], ARGV[2], 'XX', 'PX', lifetime) then return 1 end
            return -1
            """.getBytes(StandardCharsets.UTF_8);

    @Resource(name = SysConstant.REDIS_CACHE_MANAGER)
    CacheManager cacheManager;

    /**
     * 在 AOT 工厂只声明会话接口时补齐 Redis 管理器，已有的资源注入保持不变。
     *
     * @param factory 当前应用的 Bean 工厂
     */
    @Override
    public void setBeanFactory(BeanFactory factory) {
        /*
         * 保持显式资源名约束。未配置专用管理器时应在启动期失败，避免误用其他缓存。
         */
        if (cacheManager == null) {
            cacheManager = factory.getBean(SysConstant.REDIS_CACHE_MANAGER, CacheManager.class);
        }
    }

    /**
     * 读取会话副本，单纯查询不会续期。
     *
     * @param token 当前访问令牌摘要
     * @return 缓存中的会话，令牌为空或没有对应记录时返回空
     */
    @Override
    public SecuritySession getSession(String token) {
        if (StrUtil.isBlank(token)) return null;
        Cache.ValueWrapper value = sessionCache().get(token);
        return value == null ? null : toSession(value.get());
    }

    /**
     * 写入新签发的会话。Redis 过期时长取自本次签发的截止时间，避免沿用缓存管理器启动时的旧配置。
     *
     * @param securitySession 已签发并带有绝对到期时刻的会话
     * @return 已保存的会话，输入为空或 Redis 会话已经过期时返回空
     */
    @Override
    public SecuritySession saveSession(SecuritySession securitySession) {
        if (null == securitySession) {
            Easy4j.error(LogUtil.compact("securitySession is null"));
            return null;
        }
        String shaToken = securitySession.getShaToken();
        Cache cache = sessionCache();
        if (cache instanceof RedisCache redis) {
            Long expiresAt = securitySession.getExpireTimeSeconds();
            long now = SystemClock.now();
            if (expiresAt == null || expiresAt <= now) return null;
            var values = redis.getCacheConfiguration().getValueSerializationPair();
            redis.getNativeCache().put(redis.getName(), redisKey(redis, shaToken),
                    ByteUtils.getBytes(values.write(securitySession)), Duration.ofMillis(expiresAt - now));
        } else {
            cache.put(shaToken, securitySession);
        }
        return securitySession;
    }

    /**
     * 会话剩余时间或 Redis 键的实际剩余时间进入窗口时续期。永久键只按会话截止时间判断。
     * 并发请求读到同一旧值时，只有首个请求能提交，其余请求复用最新有效记录。
     *
     * @param token 已认证的访问令牌摘要
     * @param expireTime 指定续期时长，未指定或缺少单位时使用当前应用配置
     * @param timeUnit 时长单位，允许为空
     * @return 当前有效会话，记录不存在、已失效、被撤销或续期时长无效时返回空
     */
    @Override
    public SecuritySession refreshSession(String token, Integer expireTime, TimeUnit timeUnit) {
        if (StrUtil.isBlank(token)) return null;
        Cache cache = sessionCache();
        var settings = Easy4j.getSauthProperties();
        long window = TimeUnit.SECONDS.toMillis(settings.getSessionRefreshTimeRemaining());
        long duration = expireTime != null && timeUnit != null
                ? timeUnit.toMillis(expireTime) : TimeUnit.SECONDS.toMillis(settings.getSessionExpireTimeSeconds());
        if (!(cache instanceof RedisCache redis)) {
            /*
             * 自定义本地缓存没有 Redis TTL。与本实例的注销互斥，直接覆盖，不先删除。
             */
            synchronized (cache) {
                var current = getSession(token);
                if (!valid(token, current)) return null;
                long now = SystemClock.now();
                if (current.getExpireTimeSeconds() - now > window) return current;
                if (duration <= 0 || duration > Long.MAX_VALUE - now) return null;
                current.setExpireTimeSeconds(now + duration);
                cache.put(token, current);
                return current;
            }
        }

        byte[] key = redisKey(redis, token);
        var writer = redis.getNativeCache();
        List<?> snapshot = writer.execute(connection ->
                connection.scriptingCommands().eval(READ_SESSION, ReturnType.MULTI, 1, key));
        if (snapshot == null || snapshot.isEmpty()) return null;
        byte[] original = (byte[]) snapshot.get(0);
        long ttl = ((Number) snapshot.get(1)).longValue();
        if (ttl == -2 || ttl == 0) return null;
        var values = redis.getCacheConfiguration().getValueSerializationPair();
        var current = toSession(values.read(ByteBuffer.wrap(original)));
        if (!valid(token, current)) return null;
        long now = SystemClock.now();
        long expiresAt = current.getExpireTimeSeconds();
        if (expiresAt - now > window && (ttl == -1 || ttl > window)) return current;
        if (duration <= 0 || duration > Long.MAX_VALUE - now) return null;

        /*
         * 沿用缓存的序列化器，避免在脚本里解析或改写包含长整型标识的 JSON。
         * Redis 只在原始字节仍一致时同时替换值和 TTL，不会重新创建已注销的键。
         */
        current.setExpireTimeSeconds(now + duration);
        byte[] replacement = ByteUtils.getBytes(values.write(current));
        Long result = writer.execute(connection -> connection.scriptingCommands().eval(
                RENEW_SESSION, ReturnType.INTEGER, 1, key, original, replacement,
                Long.toString(expiresAt).getBytes(StandardCharsets.US_ASCII),
                Long.toString(window).getBytes(StandardCharsets.US_ASCII),
                Long.toString(now + duration).getBytes(StandardCharsets.US_ASCII)));
        if (result == null || result < 0) return null;
        if (result == 1) return current;
        var latest = getSession(token);
        return valid(token, latest) ? latest : null;
    }

    /**
     * 注销当前会话。Redis 删除与条件续期由同一键上的命令顺序决定，重复删除无副作用。
     *
     * @param token 要撤销的访问令牌摘要
     */
    @Override
    public void deleteSession(String token) {
        Cache cache = sessionCache();
        if (cache instanceof RedisCache) {
            cache.evict(token);
        } else {
            synchronized (cache) {
                cache.evict(token);
            }
        }
    }

    /**
     * 从具名管理器取得会话专用缓存。
     *
     * @return 当前应用的会话缓存
     * @throws IllegalStateException 管理器未提供会话区域
     */
    private Cache sessionCache() {
        Cache cache = cacheManager.getCache(SysConstant.PARAM_PREFIX_SESSION);
        if (cache == null) throw new IllegalStateException("未配置 Redis 会话缓存");
        return cache;
    }

    /**
     * 按缓存的前缀规则和键序列化器生成字节键，与普通查询、注销使用相同键空间。
     *
     * @param cache 当前应用的 Redis 会话区域
     * @param token 访问令牌摘要
     * @return 可直接传给 Redis 的键
     */
    private static byte[] redisKey(RedisCache cache, String token) {
        var config = cache.getCacheConfiguration();
        String key = config.usePrefix() ? config.getKeyPrefixFor(cache.getName()) + token : token;
        return ByteUtils.getBytes(config.getKeySerializationPair().write(key));
    }

    /**
     * 将无类型标记的缓存内容还原为独立会话，避免续期时提前修改共享对象。
     *
     * @param value 缓存反序列化得到的对象或映射，允许为空
     * @return 会话副本，输入为空时返回空
     */
    private static SecuritySession toSession(Object value) {
        return value == null ? null : JacksonUtil.toObject(JacksonUtil.toJson(value), SecuritySession.class);
    }

    /**
     * 续期前和并发更新后核对令牌归属、到期时间、撤销标记与摘要。
     *
     * @param token 本次请求的访问令牌摘要
     * @param session 对应记录，允许为空
     * @return 记录属于该令牌且仍可使用时为真
     */
    private static boolean valid(String token, SecuritySession session) {
        return session != null && token.equals(session.getShaToken()) && session.isValid();
    }
}
