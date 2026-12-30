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

import io.github.lbkones.base.properties.SauthProperties;
import io.github.lbkones.context.LRUCache;
import io.github.lbkones.pure.bean.BeanUtil;
import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.time.SystemClock;
import io.github.lbkones.sauth.domain.SecuritySession;
import org.springframework.beans.factory.DisposableBean;

import java.util.Date;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 单实例认证服务的有界内存会话。令牌索引按访问顺序淘汰，每个账号的索引按签发顺序记录。
 * 两个索引共用实例锁，注销、续期和淘汰互斥。容器关闭时清空，不启动后台线程，不跨实例共享。
 */
public final class JvmMemorySessionStrategy implements SessionStrategy, DisposableBean {
    private final int maxSize;
    private final long lifetimeMillis;
    private final long refreshWindowMillis;
    private final LRUCache<String, SecuritySession> sessions;
    private final Map<String, Map<String, SecuritySession>> byUser = MapUtil.newHashMap();
    private long nextExpiry = Long.MAX_VALUE;

    /**
     * 启动时固定本实例的容量、有效期和续期窗口，时长从秒转换为毫秒。
     *
     * @param settings 当前应用的认证配置，续期窗口为零时不自动续期
     * @throws IllegalArgumentException 容量或有效期非正，或续期窗口为负
     */
    public JvmMemorySessionStrategy(SauthProperties settings) {
        maxSize = settings.getSessionMemoryMaxSize();
        lifetimeMillis = TimeUnit.SECONDS.toMillis(settings.getSessionExpireTimeSeconds());
        refreshWindowMillis = TimeUnit.SECONDS.toMillis(settings.getSessionRefreshTimeRemaining());
        if (maxSize <= 0) {
            throw new IllegalArgumentException("easy4j.sauth.session-memory-max-size 必须大于 0");
        }
        if (lifetimeMillis <= 0 || refreshWindowMillis < 0) {
            throw new IllegalArgumentException("会话有效期必须大于 0，续期窗口不能为负数");
        }
        sessions = new LRUCache<>(maxSize);
    }

    /**
     * 按访问摘要读取会话，允许统一登录入口读取自己的门户凭据。
     *
     * @param token 框架签发的访问摘要
     * @return 请求独占的有效会话副本，令牌缺失、过期或已撤销时返回空
     */
    @Override
    public synchronized SecuritySession getSession(String token) {
        var stored = activeSession(token, SystemClock.now());
        return stored == null ? null : copy(stored);
    }

    /**
     * 仅在非租户重复登录时选择最近签发的有效普通会话，访问旧令牌不会改变签发顺序。
     *
     * @param userName 精确匹配的登录账号
     * @return 最近的普通会话副本，只有租户、门户或失效会话时返回空
     */
    @Override
    public synchronized SecuritySession getSessionByUserName(String userName) {
        var entries = byUser.get(userName);
        if (entries == null) return null;
        SecuritySession latest = null;
        for (var candidate : entries.values()) {
            if (candidate.getTenantId() == null && candidate.isNotExpired()) {
                latest = candidate;
            }
        }
        return latest == null ? null : getSession(latest.getShaToken());
    }

    /**
     * 同一账号可在多个终端或租户签发 JWT，必须按账号及已验签原文共同定位。
     *
     * @param username 签名声明中的登录账号
     * @param token 已通过签名校验的 JWT 原文
     * @return 精确匹配的业务会话副本，未命中时返回空
     */
    @Override
    public synchronized SecuritySession getSessionByJwt(String username, String token) {
        var entries = byUser.get(username);
        var match = entries == null ? null : entries.get(token);
        return match == null ? null : getSession(match.getShaToken());
    }

    /**
     * 保存已签发的有效会话，先回收过期记录，再按最近访问顺序淘汰。门户凭据仅保留访问摘要入口。
     *
     * @param session 待保存的会话，允许为空
     * @return 保存成功时返回传入的对象，缺少账号或凭据无效时返回空
     */
    @Override
    public synchronized SecuritySession saveSession(SecuritySession session) {
        if (session == null) return null;
        var stored = copy(session);
        if (StrUtil.isBlank(stored.getUsername()) || !stored.isValid()) return null;
        /*
         * 令牌覆盖和容量淘汰均需同步移除账号索引。到达最早过期时间后才扫描，避免每次登录遍历全表。
         */
        if (SystemClock.now() >= nextExpiry) clearInValidSession();
        deleteSession(stored.getShaToken());
        if (sessions.size() >= maxSize) deleteSession(sessions.keySet().iterator().next());
        sessions.put(stored.getShaToken(), stored);
        nextExpiry = Math.min(nextExpiry, stored.getExpireTimeSeconds());
        if (!stored.isPortalSession()) {
            byUser.computeIfAbsent(stored.getUsername(), key -> MapUtil.newLinkedHashMap())
                    .put(stored.getRealToken(), stored);
        }
        return session;
    }

    /**
     * 只撤销给定令牌，与续期使用同一把锁。重复注销无副作用。
     *
     * @param token 需要撤销的访问摘要
     */
    @Override
    public synchronized void deleteSession(String token) {
        var removed = sessions.remove(token);
        if (removed != null) removeIndex(removed);
    }

    /**
     * 仅在续期窗口内更新到期时刻，保留创建时间供改密校验。已注销的记录不会被续期重新写入。
     *
     * @param token 当前访问摘要
     * @param expireTime 指定的正数续期时长，缺省时使用配置
     * @param timeUnit 时长单位，缺省时使用配置
     * @return 当前会话副本，令牌无效、时长不足一毫秒或时间溢出时返回空
     */
    @Override
    public synchronized SecuritySession refreshSession(String token, Integer expireTime, TimeUnit timeUnit) {
        long now = SystemClock.now();
        var stored = activeSession(token, now);
        if (stored == null) return null;
        long remaining = stored.getExpireTimeSeconds() - now;
        if (remaining <= refreshWindowMillis) {
            long duration = expireTime == null || timeUnit == null ? lifetimeMillis : timeUnit.toMillis(expireTime);
            if (duration <= 0 || duration > Long.MAX_VALUE - now) return null;
            stored.setExpireTimeSeconds(now + duration);
            stored.setLastUpdateTime(new Date(now));
            nextExpiry = Math.min(nextExpiry, now + duration);
        }
        return copy(stored);
    }

    /**
     * 在实例锁内淘汰到期记录并重新计算最早到期时间。摘要及撤销标记在写入时校验，缓存对象不对外暴露。
     */
    @Override
    public synchronized void clearInValidSession() {
        long now = SystemClock.now();
        nextExpiry = Long.MAX_VALUE;
        var iterator = sessions.values().iterator();
        while (iterator.hasNext()) {
            var session = iterator.next();
            if (session.getExpireTimeSeconds() <= now) {
                iterator.remove();
                removeIndex(session);
            } else {
                nextExpiry = Math.min(nextExpiry, session.getExpireTimeSeconds());
            }
        }
    }

    /**
     * 在持锁状态下读取并更新访问顺序，移除已经到期的令牌。
     *
     * @param token 当前访问摘要
     * @param now 本次读取或续期的毫秒时间戳
     * @return 内部存储对象，仅供持锁代码使用，缺失或过期时为空
     */
    private SecuritySession activeSession(String token, long now) {
        var stored = sessions.get(token);
        if (stored != null && stored.getExpireTimeSeconds() <= now) {
            deleteSession(token);
            return null;
        }
        return stored;
    }

    /**
     * 在持锁状态下同步移除业务会话的账号索引，并回收不再有会话的账号。
     *
     * @param session 已从访问摘要索引中移除的会话
     */
    private void removeIndex(SecuritySession session) {
        var entries = byUser.get(session.getUsername());
        if (entries == null) return;
        entries.remove(session.getRealToken(), session);
        if (entries.isEmpty()) byUser.remove(session.getUsername());
    }

    /**
     * 复制会话及两个可变日期字段，避免调用方改写缓存中的凭据版本或更新时间。
     *
     * @param source 待隔离的会话对象
     * @return 与源对象不共享日期的副本
     */
    private static SecuritySession copy(SecuritySession source) {
        var result = BeanUtil.copyProperties(source, SecuritySession.class);
        if (source.getCreateTime() != null) result.setCreateTime(new Date(source.getCreateTime().getTime()));
        if (source.getLastUpdateTime() != null) result.setLastUpdateTime(new Date(source.getLastUpdateTime().getTime()));
        return result;
    }

    /**
     * 容器关闭时一并释放所有会话和账号索引。
     */
    @Override
    public synchronized void destroy() {
        sessions.clear();
        byUser.clear();
        nextExpiry = Long.MAX_VALUE;
    }
}
