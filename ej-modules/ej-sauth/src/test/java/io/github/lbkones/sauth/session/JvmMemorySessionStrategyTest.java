package io.github.lbkones.sauth.session;

import io.github.lbkones.base.properties.SauthProperties;
import io.github.lbkones.pure.time.SystemClock;
import io.github.lbkones.sauth.domain.SecuritySession;
import io.github.lbkones.sauth.domain.SecurityUser;
import io.github.lbkones.sauth.login.LoginGuard;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Date;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mockStatic;

/**
 * 各用例独占本地会话存储，验证多终端隔离、有效期和容量边界，无需数据库或外部缓存。
 */
class JvmMemorySessionStrategyTest {
    private final JvmMemorySessionStrategy sessions = new JvmMemorySessionStrategy(new SauthProperties());

    /**
     * 同一账号的两次登录分别保留令牌。读取旧会话不能改变登录顺序，注销新会话后仅旧会话仍有效。
     */
    @Test
    void revokesOnlyTheSelectedLogin() {
        var first = sessions.saveSession(session("first"));
        var second = sessions.saveSession(session("second"));
        assertEquals(first.getShaToken(), sessions.getSessionByJwt("viewer", "first").getShaToken());
        assertNull(sessions.getSessionByJwt("other", "first"));
        assertNull(sessions.getSessionByJwt("viewer", "FIRST"));
        assertEquals(second.getShaToken(), sessions.getSessionByUserName("viewer").getShaToken());

        sessions.deleteSession(second.getShaToken());
        assertNull(sessions.refreshSession(second.getShaToken(), null, null));
        assertNull(sessions.getSession(second.getShaToken()));
        assertNull(sessions.getSessionByJwt("viewer", "second"));
        assertEquals(first.getShaToken(), sessions.getSessionByUserName("viewer").getShaToken());
        assertTrue(sessions.getSession(first.getShaToken()).isValid());
    }

    /**
     * 租户登录只凭对应令牌定位。门户会话仅供统一登录端点按访问摘要读取。
     */
    @Test
    void separatesTenantsAndPortalSessions() {
        var tenant = session("tenant");
        tenant.setTenantId(1L);
        sessions.saveSession(tenant);
        var portal = session("portal");
        portal.setTenantId(2L);
        portal.setShaTokenType(SecuritySession.PORTAL_TOKEN);
        sessions.saveSession(portal);

        assertNull(sessions.getSessionByUserName("viewer"));
        assertEquals(1L, sessions.getSessionByJwt("viewer", "tenant").getTenantId());
        assertNull(sessions.getSessionByJwt("viewer", "portal"));
        assertTrue(sessions.getSession(portal.getShaToken()).isPortalSession());
        var local = sessions.saveSession(session("local"));
        assertEquals(local.getShaToken(), sessions.getSessionByUserName("viewer").getShaToken());
    }

    /**
     * 写入后修改原对象，或直接修改查询结果的日期和状态，均不能改变缓存中的账号凭据版本。
     */
    @Test
    void isolatesMutableSessionFields() {
        var input = session("copy");
        sessions.saveSession(input);
        input.getCreateTime().setTime(9_000L);
        input.getLastUpdateTime().setTime(9_000L);
        var read = sessions.getSession(input.getShaToken());
        assertEquals(1_000L, read.getCreateTime().getTime());
        assertEquals(2_000L, read.getLastUpdateTime().getTime());
        read.setIsInvalid(1);
        read.getCreateTime().setTime(8_000L);
        read.getLastUpdateTime().setTime(8_000L);
        var stored = sessions.getSession(input.getShaToken());
        assertTrue(stored.isValid());
        assertEquals(1_000L, stored.getCreateTime().getTime());
        assertEquals(2_000L, stored.getLastUpdateTime().getTime());
    }

    /**
     * 以当前线程的固定时钟模拟进入续期窗口。续期仅改变有效期，改密前创建的会话仍应被拒绝。
     */
    @Test
    void refreshesWithinWindowWithoutChangingCreationTime() {
        long now = SystemClock.now();
        try (var clock = mockStatic(SystemClock.class)) {
            clock.when(SystemClock::now).thenReturn(now);
            String token = sessions.saveSession(session("active")).getShaToken();
            var renewed = sessions.refreshSession(token, null, null);
            long expiry = now + TimeUnit.HOURS.toMillis(3);
            assertEquals(expiry, renewed.getExpireTimeSeconds());
            assertEquals(expiry, sessions.refreshSession(token, 1, TimeUnit.MINUTES).getExpireTimeSeconds());
            var user = SecurityUser.of(1L, "viewer", null);
            user.setPwdChangedAt(new Date(3_000L));
            assertFalse(LoginGuard.sessionCurrent(user, renewed));

            long windowStart = expiry - TimeUnit.MINUTES.toMillis(10);
            clock.when(SystemClock::now).thenReturn(windowStart);
            sessions.refreshSession(token, 30, TimeUnit.MINUTES);
            assertEquals(windowStart + TimeUnit.MINUTES.toMillis(30), sessions.getSession(token).getExpireTimeSeconds());
        }
    }

    /**
     * 已撤销、摘要不符和过期的会话不能保存，已缓存的会话在到期瞬间也不能通过续期恢复。
     */
    @Test
    void refusesInvalidAndExpiredSessions() {
        var revoked = session("revoked");
        revoked.setIsInvalid(1);
        var tampered = session("tampered");
        tampered.setRealToken("changed");
        var expired = session("expired");
        expired.setExpireTimeSeconds(1L);
        for (var invalid : List.of(revoked, tampered, expired)) {
            assertNull(sessions.saveSession(invalid));
            assertNull(sessions.getSession(invalid.getShaToken()));
        }
        var active = sessions.saveSession(session("active"));
        try (var clock = mockStatic(SystemClock.class)) {
            clock.when(SystemClock::now).thenReturn(active.getExpireTimeSeconds());
            assertNull(sessions.refreshSession(active.getShaToken(), null, null));
            sessions.clearInValidSession();
            assertNull(sessions.getSession(active.getShaToken()));
            assertNull(sessions.getSessionByUserName("viewer"));
        }
    }

    /**
     * 达到容量后优先淘汰最久未访问的令牌。容器关闭后，所有查询入口均应失效。
     */
    @Test
    void evictsLeastRecentlyUsedSessionAndClearsOnDestroy() {
        var settings = new SauthProperties();
        assertEquals(1024, settings.getSessionMemoryMaxSize());
        settings.setSessionMemoryMaxSize(2);
        settings.setSessionRefreshTimeRemaining(0);
        var limited = new JvmMemorySessionStrategy(settings);
        var first = limited.saveSession(session("first"));
        var second = limited.saveSession(session("second"));
        assertNotNull(limited.getSession(first.getShaToken()));
        limited.saveSession(session("third"));
        assertNull(limited.getSession(second.getShaToken()));
        assertNull(limited.getSessionByJwt("viewer", "second"));
        assertNotNull(limited.getSession(first.getShaToken()));
        assertNotNull(limited.getSessionByJwt("viewer", "third"));
        limited.destroy();
        assertNull(limited.getSession(first.getShaToken()));
        assertNull(limited.getSessionByJwt("viewer", "third"));
        assertNull(limited.getSessionByUserName("viewer"));
    }

    /**
     * 容器创建会话存储时应拒绝无效的容量、有效期或续期窗口。
     *
     * @param capacity 最大会话数
     * @param lifetime 会话有效秒数
     * @param window 续期窗口秒数
     */
    @ParameterizedTest
    @CsvSource({"0,60,0", "1,0,0", "1,60,-1"})
    void rejectsInvalidSettings(int capacity, int lifetime, int window) {
        var settings = new SauthProperties();
        settings.setSessionMemoryMaxSize(capacity);
        settings.setSessionExpireTimeSeconds(lifetime);
        settings.setSessionRefreshTimeRemaining(window);
        assertThrows(IllegalArgumentException.class, () -> new JvmMemorySessionStrategy(settings));
    }

    /**
     * 构造同一账号、创建时间相同而令牌不同的多终端会话，使用框架自身的有效性校验。
     *
     * @param id 标识当前终端的模拟签名令牌
     * @return 一分钟后到期的普通会话
     */
    private SecuritySession session(String id) {
        var session = new SecuritySession();
        session.setUsername("viewer");
        session.setRealToken(id);
        session.setShaTokenSalt("test");
        session.setShaToken(session.genShaToken());
        session.setCreateTime(new Date(1_000L));
        session.setLastUpdateTime(new Date(2_000L));
        session.setExpireTimeSeconds(SystemClock.now() + TimeUnit.MINUTES.toMillis(1));
        return session;
    }
}
