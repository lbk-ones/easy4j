package io.github.lbkones.sauth.login;

import org.springframework.context.support.GenericApplicationContext;
import org.springframework.mail.MailSender;
import org.springframework.mail.SimpleMailMessage;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import io.github.lbkones.base.properties.SauthProperties;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.dbaccess.dll.op.DynamicDDL;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.dbaccess.orm.conditions.UpdateBuild;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import io.github.lbkones.sauth.domain.SecuritySession;
import io.github.lbkones.sauth.domain.SecurityUser;
import io.github.lbkones.sauth.encryption.PwdEncryptionService;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.crypto.DigestUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.mock.env.MockEnvironment;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 用真实 H2 和内置口令算法覆盖别名、两入口配置、一次性校验、失败并发及改密事务。
 * 每个用例独立建库，不依赖真实邮箱或外部中间件。
 */
class SauthLoginGuardTest {
    private static final String PASSWORD = "Secure-login-2026";
    private static final String EMAIL = "tester@example.org";
    private final SauthProperties settings = new SauthProperties();
    private final PwdEncryptionService passwords = new PwdEncryptionService();
    private EmbeddedDatabase db;
    private IDBAccess orm;
    private String delivered;

    /**
     * 直接使用动态建表模型，准备具有多种登录标识的同一账号。
     */
    @BeforeEach
    void prepare() {
        db = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2).generateUniqueName(true).build();
        for (var model : List.of(SecurityUser.class, LoginProof.class, SecuritySession.class)) {
            try (var ddl = new DynamicDDL(db, null, model)) {
                ddl.autoDDLByJavaClass(true);
            }
        }
        orm = OrmFactory.getInternal(db, c -> c.setInTransaction(false).setPrintSqlIs(false));
        var user = SecurityUser.of(null, "lin", "林");
        user.setEmail(EMAIL);
        user.setPhone("12345678901");
        user.setIdCard("TEST-ID-X");
        user.setPwdSalt(PwdEncryptionService.newSalt());
        user.setPassword(passwords.encrypt(PASSWORD, user));
        user.setCreateTime(new Date(1000L));
        orm.save(user, SecurityUser.class);
        settings.getLogin().setIdentifiers(List.of("username", "email", "phone", "idCard"));
        settings.getOauth2().setServerEnabled(true);
    }

    /**
     * 每例完成后释放数据库。
     */
    @AfterEach
    void release() {
        db.shutdown();
    }

    /**
     * 使用仅保留在测试内存中的邮件替身。
     *
     * @return 本例策略服务
     */
    private LoginGuard guard() {
        return new LoginGuard(settings, db, passwords, (address, code, seconds, from) -> {
            assertEquals(EMAIL, address);
            delivered = code;
        }, true);
    }

    /**
     * 每次重新读取，避免断言命中旧对象。
     *
     * @return 测试主账号
     */
    private SecurityUser stored() {
        return orm.queryOne(WhereBuild.get().eq("username", "lin"), SecurityUser.class);
    }

    /**
     * 模拟两个入口提交的最小登录凭据。
     *
     * @param name 标识
     * @param password 可选密码
     * @param portal 是否使用统一登录
     * @param code 可选邮箱口令
     * @return 独立请求
     */
    private LoginAccount request(String name, String password, boolean portal, String code) {
        var account = new LoginAccount(portal, null, code, null, null, null, null);
        account.setUsername(name);
        account.setPassword(password);
        account.setIp("127.0.0.1");
        return account;
    }

    /**
     * 直接调用服务时没有附加登录字段，仍使用本地策略。启用验证码后不能通过同一路径跳过挑战。
     */
    @Test
    void appliesLocalPolicyToPlainUsers() {
        settings.getOauth2().setServerEnabled(false);
        var guard = guard();
        assertSame(guard.policy(false), guard.policy(true));
        var plain = SecurityUser.of(null, EMAIL, null);
        plain.setPassword(PASSWORD);
        assertEquals("lin", guard.authenticate(plain).getUsername());
        assertEquals("lin", plain.getUsername());
        assertEquals(stored().getUserId(), plain.getUserId());

        settings.getLogin().setCaptcha(true);
        var protectedGuard = guard();
        var denied = assertThrows(LoginDenied.class, () -> protectedGuard.authenticate(plain));
        assertEquals("invalid_challenge", denied.getCode());
        assertEquals(400, denied.getStatus());
    }

    /**
     * 组合凭据或选择错误标识时应在消费邮箱口令之前拒绝，且不能累计为密码错误。
     */
    @Test
    void rejectsMixedCredentialsBeforeConsumingEmailCode() {
        settings.getLogin().setEmailCode(true);
        settings.getLogin().setCountFailures(true);
        var guard = guard();
        guard.send(request(EMAIL, null, false, null));
        var mixed = request(EMAIL, PASSWORD, false, delivered);
        var wrongField = new LoginAccount(false, "phone", delivered, null, null, null, null);
        var changing = new LoginAccount(false, "email", delivered, null, null, null, "New-Pass-2026");
        for (var attempt : List.of(mixed, wrongField, changing)) {
            attempt.setUsername(EMAIL);
            var denied = assertThrows(LoginDenied.class, () -> guard.authenticate(attempt));
            assertEquals("invalid_credentials", denied.getCode());
            assertEquals(401, denied.getStatus());
        }
        assertEquals(0L, stored().getPwdFailureTotal());
        assertEquals("lin", guard.authenticate(request(EMAIL, null, false, delivered)).getUsername());
    }

    /**
     * 同一邮箱的已删除账号不能参与歧义判断，显式选择标识时不能再尝试其他列。
     */
    @Test
    void restrictsAliasLookupToActiveAccountsAndSelectedField() {
        var deleted = SecurityUser.of(null, "deleted", "已删除");
        deleted.setEmail(EMAIL);
        deleted.setIsDeleted(1);
        orm.save(deleted, SecurityUser.class);

        var guard = guard();
        assertEquals("lin", guard.authenticate(request(EMAIL, PASSWORD, false, null)).getUsername());
        var input = new LoginAccount(false, "username", null, null, null, null, null);
        input.setUsername(EMAIL);
        input.setPassword(PASSWORD);
        assertEquals("invalid_credentials", assertThrows(LoginDenied.class, () -> guard.authenticate(input)).getCode());
    }

    /**
     * 普通入口支持多个标识，统一登录显式限定邮箱后不得接受用户名。重复地址拒绝自动识别。
     */
    @Test
    void resolvesOnlyUnambiguousAllowedAliases() {
        settings.getOauth2().getLogin().setIdentifiers(List.of("email"));
        var guard = guard();
        for (String id : List.of("lin", "12345678901", "TESTER@example.org", "test-id-x")) {
            var input = request(id, PASSWORD, false, null);
            assertEquals(stored().getUserId(), guard.authenticate(input).getUserId());
            assertEquals("lin", input.getUsername());
        }
        assertThrows(LoginDenied.class, () -> guard.authenticate(request("lin", PASSWORD, true, null)));
        assertEquals("lin", guard.authenticate(request(EMAIL, PASSWORD, true, null)).getUsername());
        var other = SecurityUser.of(null, "other", "另一个");
        other.setEmail(EMAIL);
        orm.save(other, SecurityUser.class);
        assertThrows(LoginDenied.class, () -> guard.authenticate(request(EMAIL, PASSWORD, true, null)));
    }

    /**
     * 同一账号通过不同标识并发输错，统计不丢失。锁定和解锁跨入口共享，成功后保留累计数。
     *
     * @throws Exception 并发验证失败或超时
     */
    @Test
    void serializesErrorsAndPreservesTotals() throws Exception {
        settings.getLogin().setMaxFailures(4);
        var guard = guard();
        var pool = Easy4jThreads.newFixedThreadPool(4, "login-attempt");
        var start = new CountDownLatch(1);
        try {
            var results = new ArrayList<Future<String>>();
            for (int i = 0; i < 4; i++) {
                boolean portal = i % 2 == 0;
                results.add(pool.submit(() -> {
                    start.await();
                    var input = request(portal ? EMAIL : "lin", "wrong", portal, null);
                    return assertThrows(LoginDenied.class, () -> guard.authenticate(input)).getCode();
                }));
            }
            start.countDown();
            for (var result : results) assertEquals("invalid_credentials", result.get(15, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
        assertEquals(4, stored().getPwdErrorCount());
        assertEquals(4L, stored().getPwdFailureTotal());
        assertEquals("too_many_attempts", assertThrows(LoginDenied.class,
                () -> guard.authenticate(request("lin", PASSWORD, false, null))).getCode());
        orm.update(new UpdateBuild().set(true, "pwd_locked_until", new Date(1000L))
                .eq("username", "lin"), SecurityUser.class);
        guard.authenticate(request(EMAIL, PASSWORD, true, null));
        assertEquals(0, stored().getPwdErrorCount());
        assertNull(stored().getPwdLockedUntil());
        assertEquals(4L, stored().getPwdFailureTotal());
    }

    /**
     * 邮箱申请限频且不会投递到未登记的邮箱。凭据绑定租户和入口，使用后立即失效。
     */
    @Test
    void consumesEmailCodeOnlyInIssuingScope() {
        settings.getLogin().setEmailCode(true);
        var guard = guard();
        guard.send(request("missing@example.org", null, false, null));
        assertNull(delivered);
        var send = request(EMAIL, null, false, null);
        send.setTenantId(1L);
        guard.send(send);
        assertTrue(delivered.matches("[0-9]{6}"));
        assertEquals("too_many_attempts", assertThrows(LoginDenied.class, () -> guard.send(send)).getCode());
        var wrong = request(EMAIL, null, true, delivered);
        wrong.setTenantId(1L);
        assertThrows(LoginDenied.class, () -> guard.authenticate(wrong));
        var other = request(EMAIL, null, false, delivered);
        other.setTenantId(2L);
        assertThrows(LoginDenied.class, () -> guard.authenticate(other));
        var input = request(EMAIL, null, false, delivered);
        input.setTenantId(1L);
        assertEquals("lin", guard.authenticate(input).getUsername());
        assertThrows(LoginDenied.class, () -> guard.authenticate(requestForTenant(delivered)));
    }

    /**
     * 还原首次登录提交前的邮箱标识，确保重放以完全相同的凭据发起。
     *
     * @param code 首次邮件验证码
     * @return 已选租户的邮箱请求
     */
    private LoginAccount requestForTenant(String code) {
        var input = request(EMAIL, null, false, code);
        input.setTenantId(1L);
        return input;
    }

    /**
     * 图形和滑块均为必选。错误答案同样销毁记录，未携带挑战不能跳过。
     */
    @Test
    void consumesChallengesOnFailureAndSuccess() {
        settings.getLogin().setSlider(true);
        settings.getOauth2().getLogin().setCaptcha(true);
        var guard = guard();
        var both = guard.challenge(true, "127.0.0.1");
        assertTrue(both.get("captchaImage").toString().startsWith("data:image/png;base64,"));
        assertTrue(both.get("sliderImage").toString().startsWith("data:image/png;base64,"));
        String id = both.get("challengeId").toString();
        var invalid = new LoginAccount(true, null, null, id, "00000", "50", null);
        assertThrows(LoginDenied.class, () -> guard.authenticate(invalid));
        assertNull(orm.queryByPrimaryKey(DigestUtil.sha256Hex("picture:true:" + id), LoginProof.class));
        assertThrows(LoginDenied.class, () -> guard.authenticate(request("lin", PASSWORD, false, null)));
        String slider = guard.challenge(false, "127.0.0.1").get("challengeId").toString();
        var proof = orm.queryByPrimaryKey(DigestUtil.sha256Hex("picture:false:" + slider), LoginProof.class);
        var valid = new LoginAccount(false, null, null, slider, null, proof.getSliderTarget().toString(), null);
        valid.setUsername("lin");
        valid.setPassword(PASSWORD);
        guard.authenticate(valid);
        assertThrows(LoginDenied.class, () -> guard.authenticate(valid));
    }

    /**
     * 历史账号沿用创建时间，检查原密码、模板、改密日期和旧会话失效。
     */
    @Test
    void rotatesExpiredPasswordAndRejectsReuse() {
        settings.getLogin().setPasswordMaxDays(30);
        settings.getLogin().setPasswordTemplate("strict");
        var guard = guard();
        assertTrue(guard.options(false).get("passwordRule").toString().contains("符号"));
        var old = new SecuritySession();
        old.setCreateTime(new Date(2000L));
        try (var ignored = Easy4j.useEnvironment(new MockEnvironment()
                .withProperty("easy4j.sauth.login.password-template", "strict"))) {
            assertEquals("password_expired", assertThrows(LoginDenied.class,
                    () -> guard.authenticate(request("lin", PASSWORD, false, null))).getCode());
            for (String value : List.of(PASSWORD, "letters-only", "Changed!Login-2026")) {
                var input = new LoginAccount(false, null, null, null, null, null, value);
                input.setUsername("lin");
                input.setPassword(PASSWORD);
                if (value.startsWith("Changed")) guard.authenticate(input);
                else assertThrows(LoginDenied.class, () -> guard.authenticate(input));
            }
            assertNotNull(stored().getPwdChangedAt());
            assertFalse(LoginGuard.sessionCurrent(stored(), old));
            assertThrows(LoginDenied.class, () -> guard.authenticate(request("lin", PASSWORD, false, null)));
            guard.authenticate(request("lin", "Changed!Login-2026", false, null));
        }
    }

    /**
     * 真实绑定验证普通入口继承、单点登录覆盖、正则和无效配置快速失败。
     */
    @Test
    void bindsOverridesAndRejectsInvalidRules() {
        var env = new MockEnvironment()
                .withProperty("easy4j.sauth.login.identifiers", "email,id-card")
                .withProperty("easy4j.sauth.login.captcha", "true")
                .withProperty("easy4j.sauth.login.password-template", "strong")
                .withProperty("easy4j.sauth.oauth2.server-enabled", "true")
                .withProperty("easy4j.sauth.oauth2.login.captcha", "false")
                .withProperty("easy4j.sauth.oauth2.login.password-regex", "App-.{12,}");
        try (var ignored = Easy4j.useEnvironment(env)) {
            var properties = Easy4j.getEjSysProperties().getSauth();
            assertTrue(new LoginPolicy(properties, false).captcha);
            var oauth = new LoginPolicy(properties, true);
            assertFalse(oauth.captcha);
            assertEquals(List.of("email", "idCard"), oauth.identifiers);
            assertThrows(EasyException.class, () -> LoginPolicy.validatePassword("Other-user-2026"));
            LoginPolicy.validatePassword("App-Test-User-2026");
        }
        settings.getLogin().setLockSeconds(-1);
        assertThrows(IllegalArgumentException.class, this::guard);
    }

    /**
     * 模拟确定的图形题目，保留实际 PNG 绘制、签名、滑块与数据库消费过程。
     * 同时开启两项校验时，只有正确组合可以使用一次。
     */
    @Test
    void requiresBothCaptchaAndSlider() {
        settings.getLogin().setCaptcha(true);
        settings.getLogin().setSlider(true);
        var guard = guard();
        try (var images = Mockito.mockStatic(LoginImages.class, Mockito.CALLS_REAL_METHODS)) {
            images.when(LoginImages::captcha).thenReturn("ABC23");
            for (boolean correct : List.of(false, true)) {
                String id = guard.challenge(true, "127.0.0.1").get("challengeId").toString();
                var row = orm.queryByPrimaryKey(DigestUtil.sha256Hex("picture:true:" + id), LoginProof.class);
                var input = new LoginAccount(true, null, null, id, "abc23",
                        correct ? row.getSliderTarget().toString() : "0", null);
                input.setUsername("lin");
                input.setPassword(PASSWORD);
                if (correct) assertEquals("lin", guard.authenticate(input).getUsername());
                assertThrows(LoginDenied.class, () -> guard.authenticate(input));
            }
        }
    }

    /**
     * 验证邮件缺失时拒绝启动，存在 Spring 邮件服务时只向登记地址投递且使用指定发件人。
     * 测试替身不连接任何外部邮箱。
     */
    @Test
    void supportsSpringMailAndFailsClosedWithoutSender() {
        settings.getLogin().setEmailCode(true);
        settings.getLogin().setMailFrom("app@example.org");
        assertThrows(IllegalStateException.class, () -> new LoginGuard(settings, db, passwords, null, true));
        try (var app = new GenericApplicationContext()) {
            var mail = Mockito.mock(MailSender.class);
            app.getBeanFactory().registerSingleton("sender", mail);
            app.refresh();
            var guard = new LoginGuard(settings, db, passwords, SpringLoginMail.adapt(app), true);
            guard.send(request(EMAIL, null, false, null));
            var capture = ArgumentCaptor.forClass(SimpleMailMessage.class);
            Mockito.verify(mail).send(capture.capture());
            var message = capture.getValue();
            assertEquals("app@example.org", message.getFrom());
            assertArrayEquals(new String[]{EMAIL}, message.getTo());
            assertTrue(message.getText().matches(".*[0-9]{6}.*"));
        }
    }

    /**
     * 发送失败后原验证码不可使用，错误消息不携带底层投递内容。
     */
    @Test
    void cancelsFailedDelivery() {
        settings.getLogin().setEmailCode(true);
        var guard = new LoginGuard(settings, db, passwords, (to, code, ttl, from) -> {
            delivered = code;
            throw new IllegalStateException("模拟投递失败");
        }, true);
        var failure = assertThrows(LoginDenied.class, () -> guard.send(request(EMAIL, null, false, null)));
        assertEquals("email_unavailable", failure.getCode());
        assertNotNull(delivered);
        assertThrows(LoginDenied.class, () -> guard.authenticate(request(EMAIL, null, false, delivered)));
    }
}
