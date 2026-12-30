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
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.sauth.domain.SecuritySession;
import lombok.extern.slf4j.Slf4j;

import io.github.lbkones.pure.time.SystemClock;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 为会话存储实现提供续期和过期清理逻辑。策略实例持有本地会话列表，
 * 续期窗口和默认时长按当前请求所属应用读取。
 *
 * @author bokun.li
 * @date 2025-05
 */
@Slf4j
public abstract class AbstractSessionStrategy implements SessionStrategy {

    public List<SecuritySession> cacheSessionList = ListTs.newCopyOnWriteArrayList();


    /**
     * 进入配置的续期窗口后重新保存会话，刷新存储中的到期时间。
     *
     * @param token 会话令牌
     * @param expireTime 续期时长，未指定或缺少单位时使用认证配置
     * @param timeUnit 续期时长单位，可为空
     * @return 当前会话，未找到时返回空
     */
    @Override
    public SecuritySession refreshSession(String token, Integer expireTime, TimeUnit timeUnit) {
        SecuritySession session = getSession(token);
        if (session == null) {
            return null;
        }
        var settings = Easy4j.getSauthProperties();
        long now = SystemClock.now();
        long expiresAt = session.getExpireTimeSeconds();
        if (expiresAt > 0 && expiresAt <= now + settings.getSessionRefreshTimeRemaining() * 1000L) {
            long duration = expireTime != null && timeUnit != null
                    ? timeUnit.toMillis(expireTime) : settings.getSessionExpireTimeSeconds() * 1000L;
            deleteSession(token);
            session.setExpireTimeSeconds(now + duration);
            saveSession(session);
        }
        return session;
    }

    @Override
    public void clearInValidSession() {
        for (int i = cacheSessionList.size() - 1; i > 0; i--) {
            SecuritySession securitySession = cacheSessionList.get(i);
            if (securitySession == null) {
                cacheSessionList.remove(i);
                continue;
            }
            if (!securitySession.isValid()) {
                deleteSession(securitySession.getShaToken());
                log.info("auto delete invalid session [{}] username is {}",securitySession.getShaToken(),securitySession.getUsername());
                cacheSessionList.remove(i);
            }
        }
    }

    @Override
    public SecuritySession getSessionByUserName(String userName) {
        return null;
    }

    @Override
    public SecuritySession saveSession(SecuritySession securitySession) {
        if (null != securitySession) {
            cacheSessionList.add(securitySession);
        }
        return null;
    }
}
