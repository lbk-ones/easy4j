package io.github.lbkones.sauth.login;

import io.github.lbkones.base.properties.SauthProperties;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.dbaccess.orm.conditions.UpdateBuild;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import io.github.lbkones.pure.core.ObjectUtil;
import io.github.lbkones.pure.crypto.SecureUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.time.SystemClock;
import io.github.lbkones.sauth.controller.RbacIdentity;
import io.github.lbkones.sauth.domain.ISecurityEasy4jSession;
import io.github.lbkones.sauth.domain.ISecurityEasy4jUser;
import io.github.lbkones.sauth.domain.SecuritySession;
import io.github.lbkones.sauth.domain.SecurityUser;
import io.github.lbkones.sauth.encryption.IPwdEncryptionService;
import io.github.lbkones.sauth.encryption.PwdEncryptionService;
import io.github.lbkones.sauth.rbac.RbacService;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * 负责内置用户池在两个入口的身份定位、挑战、错误统计和到期改密。
 * 每个应用独立装配。由主库按全局账号串行化错误统计，策略和发送器可并发复用。
 */
public final class LoginGuard {
    private static final List<String> EMAIL_ONLY = List.of("email");
    private static final Pattern EMAIL_ADDRESS = Pattern.compile("[^@\\s,;<>]+@[^@\\s,;<>]+\\.[^@\\s,;<>]+");
    private static final int MAX_IDENTIFIER_LENGTH = 254;

    private final List<LoginPolicy> policies;
    private final boolean enabled;
    private final IPwdEncryptionService passwords;
    private final boolean databaseSessions;
    private final IDBAccess orm;
    private final TransactionTemplate tx;
    private final LoginProofs proofs;
    private final RbacService rbac;

    /**
     * 绑定主库和应用策略，邮件功能开启时必须存在可用投递器。
     *
     * @param settings         当前认证服务配置
     * @param source           主数据源，未启用增强认证时可为空
     * @param passwords        应用口令摘要服务，仅增强认证需要
     * @param mail             可选邮件发送器
     * @param databaseSessions 是否使用数据库会话
     * @throws IllegalStateException 当前账号来源或邮件服务无法执行已配置的策略
     */
    public LoginGuard(SauthProperties settings, DataSource source, IPwdEncryptionService passwords,
                      LoginMailSender mail, boolean databaseSessions) {
        this.passwords = passwords;
        this.databaseSessions = databaseSessions;
        policies = LoginPolicy.active(settings);
        enabled = policies.stream().anyMatch(LoginPolicy::enabled);
        if (!enabled) {
            orm = null;
            tx = null;
            proofs = null;
            rbac = null;
            return;
        }
        if (settings.hasFixedAccounts() || !"default".equals(settings.getUserImplType())) {
            throw new IllegalStateException("增强登录策略需要内置用户池，请关闭固定账号或使用自定义认证器");
        }
        if (mail == null && policies.stream().anyMatch(LoginPolicy::usesMail)) {
            throw new IllegalStateException("邮箱验证码需要 LoginMailSender 或已配置的 Spring MailSender");
        }

        orm = OrmFactory.getInternal(source, config -> config.setInTransaction(true).setPrintSqlIs(false));
        tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        proofs = new LoginProofs(orm, tx, mail, settings.getJwtSecret());
        rbac = settings.isRbacEnabled() ? new RbacService(orm) : null;
    }

    /**
     * 判断是否需要接管内置账号密码认证。
     *
     * @return 任一入口配置了额外登录要求时为真
     */
    public boolean enabled() {
        return enabled;
    }

    /**
     * 普通策略位于首项，只有启用统一登录时才有第二项。
     *
     * @param portal 是否为统一登录
     * @return 合并后的策略
     */
    public LoginPolicy policy(boolean portal) {
        return portal && policies.size() > 1 ? policies.get(1) : policies.get(0);
    }

    /**
     * 只公开展示必需的策略字段，共用账号密码需要同时满足两端要求。
     *
     * @param portal 是否为统一登录
     * @return 当前服务启动时生效的登录选项
     */
    public Map<String, Object> options(boolean portal) {
        return policy(portal).options(LoginPolicy.describe(policies));
    }

    /**
     * 创建指定入口的一次性图形与滑块挑战。
     *
     * @param portal 是否为统一登录
     * @param ip     请求来源
     * @return 挑战编号和已启用的图片
     * @throws LoginDenied 请求过于频繁
     */
    public Map<String, Object> challenge(boolean portal, String ip) {
        return enabled ? proofs.challenge(policy(portal), portal, ip) : Map.of();
    }

    /**
     * 只向唯一匹配且有权登录的用户池邮箱发送验证码。对未知账号和租户返回同一结果。
     *
     * @param account 由服务端标记入口和来源的请求
     * @throws LoginDenied 邮箱模式未开启、挑战无效、发送过频或投递失败
     */
    public void send(LoginAccount account) {
        var policy = policy(account.isPortal());
        if (!policy.emailCode) {
            throw new LoginDenied("email_unavailable", 400);
        }
        proofs.verify(policy, account);
        String address = account.getUsername();
        if (StrUtil.isBlank(address) || address.length() > MAX_IDENTIFIER_LENGTH
                || !EMAIL_ADDRESS.matcher(address).matches()) {
            throw new LoginDenied("invalid_credentials", 400);
        }

        var user = resolve(EMAIL_ONLY, address);
        boolean canLogin = RbacIdentity.enabled(user) && !locked(user, SystemClock.now())
                && hasTenantAccess(user, account.getTenantId());
        proofs.send(policy, account, canLogin ? user : null);
    }

    /**
     * 在查询既有会话之前核验一次性凭据并恢复真实用户名，避免依别名生成多套会话。
     *
     * @param request 当前请求，直接调用认证服务没有附加输入时采用普通登录
     * @return 已确认的账号
     * @throws LoginDenied 挑战、账号、凭据或密码有效期不符合要求
     */
    SecurityUser authenticate(ISecurityEasy4jUser request) {
        LoginAccount extra = request instanceof LoginAccount login ? login : new LoginAccount();
        LoginPolicy policy = policy(extra.isPortal());
        proofs.verify(policy, extra);

        String password = request.getPassword();
        boolean byEmail = StrUtil.isNotBlank(extra.getEmailCode());
        var fields = loginFields(policy, extra, password, byEmail);
        var user = resolve(fields, request.getUsername());
        requireCredentials(RbacIdentity.enabled(user));
        long now = SystemClock.now();
        if (locked(user, now)) {
            throw new LoginDenied("too_many_attempts", 429);
        }

        /*
         * 验证码由凭据表一次性消费，只有密码错误才累计到账号锁定计数。
         */
        boolean valid = byEmail ? proofs.email(extra, user) : matchesPassword(user, password);
        if (!valid && !byEmail && policy.count) {
            recordFailure(user, policy);
        }
        requireCredentials(valid && hasTenantAccess(user, request.getTenantId()));

        String replacement = extra.getNewPassword();
        boolean expired = passwordExpired(user, policy.maxDays, now);
        if (expired) {
            validateReplacement(password, replacement);
        } else if (StrUtil.isNotBlank(replacement)) {
            throw new LoginDenied("password_policy", 400);
        }
        if (expired || policy.count || user.getPwdLockedUntil() != null) {
            recordSuccess(user, expired ? replacement : null);
        }

        request.setUsername(user.getUsername());
        request.setUsernameCn(user.getUsernameCn());
        if (request instanceof SecurityUser securityUser) {
            securityUser.setUserId(user.getUserId());
        }
        return user;
    }

    /**
     * 邮箱验证码与密码互斥。显式标识只能缩小当前凭据允许的查找范围。
     *
     * @param policy 当前入口策略
     * @param extra 附加登录字段
     * @param password 请求密码，邮箱登录时应为空
     * @param byEmail 是否使用邮箱验证码
     * @return 查询账号时允许使用的标识
     * @throws LoginDenied 凭据组合无效或标识不受支持
     */
    private static List<String> loginFields(LoginPolicy policy, LoginAccount extra, String password, boolean byEmail) {
        if (byEmail) {
            requireCredentials(policy.emailCode && StrUtil.isBlank(password)
                    && StrUtil.isBlank(extra.getNewPassword()));
        } else {
            requireCredentials(StrUtil.isNotBlank(password) && password.length() <= 256);
        }
        var allowed = byEmail ? EMAIL_ONLY : policy.identifiers;
        String field = extra.getIdentifier();
        if (StrUtil.isBlank(field)) {
            return allowed;
        }
        requireCredentials(allowed.contains(field));
        return List.of(field);
    }

    /**
     * 登录失败时统一拒绝原因，避免暴露账号是否存在、已启用或属于某个租户。
     *
     * @param valid 当前登录条件是否满足
     * @throws LoginDenied 条件不满足时返回相同的凭据错误
     */
    private static void requireCredentials(boolean valid) {
        if (!valid) {
            throw new LoginDenied("invalid_credentials", 401);
        }
    }

    /**
     * 未改过密码时从建号时间起算。启用有效期但没有时间记录的账号须先改密。
     *
     * @param user 当前账号
     * @param maxDays 有效天数，零表示不限期
     * @param now 校验时的毫秒时间戳
     * @return 当前密码是否已过期
     */
    private static boolean passwordExpired(SecurityUser user, int maxDays, long now) {
        if (maxDays == 0) {
            return false;
        }
        Date changed = ObjectUtil.defaultIfNull(user.getPwdChangedAt(), user.getCreateTime());
        return changed == null || changed.getTime() + TimeUnit.DAYS.toMillis(maxDays) <= now;
    }

    /**
     * 到期后必须改用符合所有入口规则的新密码，邮箱验证码登录无法同时提交新密码。
     *
     * @param password 原密码
     * @param replacement 申请的新密码
     * @throws LoginDenied 未提交新密码、复用旧密码或不符合密码策略
     */
    private void validateReplacement(String password, String replacement) {
        if (StrUtil.isBlank(replacement)) {
            throw new LoginDenied("password_expired", 403);
        }
        if (replacement.equals(password)) {
            throw new LoginDenied("password_policy", 400);
        }
        try {
            LoginPolicy.validate(policies, replacement);
        } catch (EasyException invalid) {
            throw new LoginDenied("password_policy", 400);
        }
    }

    /**
     * 标识只由固定列白名单构造，所有值绑定参数。多个标识命中不同用户时拒绝猜测。
     *
     * @param fields 已确认允许的标识
     * @param value  登录输入
     * @return 唯一未删除账号，无匹配或有歧义时返回空
     */
    private SecurityUser resolve(List<String> fields, String value) {
        if (fields.isEmpty() || StrUtil.isBlank(value) || value.length() > MAX_IDENTIFIER_LENGTH) {
            return null;
        }
        /*
         * 删除标记约束整组标识。组内按 OR 匹配，所有输入值仍作为查询参数传入。
         */
        var where = WhereBuild.get().eq("is_deleted", 0).or(group -> {
            for (String field : fields) {
                switch (field) {
                    case "email" -> group.sql("lower(email) = ?", value.toLowerCase(Locale.ROOT));
                    case "idCard" -> group.sql("upper(id_card) = ?", value.toUpperCase(Locale.ROOT));
                    case "phone", "username" -> group.eq(field, value);
                    default -> throw new LoginDenied("invalid_credentials", 401);
                }
            }
        });
        var users = orm.query(where, SecurityUser.class);
        return users.size() == 1 ? users.get(0) : null;
    }

    /**
     * 在发送邮件和修改密码前判断租户可用性，正式签发会话时服务层还会重新确认。
     *
     * @param user     已找到的账号
     * @param tenantId 申请的租户，允许为空
     * @return 是否具有唯一且有效的租户身份
     */
    private boolean hasTenantAccess(SecurityUser user, Long tenantId) {
        if (rbac == null) {
            return true;
        }
        try {
            rbac.resolveTenant(user.getUserId(), tenantId);
            return true;
        } catch (EasyException inactive) {
            return false;
        }
    }

    /**
     * 使用应用的密码算法和固定时间比较验证摘要。
     *
     * @param user     用户池记录
     * @param password 本次提交的密码
     * @return 摘要是否一致
     */
    private boolean matchesPassword(SecurityUser user, String password) {
        return StrUtil.isNotBlank(user.getPassword()) && SecureUtil.constantTimeEquals(
                passwords.encrypt(password, user).getBytes(StandardCharsets.UTF_8),
                user.getPassword().getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 在独立写事务内串行化同一账号的成功、失败与改密操作。
     * 先写后读，避免可重复读级别下复用旧快照。计算摘要期间出现账号变更时拒绝本次请求。
     *
     * @param account 校验前的快照
     * @return 已取得行锁的最新账号
     * @throws LoginDenied 账号状态或密码已变化，或已被其他请求锁定
     */
    private SecurityUser lockCurrentUser(SecurityUser account) {
        orm.update(new UpdateBuild().setSql(true, "pwd_error_count = pwd_error_count")
                .eq("user_id", account.getUserId()), SecurityUser.class);
        var current = orm.queryByPrimaryKey(account.getUserId(), SecurityUser.class);
        requireCredentials(RbacIdentity.enabled(current)
                && Objects.equals(current.getPassword(), account.getPassword())
                && Objects.equals(current.getEmail(), account.getEmail())
                && Objects.equals(current.getPhone(), account.getPhone())
                && Objects.equals(current.getIdCard(), account.getIdCard()));
        if (locked(current, SystemClock.now())) {
            throw new LoginDenied("too_many_attempts", 429);
        }
        return current;
    }

    /**
     * 使用改密时间撤销数据库外部的旧会话，未记录改密时间的历史账号按原规则验证。
     *
     * @param account 重新加载的用户
     * @param session 既有会话，允许为空
     * @return 是否仍属于当前密码版本
     */
    public static boolean sessionCurrent(ISecurityEasy4jUser account, ISecurityEasy4jSession session) {
        if (session == null || !(account instanceof SecurityUser user) || user.getPwdChangedAt() == null) {
            return true;
        }
        return session instanceof SecuritySession stored
                && stored.getCreateTime() != null
                && !stored.getCreateTime().before(user.getPwdChangedAt());
    }

    /**
     * 校验全局账号共享的临时锁。
     *
     * @param user 用户记录
     * @param now  当前毫秒时间戳
     * @return 尚未到解锁时间时为真
     */
    private static boolean locked(SecurityUser user, long now) {
        Date until = user.getPwdLockedUntil();
        return until != null && until.getTime() > now;
    }

    /**
     * 连续计数在上次锁定到期后重新开始，累计计数只增不减。认证异常在提交后抛出。
     *
     * @param account 已核对的账号
     * @param policy  当前入口锁定规则
     */
    private void recordFailure(SecurityUser account, LoginPolicy policy) {
        tx.executeWithoutResult(status -> {
            var user = lockCurrentUser(account);
            int errors = user.getPwdLockedUntil() == null
                    ? ObjectUtil.defaultIfNull(user.getPwdErrorCount(), 0) + 1 : 1;
            boolean lock = policy.maxFailures > 0 && errors >= policy.maxFailures;
            Date until = lock ? new Date(SystemClock.now() + TimeUnit.SECONDS.toMillis(policy.lockSeconds)) : null;
            orm.update(new UpdateBuild()
                    .set(true, "pwd_error_count", errors)
                    .setSql(true, "pwd_failure_total = coalesce(pwd_failure_total, 0) + 1")
                    .set(true, "pwd_locked_until", until)
                    .eq("user_id", user.getUserId()), SecurityUser.class);
        });
    }

    /**
     * 登录成功清除连续错误。到期更换后使用新盐并在同一事务撤销旧数据库会话。
     *
     * @param account  已核对的账号
     * @param password 可选新密码
     */
    private void recordSuccess(SecurityUser account, String password) {
        tx.executeWithoutResult(status -> {
            var user = lockCurrentUser(account);
            boolean change = password != null;
            if (change) {
                user.setPwdSalt(PwdEncryptionService.newSalt());
                user.setPassword(passwords.encrypt(password, user));
                user.setPwdChangedAt(new Date());
            }
            orm.update(new UpdateBuild()
                    .set(true, "pwd_error_count", 0)
                    .set(true, "pwd_locked_until", null)
                    .set(true, "last_login_time", new Date())
                    .set(change, "pwd_changed_at", user.getPwdChangedAt())
                    .set(change, "password", user.getPassword())
                    .set(change, "pwd_salt", user.getPwdSalt())
                    .eq("user_id", user.getUserId()), SecurityUser.class);
            if (change && databaseSessions) {
                orm.delete(WhereBuild.get().eq("user_id", user.getUserId()), SecuritySession.class);
            }
            account.setPwdChangedAt(user.getPwdChangedAt());
            account.setPassword(user.getPassword());
            account.setPwdSalt(user.getPwdSalt());
        });
    }
}
