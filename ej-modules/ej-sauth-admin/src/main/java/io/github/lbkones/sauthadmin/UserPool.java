package io.github.lbkones.sauthadmin;

import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.dbaccess.domain.PageRes;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.conditions.UpdateBuild;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import io.github.lbkones.sauth.domain.SecuritySession;
import io.github.lbkones.sauth.domain.SecurityUser;
import io.github.lbkones.sauth.encryption.IPwdEncryptionService;
import io.github.lbkones.sauth.encryption.PwdEncryptionService;
import io.github.lbkones.sauth.login.LoginPolicy;
import io.github.lbkones.sauth.rbac.RbacTables.Audit;
import io.github.lbkones.sauth.rbac.RbacTables.Member;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.time.SystemClock;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 为控制台管理员维护全局账号。用户池不创建成员、改变租户授权或依赖当前选中的租户。
 * 实例无请求状态。账号写入、数据库会话撤销与全局审计共用一次主库事务。
 */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class UserPool {
    /*
     * 业务租户编号必须为正。保留零作为用户池的独立审计范围，避免将跨租户活动归入某个租户。
     */
    private static final long GLOBAL = 0L;
    private final IDBAccess orm;
    private final TransactionTemplate transactions;
    private final IPwdEncryptionService passwords;
    private final boolean databaseSessions;

    /**
     * 服务端分页条件。关键词匹配账号、姓名、电话或邮箱，启停状态仅针对全局账号。
     */
    @Getter
    @Setter
    public static class Query {
        private String keyword;
        private Boolean enabled;
        private Integer pageNo;
        private Integer pageSize;
    }

    /**
     * 仅接收可编辑的账号资料。联系方式等字段省略时保留，传空串清除。
     * 不生成包含明文密码或身份资料的字符串表示。
     */
    @Getter
    @Setter
    public static class Change {
        private String action;
        private Long userId;
        private String username;
        private String displayName;
        private String password;
        private String email;
        private String phone;
        private String idCard;
        private String mapCode;
    }

    /**
     * 审计筛选。省略账号编号时查询整个用户池。
     *
     * @param userId 可选的全局账号编号
     */
    public record History(Long userId) {
    }

    /**
     * 用户池列表的只读投影。登录别名一律脱敏，不返回口令、随机盐和内部会话。
     *
     * @param userId 账号编号的十进制文本
     * @param username 固定登录名
     * @param displayName 显示姓名
     * @param email 脱敏邮箱
     * @param phone 脱敏电话
     * @param idCard 脱敏证件号
     * @param mapCode 脱敏外部映射码
     * @param enabled 账号自身是否启用
     * @param locked 是否被锁定或仍在密码锁定期
     * @param pwdErrorCount 当前连续密码错误次数
     * @param pwdFailureTotal 累计密码错误次数
     * @param pwdChangedAt 上次改密时间，毫秒，可为空
     * @param pwdLockedUntil 临时锁定截止时间，毫秒，可为空
     * @param createTime 创建时间，毫秒，可为空
     * @param lastLoginTime 上次登录时间，毫秒，可为空
     * @param tenantIds 所属租户编号，含已停用的成员关系
     */
    public record User(String userId, String username, String displayName, String email, String phone,
                       String idCard, String mapCode, boolean enabled, boolean locked, Integer pwdErrorCount,
                       Long pwdFailureTotal, Long pwdChangedAt, Long pwdLockedUntil, Long createTime,
                       Long lastLoginTime, List<String> tenantIds) {
    }

    /**
     * 分页读取未删除账号，使用本页账号编号批量获取其租户归属。空搜索结果不再访问成员表。
     *
     * @param query 页码从 1 开始，每页默认 20 条，上限 100 条
     * @return 只含用户池投影的分页结果
     * @throws EasyException 页码、页大小或关键词不合法
     */
    public PageRes list(Query query) {
        CheckUtils.notNull(query, "query");
        int page = query.pageNo == null ? 1 : query.pageNo;
        int size = query.pageSize == null ? 20 : query.pageSize;
        CheckUtils.checkTrue(page < 1 || page > 1_000_000 || size < 1 || size > 100, "分页参数不合法");
        var where = WhereBuild.get().eq("is_deleted", 0).eq(query.enabled != null, "is_enabled", query.enabled)
                .select("user_id", "username", "username_cn", "email", "phone", "id_card", "map_code",
                        "is_enabled", "account_non_locked", "pwd_error_count", "pwd_failure_total",
                        "pwd_changed_at", "pwd_locked_until", "create_time", "last_login_time");
        if (StrUtil.isNotBlank(query.keyword)) {
            CheckUtils.checkTrue(query.keyword.length() > 128, "关键词不能超过 128 个字符");
            String term = "%" + query.keyword.trim().toLowerCase(Locale.ROOT) + "%";
            where.sql("(lower(username) LIKE ? OR lower(username_cn) LIKE ? OR phone LIKE ? OR lower(email) LIKE ?)",
                    term, term, term, term);
        }
        PageRes result = orm.queryPage(where.desc("user_id"), new Page<>(page, size), SecurityUser.class);
        var accounts = result.getRecords(SecurityUser.class);
        if (accounts.isEmpty()) return result;
        /*
         * 先按用户分页，再批量装配成员关系，避免按关联行分页导致同一账号出现在多页。
         */
        var ids = accounts.stream().map(SecurityUser::getUserId).toList();
        var tenants = orm.query(WhereBuild.get().in("user_id", ids).asc("tenant_id")
                        .select("tenant_id", "user_id"), Member.class).stream()
                .collect(Collectors.groupingBy(Member::getUserId,
                        Collectors.mapping(member -> member.getTenantId().toString(), Collectors.toList())));
        long now = SystemClock.now();
        return result.setRecords(accounts.stream().map(account -> {
            Long until = millis(account.getPwdLockedUntil());
            return new User(account.getUserId().toString(), account.getUsername(), account.getUsernameCn(),
                    mask(account.getEmail()), mask(account.getPhone()), mask(account.getIdCard()), mask(account.getMapCode()),
                    account.isEnabled(), !account.isAccountNonLocked() || until != null && until > now,
                    account.getPwdErrorCount(), account.getPwdFailureTotal(), millis(account.getPwdChangedAt()),
                    until, millis(account.getCreateTime()), millis(account.getLastLoginTime()),
                    tenants.getOrDefault(account.getUserId(), List.of()));
        }).toList());
    }

    /**
     * 统一账号时间的前端格式，避免依赖应用自定义的日期序列化规则。
     *
     * @param date 可为空的数据库时间
     * @return Unix 毫秒时间戳，记录缺失时返回空
     */
    private static Long millis(Date date) {
        return date == null ? null : date.getTime();
    }

    /**
     * 邮箱保留首字母及域名首字母。其他较长标识保留末四位，短标识全部隐藏，禁止把掩码回写。
     *
     * @param value 未脱敏标识，可为空
     * @return 已遮盖的标识，未设置时为空
     */
    private static String mask(String value) {
        if (StrUtil.isBlank(value)) return null;
        int at = value.indexOf('@');
        if (at > 0 && at + 1 < value.length()) {
            return value.charAt(0) + "••••@" + value.charAt(at + 1) + "••••";
        }
        return value.length() < 8 ? "••••" : "••••" + value.substring(value.length() - 4);
    }

    /**
     * 按全局审计范围查询已提交的用户池变更，不访问租户内的操作记录。
     *
     * @param filter 可按一个全局账号编号筛选
     * @return 时间倒序的最近 100 条审计记录
     * @throws EasyException 查询条件为空或编号不合法
     */
    public List<Audit> history(History filter) {
        CheckUtils.notNull(filter, "history");
        CheckUtils.checkTrue(filter.userId != null && filter.userId < 1, "账号编号无效");
        var where = WhereBuild.get().eq("tenant_id", GLOBAL).desc("created_at", "event_id");
        if (filter.userId != null) where.eq("target_name", filter.userId.toString());
        return orm.queryPage(where, new Page<>(1, 100), Audit.class).getRecords(Audit.class);
    }

    /**
     * 执行跨租户账号管理。账号名创建后不可修改，删除仅允许没有成员关系的账号。
     *
     * @param input 独立的用户池变更命令
     * @param operator 由控制台认证确定的管理员
     * @return 操作提示及账号编号
     * @throws EasyException 命令不支持、账号状态或资料无效
     */
    public Map<String, String> change(Change input, String operator) {
        CheckUtils.notNull(input, "change");
        CheckUtils.notNull(input.action, "action");
        boolean create = "create".equals(input.action);
        boolean edit = "edit".equals(input.action);
        boolean profile = input.displayName != null || input.email != null || input.phone != null
                || input.idCard != null || input.mapCode != null;
        /*
         * 重置口令与编辑资料属于两次独立确认。拒绝混用，避免客户端把未执行的修改当成已成功。
         */
        CheckUtils.checkTrue(!create && input.password != null && !"resetPassword".equals(input.action),
                "请使用重置密码操作");
        CheckUtils.checkTrue(!create && profile != edit, "编辑账号时请只提交需要修改的资料");
        return transactions.execute(status -> {
            Long id;
            if (create) {
                CheckUtils.checkTrue(input.userId != null, "不能指定新账号编号");
                id = create(input).getUserId();
            } else {
                id = input.userId;
                CheckUtils.checkTrue(id == null || id < 1 || input.username != null, "请指定有效账号编号，登录名不可更改");
                /*
                 * 先锁定账号再检查关联，加入租户也获取同一行锁。已删除账号不能恢复或重复变更。
                 */
                int locked = orm.update(new UpdateBuild().setSql(true, "is_deleted = is_deleted")
                        .eq("user_id", id).eq("is_deleted", 0), SecurityUser.class);
                CheckUtils.checkTrue(locked != 1, "账号不存在或已删除");
                var user = orm.queryByPrimaryKey(id, SecurityUser.class);
                update(user, input);
            }
            /*
             * 禁止把登录别名、联系方式、密码等写入审计。账号被删除后仍保留编号追溯记录。
             */
            var log = new Audit();
            log.setEventId(UUID.randomUUID().toString());
            log.setTenantId(GLOBAL);
            log.setOperatorName(operator);
            log.setActionName(input.action);
            log.setTargetName(id.toString());
            log.setCreatedAt(SystemClock.now());
            orm.save(log, Audit.class);
            return Map.of("message", "操作成功", "userId", id.toString());
        });
    }

    /**
     * 仅新增全局账号，不分配租户或任何权限。由用户池及新增租户成员共用。
     *
     * @param input 基本资料与初始口令
     * @return 保存后重新读取的账号，以获取数据库分配的主键
     * @throws EasyException 账号、姓名、登录别名或密码不合法
     */
    SecurityUser create(Change input) {
        CheckUtils.checkTrue(StrUtil.isBlank(input.username) || !input.username.matches("[a-zA-Z0-9_.@-]{1,100}"),
                "请检查登录账号");
        CheckUtils.checkTrue(StrUtil.isBlank(input.displayName), "请填写用户姓名");
        var user = SecurityUser.of(null, input.username, input.displayName);
        user.setCreateTime(new Date());
        profile(user, input);
        encode(user, input.password);
        orm.save(user, SecurityUser.class);
        return orm.queryOne(WhereBuild.get().eq("username", input.username), SecurityUser.class);
    }

    /**
     * 更新获准修改的字段。停用账号保留成员及其授权，删除前必须从全部租户移出。
     *
     * @param user 已持有写锁且未删除的账号
     * @param input 校验过账号编号的变更指令
     * @throws EasyException 账号仍被引用、资料不合法或不支持当前指令
     */
    private void update(SecurityUser user, Change input) {
        Long id = user.getUserId();
        if ("resetPassword".equals(input.action)) {
            resetPassword(user, input.password);
            return;
        }
        var update = new UpdateBuild().set(true, "last_update_time", new Date()).eq("user_id", id);
        switch (input.action) {
            case "edit" -> {
                profile(user, input);
                update.set(input.displayName != null, "username_cn", user.getUsernameCn())
                        .set(input.email != null, "email", user.getEmail())
                        .set(input.phone != null, "phone", user.getPhone())
                        .set(input.idCard != null, "id_card", user.getIdCard())
                        .set(input.mapCode != null, "map_code", user.getMapCode());
            }
            case "enable", "disable" -> update.set(true, "is_enabled", "enable".equals(input.action));
            case "unlock" -> update.set(true, "account_non_locked", true)
                    .set(true, "pwd_error_count", 0).set(true, "pwd_locked_until", null);
            case "delete" -> {
                CheckUtils.checkTrue(orm.exists(WhereBuild.get().eq("user_id", id), Member.class),
                        "请先从全部租户移出该账号");
                update.set(true, "is_enabled", false).set(true, "is_deleted", 1);
            }
            default -> throw new EasyException("用户池操作无效");
        }
        orm.update(update, SecurityUser.class);
        if (databaseSessions && !"unlock".equals(input.action) && !"enable".equals(input.action)) {
            orm.delete(WhereBuild.get().eq("user_id", id), SecuritySession.class);
        }
    }

    /**
     * 校验全局资料及登录别名。省略字段不改原值，空字符串显式清除可选标识。
     * 多种登录方式共用同一账号目录，提交时先排除与其他账号已有标识的歧义。
     *
     * @param user 新建或已锁定的目标账号
     * @param input 用户池表单，脱敏占位文本不可写入
     * @throws EasyException 姓名或登录标识非法、已被占用
     */
    private void profile(SecurityUser user, Change input) {
        if (input.displayName != null) {
            CheckUtils.checkTrue(StrUtil.isBlank(input.displayName) || input.displayName.length() > 100, "请检查姓名");
            user.setUsernameCn(input.displayName.trim());
        }
        if (input.email != null) {
            String email = identifier(input.email, 254);
            CheckUtils.checkTrue(email != null && !email.matches("[^@\\s,;<>]+@[^@\\s,;<>]+\\.[^@\\s,;<>]+"), "请检查邮箱地址");
            user.setEmail(email == null ? null : email.toLowerCase(Locale.ROOT));
        }
        if (input.phone != null) user.setPhone(identifier(input.phone, 32));
        if (input.idCard != null) {
            String card = identifier(input.idCard, 32);
            user.setIdCard(card == null ? null : card.toUpperCase(Locale.ROOT));
        }
        if (input.mapCode != null) user.setMapCode(identifier(input.mapCode, 128));
        var aliases = Stream.of(input.username, input.email, input.phone, input.idCard, input.mapCode)
                .filter(StrUtil::isNotBlank).map(s -> s.trim().toLowerCase(Locale.ROOT)).distinct().toList();
        if (aliases.isEmpty()) return;
        /*
         * 最多五个标识，使用绑定参数一次检查本次变更，避免逐字段查询账号表。
         * 这里提供管理端提前提示。认证时仍按唯一匹配检查并发写入或外部导入形成的歧义。
         */
        String match = "? IN (lower(username),lower(email),lower(phone),lower(id_card),lower(map_code))";
        String condition = String.join(" OR ", Collections.nCopies(aliases.size(), match));
        var where = WhereBuild.get().eq("is_deleted", 0)
                .ne(user.getUserId() != null, "user_id", user.getUserId())
                .sql("(" + condition + ")", aliases.toArray());
        CheckUtils.checkTrue(orm.exists(where, SecurityUser.class), "登录标识已被其他账号使用");
    }

    /**
     * 限制登录别名长度，拒绝敏感字段的掩码、空白和控制字符。
     *
     * @param value 本次提供的别名
     * @param max 字符上限
     * @return 去掉两端空白的别名，空串转换为空值
     * @throws EasyException 登录标识不合规
     */
    private static String identifier(String value, int max) {
        String text = value.trim();
        if (text.isEmpty()) return null;
        CheckUtils.checkTrue(text.length() > max || text.contains("••••")
                || text.chars().anyMatch(c -> Character.isWhitespace(c) || Character.isISOControl(c)), "请检查登录标识");
        return text;
    }

    /**
     * 重置账号口令，清除临时锁定和连续错误，保留累计错误统计与独立的账号状态。
     *
     * @param user 全局账号
     * @param password 新口令，仅在本次处理期间使用
     * @throws EasyException 口令不符合已启用的策略
     */
    void resetPassword(SecurityUser user, String password) {
        encode(user, password);
        Long id = user.getUserId();
        orm.update(new UpdateBuild().set(true, "password", user.getPassword())
                .set(true, "pwd_salt", user.getPwdSalt()).set(true, "pwd_changed_at", user.getPwdChangedAt())
                .set(true, "last_update_time", user.getPwdChangedAt()).set(true, "credentials_non_expired", true)
                .set(true, "pwd_locked_until", null).set(true, "pwd_error_count", 0).eq("user_id", id), SecurityUser.class);
        if (databaseSessions) orm.delete(WhereBuild.get().eq("user_id", id), SecuritySession.class);
    }

    /**
     * 共用登录服务的密码规则，每次设置口令都产生独立随机盐和修改时间。
     *
     * @param user 接收摘要的账号
     * @param password 未加密的口令
     * @throws EasyException 口令不符合策略
     */
    private void encode(SecurityUser user, String password) {
        LoginPolicy.validatePassword(password);
        user.setPwdSalt(PwdEncryptionService.newSalt());
        user.setPassword(passwords.encrypt(password, user));
        user.setPwdChangedAt(new Date());
    }
}
