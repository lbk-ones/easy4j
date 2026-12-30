package io.github.lbkones.sauth.config;

import io.github.lbkones.base.properties.SauthProperties;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.dbaccess.SqlFileEnums;
import io.github.lbkones.pure.spring.SpringUtil;
import io.github.lbkones.sauth.authentication.AuthenticationContext;
import io.github.lbkones.sauth.authentication.JWTUtils;
import io.github.lbkones.sauth.authentication.SimpleUserAuthentication;
import io.github.lbkones.sauth.core.SecurityService;
import io.github.lbkones.sauth.core.loaduser.LoadUserApi;
import io.github.lbkones.sauth.core.loaduser.LoadUserByDb;
import io.github.lbkones.sauth.core.loaduser.LoadUserByDbDefault;
import io.github.lbkones.sauth.domain.SecurityUser;
import io.github.lbkones.sauth.encryption.PwdEncryptionService;
import io.github.lbkones.sauth.login.LoginGuard;
import io.github.lbkones.sauth.session.JvmMemorySessionStrategy;
import io.github.lbkones.sauth.session.SessionStrategy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.env.MockPropertySource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 通过配置绑定和实际加载器工厂验证固定账号列表。各用例独占模拟环境，退出时恢复线程绑定。
 */
class FixedAccountsTest {
    private final MockEnvironment environment = new MockEnvironment();
    private final PwdEncryptionService passwords = new PwdEncryptionService();

    /**
     * 指定数据库会话时只建会话表。验证两个账号的默认和显式显示名在登录、会话、JWT 中分别一致。
     */
    @Test
    void authenticatesWithDatabaseSessionsAndNoUserTable() {
        environment.withProperty("easy4j.sauth.session-storage-type", "db")
                .withProperty("easy4j.sauth.accounts[0].username", "  viewer  ")
                .withProperty("easy4j.sauth.accounts[0].password", "viewer-password")
                .withProperty("easy4j.sauth.accounts[1].username", "operator")
                .withProperty("easy4j.sauth.accounts[1].username-cn", "运维人员")
                .withProperty("easy4j.sauth.accounts[1].password", "operator-password");
        var database = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2).generateUniqueName(true).build();
        var context = new AnnotationConfigApplicationContext();
        context.setEnvironment(environment);
        try (context; var ignored = Easy4j.useApplicationContext(context)) {
            context.getBeanFactory().registerSingleton("dataSource", database);
            context.registerBean("contextConfig", io.github.lbkones.context.Config.class);
            context.register(SpringUtil.class, Config.class);
            context.refresh();
            var service = context.getBean(SecurityService.class);
            var sessions = context.getBean(SessionStrategy.class);
            var viewer = SecurityUser.of(null, "viewer", null);
            viewer.setPassword("operator-password");
            assertThrows(EasyException.class, () -> service.authentication(viewer, null));
            for (var name : List.of("viewer", "operator")) {
                var request = SecurityUser.of(null, name, null);
                request.setPassword(name + "-password");
                var online = service.authentication(request, null);
                var token = online.getSession().getShaToken();
                var session = sessions.getSession(token);
                String displayName = "viewer".equals(name) ? name : "运维人员";
                assertEquals(name, session.getUsername());
                assertEquals(displayName, online.getUserNameCn());
                assertEquals(displayName, session.getUsernameCn());
                assertEquals(displayName, JWTUtils.readVerifiedClaims(session.getRealToken())
                        .get(JWTUtils.JWT_USER_NAME_CN_KEY));
                Easy4j.getContext().clearHash();
            }
            var jdbc = new JdbcTemplate(database);
            assertEquals(2, jdbc.queryForObject("select count(*) from sys_sec_session", Integer.class));
            assertEquals(0, jdbc.queryForObject(
                    "select count(*) from information_schema.tables where table_name = 'SYS_SEC_USER'", Integer.class));
        } finally {
            database.shutdown();
        }
    }

    /**
     * 固定账号默认每次登录创建独立会话。验证显式策略覆盖、无数据源登录及关闭时的令牌回收。
     *
     * @param repeat 显式指定的策略，为空表示省略该配置
     */
    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"default", "public", "new", "kick", "reject"})
    void authenticatesWithMemorySessionsWithoutDataSource(String repeat) {
        if (repeat != null) environment.setProperty("easy4j.sauth.session-repeat-strategy", repeat);
        environment.withProperty("easy4j.sauth.accounts[0].username", "viewer")
                .withProperty("easy4j.sauth.accounts[0].password", "viewer-password");
        var context = new AnnotationConfigApplicationContext();
        context.setEnvironment(environment);
        JvmMemorySessionStrategy sessions;
        String token;
        try (context; var ignored = Easy4j.useApplicationContext(context)) {
            context.registerBean("contextConfig", io.github.lbkones.context.Config.class);
            context.register(SpringUtil.class, Config.class);
            context.refresh();
            assertTrue(new SauthSqlFileSpi().collect().isEmpty());
            sessions = assertInstanceOf(JvmMemorySessionStrategy.class, context.getBean(SessionStrategy.class));
            var service = context.getBean(SecurityService.class);
            token = loginViewer(service);
            assertNotNull(sessions.getSession(token));
            if ("reject".equals(repeat)) {
                assertThrows(EasyException.class, () -> loginViewer(service));
            } else {
                String next = loginViewer(service);
                assertEquals("default".equals(repeat) || "public".equals(repeat), token.equals(next));
                assertNotNull(sessions.getSession(next));
                assertEquals(next, sessions.getSessionByUserName("viewer").getShaToken());
            }
            assertEquals("kick".equals(repeat), sessions.getSession(token) == null);
        }
        assertNull(sessions.getSessionByUserName("viewer"));
        assertNull(sessions.getSession(token));
    }

    /**
     * 模拟一次独立请求，清除线程上下文以免复用上次登录的身份。
     *
     * @param service 当前容器的认证服务
     * @return 新建或复用的访问令牌
     * @throws EasyException 重复登录被策略拒绝
     */
    private String loginViewer(SecurityService service) {
        var request = SecurityUser.of(null, "viewer", null);
        request.setPassword("viewer-password");
        try {
            return service.authentication(request, null).getSession().getShaToken();
        } finally {
            Easy4j.getContext().clearHash();
        }
    }

    /**
     * 添加账号列表后不再建用户表和会话表。省略签名密钥时使用自动生成的值，显式无效值在迁移前失败。
     */
    @Test
    void selectsFixedAccountsFromListBeforeMigration() {
        var env = new MockEnvironment()
                .withProperty("easy4j.sauth.enabled", "true")
                .withProperty("easy4j.sauth.server", "true");
        try (var ignored = Easy4j.useEnvironment(env)) {
            var spi = new SauthSqlFileSpi();
            assertEquals(List.of(SqlFileEnums.DB_AUTH_USER, SqlFileEnums.DB_AUTH_USER_SESSION), spi.collect());
            env.setProperty("easy4j.sauth.accounts[0].username", "viewer");
            env.setProperty("easy4j.sauth.accounts[0].password", "test-only");
            assertTrue(spi.collect().isEmpty());
            for (String invalid : List.of("", "   ", "${MISSING_SECRET}", new SauthProperties().getJwtSecret())) {
                env.setProperty("easy4j.sauth.jwt-secret", invalid);
                assertTrue(assertThrows(IllegalStateException.class, spi::collect).getMessage().contains("jwt-secret"));
            }
            env.setProperty("easy4j.sauth.jwt-secret", "test-only-application-secret");
            assertTrue(spi.collect().isEmpty());
            env.setProperty("easy4j.sauth.server", "false");
            env.setProperty("easy4j.sauth.jwt-secret", "");
            assertTrue(spi.collect().isEmpty());
            assertFalse(new Config().loadUserByDbDefault(passwords).select());
        }
    }

    /**
     * 独立应用即使先后配置相同账号也只能访问当前容器中的凭据。Simple 认证和普通查询共用账号索引。
     */
    @Test
    void selectsRequestedAccountInCurrentApplication() {
        environment.withProperty("easy4j.sauth.accounts[0].username", "first")
                .withProperty("easy4j.sauth.accounts[0].password", "first-password")
                .withProperty("easy4j.sauth.accounts[1].username", "second");
        for (var password : List.of("before", "after")) {
            environment.setProperty("easy4j.sauth.accounts[1].password", password);
            var context = new GenericApplicationContext();
            context.setEnvironment(environment);
            try (context; var ignored = Easy4j.useApplicationContext(context)) {
                context.registerBean(SpringUtil.class);
                context.registerBean(LoadUserByDb.class, () -> new Config().loadUserByDbDefault());
                context.refresh();
                var login = new AuthenticationContext();
                login.setReqUser(SecurityUser.of(null, "second", null));
                login.getReqUser().setPassword(password);
                var match = new SimpleUserAuthentication().queryUser(login);
                assertEquals("second", match.getUsername());
                assertEquals(passwords.encrypt(password, match), match.getPassword());
                assertEquals(match.getPassword(), LoadUserApi.getByUserName(login.getReqUser()).getPassword());
                login.setReqUser(SecurityUser.of(null, "unknown", null));
                assertNull(new SimpleUserAuthentication().queryUser(login));
            }
        }
    }

    /**
     * 应用自定义用户加载器会覆盖默认 Bean。即使关闭自动建表，也必须在启动时拒绝账号来源冲突。
     */
    @Test
    void rejectsExternalLoaderEvenWhenSchemaInitializationIsDisabled() {
        environment.withProperty("easy4j.sauth.accounts[0].username", "ana")
                .withProperty("easy4j.sauth.accounts[0].password", "first")
                .withProperty("easy4j.disabled.db.autoddl", "true");
        try (var context = new GenericApplicationContext()) {
            context.setEnvironment(environment);
            context.registerBean(LoadUserByDb.class, () -> request -> null);
            context.refresh();
            var startup = new Config().sauthSchemaInitialization(context);
            assertThrows(IllegalStateException.class, startup::afterSingletonsInstantiated);
        }
    }

    /**
     * 只规范配置中的登录名，显示名按账号独立推导，登录请求精确匹配，密码保留空格和美元符号。
     */
    @Test
    void loadsOnlyConfiguredAccountsAndIsolatesRequests() {
        environment.withProperty("easy4j.sauth.accounts[0].username", "  Ana  ")
                .withProperty("easy4j.sauth.accounts[0].username-cn", "安")
                .withProperty("easy4j.sauth.accounts[0].password", "${FIRST_PASSWORD}")
                .withProperty("FIRST_PASSWORD", " $first ")
                .withProperty("easy4j.sauth.accounts[1].username", "lin")
                .withProperty("easy4j.sauth.accounts[1].password", "$second");
        try (var ignored = Easy4j.useEnvironment(environment)) {
            var loader = new Config().loadUserByDbDefault(passwords);
            assertTrue(loader.select());
            assertNull(loader.loadUserByUserName(null));
            var request = SecurityUser.of(null, "Ana", null);
            var ana = loader.loadUserByUserName(request);
            var lin = loader.loadUserByUserName(SecurityUser.of(null, "lin", null));
            assertEquals("Ana", ana.getUsername());
            assertEquals("安", ana.getUsernameCn());
            assertEquals("lin", lin.getUsernameCn());
            assertTrue(ana.isEnabled());
            assertNotEquals(ana.getPwdSalt(), lin.getPwdSalt());
            assertEquals(passwords.encrypt(" $first ", ana), ana.getPassword());
            assertNotEquals(passwords.encrypt("$first", ana), ana.getPassword());
            assertEquals(passwords.encrypt("$second", lin), lin.getPassword());
            for (String name : List.of("ana", " Ana ", "unknown")) {
                assertNull(loader.loadUserByUserName(SecurityUser.of(null, name, null)));
            }

            /*
             * 模拟认证流程写入当前令牌和扩展属性，下一次加载相同账号不能携带上次的会话。
             */
            ana.setShaToken("first-request");
            ana.getExtMap().put("device", "first");
            var next = loader.loadUserByUserName(request);
            assertNotSame(ana, next);
            assertNull(next.getShaToken());
            assertTrue(next.getExtMap().isEmpty());
            assertEquals(ana.getPwdSalt(), next.getPwdSalt());
            var settings = Easy4j.getEjSysProperties().getSauth();
            assertEquals(List.of(SqlFileEnums.DB_AUTH_USER_SESSION), SauthSqlFileSpi.entries(settings, true));
            assertTrue(SauthSqlFileSpi.entries(settings, false).isEmpty());
        }
    }

    /**
     * 缺失、纯空白或无法解析的配置必须在创建加载器时被拒绝。
     *
     * @param username 登录名，为空表示未配置
     * @param password 测试密码，为空表示未配置
     */
    @ParameterizedTest(name = "无效凭据第 {index} 组")
    @CsvSource({",pass", "ana,", "'  ',pass", "ana,'  '", "${MISSING_USER},pass", "ana,${MISSING_PASSWORD}"})
    void rejectsIncompleteCredentials(String username, String password) {
        if (username != null) environment.setProperty("easy4j.sauth.accounts[0].username", username);
        if (password != null) environment.setProperty("easy4j.sauth.accounts[0].password", password);
        try (var ignored = Easy4j.useEnvironment(environment)) {
            assertThrows(IllegalStateException.class, () -> new Config().loadUserByDbDefault(passwords));
        }
    }

    /**
     * 第二项去掉首尾空格后与第一项重名，或者列表与其他账号来源冲突时，均应阻止启动。
     *
     * @param option 与当前列表冲突的认证配置项
     * @param value 冲突配置值
     */
    @ParameterizedTest
    @CsvSource({"accounts[1].username,' ana '", "rbac-enabled,true", "user-impl-type,extra"})
    void rejectsConflictingSettings(String option, String value) {
        environment.withProperty("easy4j.sauth.accounts[0].username", "ana")
                .withProperty("easy4j.sauth.accounts[0].password", "first")
                .withProperty("easy4j.sauth.accounts[1].username", "lin")
                .withProperty("easy4j.sauth.accounts[1].password", "second")
                .withProperty("easy4j.sauth." + option, value);
        try (var ignored = Easy4j.useEnvironment(environment)) {
            assertThrows(IllegalStateException.class, () -> new Config().loadUserByDbDefault(passwords));
        }
    }

    /**
     * 仅配置一组凭据时仍按登录名精确查询，未知登录名不能使用列表中的唯一账号。
     */
    @Test
    void singleEntryRequiresMatchingUsername() {
        environment.withProperty("easy4j.sauth.accounts[0].username", "viewer")
                .withProperty("easy4j.sauth.accounts[0].username-cn", "看板用户")
                .withProperty("easy4j.sauth.accounts[0].password", "viewer-pass");
        var context = new GenericApplicationContext();
        context.setEnvironment(environment);
        try (context; var ignored = Easy4j.useApplicationContext(context)) {
            context.registerBean(SpringUtil.class);
            context.registerBean(LoadUserByDb.class, () -> new Config().loadUserByDbDefault(passwords));
            context.refresh();
            var user = LoadUserApi.getSimpleUser(SecurityUser.of(null, "viewer", null));
            assertEquals("看板用户", user.getUsernameCn());
            assertEquals(passwords.encrypt("viewer-pass", user), user.getPassword());
            assertNull(LoadUserApi.getSimpleUser(SecurityUser.of(null, "unknown", null)));
            assertNull(LoadUserApi.getSimpleUser(null));
            assertNull(LoadUserApi.getByUserName(SecurityUser.of(null, "unknown", null)));
        }
    }

    /**
     * 未配置固定账号时，Simple 认证不能向其他账号来源查询，即使该来源能返回同名用户。
     */
    @Test
    void simpleAuthenticationNeverCallsAnotherLoader() {
        var context = new GenericApplicationContext();
        context.setEnvironment(environment);
        try (context; var ignored = Easy4j.useApplicationContext(context)) {
            context.registerBean(SpringUtil.class);
            context.registerBean(LoadUserByDb.class, () -> request -> fail("固定账号认证不应调用其他加载器"));
            context.refresh();
            var login = new AuthenticationContext();
            login.setReqUser(SecurityUser.of(null, "viewer", null));
            assertNull(new SimpleUserAuthentication().queryUser(login));
            assertNotNull(login.getErrorCode());
        }
    }

    /**
     * 省略列表时默认使用用户表，显式清空列表时拒绝启动，避免意外放开用户表登录。
     */
    @Test
    void distinguishesAbsentAndEmptyLists() {
        environment.withProperty("easy4j.sauth.enabled", "true").withProperty("easy4j.sauth.server", "true");
        try (var ignored = Easy4j.useEnvironment(environment)) {
            var config = new Config();
            var loader = assertInstanceOf(LoadUserByDbDefault.class, config.loadUserByDbDefault(passwords));
            assertTrue(loader.select());
            var settings = Easy4j.getEjSysProperties().getSauth();
            assertEquals(List.of(SqlFileEnums.DB_AUTH_USER), SauthSqlFileSpi.entries(settings, false));

            environment.getPropertySources().addFirst(new MockPropertySource("empty-list")
                    .withProperty("easy4j.sauth.accounts", List.of()));
            assertThrows(IllegalStateException.class, () -> config.loadUserByDbDefault(passwords));
            assertThrows(IllegalStateException.class, new SauthSqlFileSpi()::collect);
        }
    }

    /**
     * 验证码依赖用户池。固定账号列表不能启用增强登录，也不应为此声明校验表。
     */
    @Test
    void rejectsEnhancedLoginWithoutUserPool() {
        environment.withProperty("easy4j.sauth.accounts[0].username", "ana")
                .withProperty("easy4j.sauth.accounts[0].password", "first")
                .withProperty("easy4j.sauth.login.captcha", "true");
        var settings = Easy4j.getEjSysPropertiesFromEnv(environment).getSauth();
        assertTrue(SauthSqlFileSpi.entries(settings, false).isEmpty());
        assertThrows(IllegalStateException.class, () -> new LoginGuard(settings, null, passwords, null, false));
    }
}
