package io.github.lbkones.sauth.login;

import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import io.github.lbkones.pure.crypto.DigestUtil;
import io.github.lbkones.pure.crypto.HMac;
import io.github.lbkones.pure.crypto.SecureUtil;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.time.SystemClock;
import io.github.lbkones.sauth.domain.SecurityUser;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 为普通登录和统一登录签发、消费一次性凭据。主库条件删除保证跨实例只消费一次。
 * 同一应用内的请求共享签名器和按分钟重置的限流计数，清理过期记录由写入触发，无需后台线程。
 */
final class LoginProofs {
    private static final long MINUTE_MILLIS = 60_000L;
    private static final int MAX_SOURCES = 20_000;
    private static final String PICTURE_PREFIX = "picture:";

    private final IDBAccess orm;
    private final TransactionTemplate tx;
    private final LoginMailSender mail;
    private final HMac signer;
    private final AtomicLong nextCleanup = new AtomicLong();
    private final Map<String, Integer> requests = new HashMap<>();
    private long windowMinute;

    /**
     * 使用服务端密钥派生独立用途的挑战签名密钥。
     *
     * @param orm 主库事务访问器
     * @param tx 独立提交签发和消费操作的事务模板
     * @param mail 邮件投递器，未启用邮箱口令时可为空
     * @param secret 同一集群共享的认证密钥
     */
    LoginProofs(IDBAccess orm, TransactionTemplate tx, LoginMailSender mail, String secret) {
        this.orm = orm;
        this.tx = tx;
        this.mail = mail;
        this.signer = SecureUtil.hmacSha256(DigestUtil.sha256().digest("login-proof:" + secret));
    }

    /**
     * 签发一次性图片挑战。只返回随机编号和 PNG，不返回答案或滑块位置。
     *
     * @param policy 当前入口设置
     * @param portal 是否为统一登录
     * @param ip 直连来源地址
     * @return 挑战数据，未启用图片和滑块时为空
     * @throws LoginDenied 超出签发限制
     */
    Map<String, Object> challenge(LoginPolicy policy, boolean portal, String ip) {
        if (!policy.captcha && !policy.slider) {
            return Map.of();
        }
        limit(PICTURE_PREFIX + ip, 60);
        byte[] randomId = new byte[32];
        LoginImages.RANDOM.nextBytes(randomId);
        String id = Base64.getUrlEncoder().withoutPadding().encodeToString(randomId);
        var proof = newProof(PICTURE_PREFIX + portal + SP.COLON + id, policy.challengeSeconds);
        var images = new LinkedHashMap<String, Object>();
        images.put("challengeId", id);
        /*
         * 仅启用滑块时也要为记录签名，消费时按同一组字段核对版本。
         */
        String answer = policy.captcha ? LoginImages.captcha() : "";
        proof.setAnswerHash(sign(proof, answer));
        if (policy.captcha) {
            images.put("captchaImage", LoginImages.draw(answer, null));
        }
        if (policy.slider) {
            int target = LoginImages.RANDOM.nextInt(12, 89);
            proof.setSliderTarget(target);
            images.put("sliderImage", LoginImages.draw(null, target));
        }
        tx.executeWithoutResult(status -> save(proof));
        return images;
    }

    /**
     * 所有已开启的挑战都必须通过。即使答案错误也消费整组挑战。
     *
     * @param policy 当前入口策略
     * @param input 本次登录附加项，可为空。启用挑战时缺少输入会被拒绝
     * @throws LoginDenied 挑战缺失、错误、已消费或已过期
     */
    void verify(LoginPolicy policy, LoginAccount input) {
        if (!policy.captcha && !policy.slider) {
            return;
        }
        String id = input == null ? SP.EMPTY : StrUtil.nullToEmpty(input.getChallengeId());
        if (!id.matches("[\\w-]{43}")) {
            throw new LoginDenied("invalid_challenge", 400);
        }
        /*
         * 先消费整组挑战，再按入口策略依次核对答案，任一项失败都不能重试同一编号。
         */
        var proof = consume(PICTURE_PREFIX + input.isPortal() + SP.COLON + id);
        if (proof == null
                || (policy.captcha && !matchesCaptcha(proof, input.getImageCode()))
                || (policy.slider && !matchesSlider(proof.getSliderTarget(), input.getSlider()))) {
            throw new LoginDenied("invalid_challenge", 400);
        }
    }

    /**
     * 先校验原始长度，再统一转成大写核对图片答案。
     *
     * @param proof 已消费的挑战
     * @param answer 用户提交的图片答案，可为空
     * @return 答案为五位且签名匹配时为真
     */
    private boolean matchesCaptcha(LoginProof proof, String answer) {
        return StrUtil.length(answer) == 5 && matches(proof, answer.toUpperCase(Locale.ROOT));
    }

    /**
     * 仅对一至三位十进制数字计算滑块位置偏差。
     *
     * @param target 已保存的目标百分比，未记录时为空
     * @param position 用户提交的百分比，可为空
     * @return 目标存在且偏差不超过三个百分点时为真
     */
    private static boolean matchesSlider(Integer target, String position) {
        return target != null && StrUtil.nullToEmpty(position).matches("[0-9]{1,3}")
                && Math.abs(Integer.parseInt(position) - target) <= 3;
    }

    /**
     * 每个地址全入口共享重发限制。不存在的账号同样写入频控记录并返回统一结果。
     *
     * @param policy 邮件有效期和重发间隔
     * @param input 已通过图形校验的请求
     * @param user 已验证可登录的账号，未知或不可用时为空
     * @throws LoginDenied 超出频率或邮件投递失败
     */
    void send(LoginPolicy policy, LoginAccount input, SecurityUser user) {
        limit("mail:" + input.getIp(), 10);
        String address = input.getUsername().toLowerCase(Locale.ROOT);
        var cooldown = newProof("resend:" + address, policy.resend);
        String code = String.format(Locale.ROOT, "%06d", LoginImages.RANDOM.nextInt(1_000_000));
        if (user == null) {
            reserveEmail(cooldown, null);
            return;
        }
        var proof = newProof(mailKey(input, user), policy.emailSeconds);
        proof.setAnswerHash(sign(proof, code));
        reserveEmail(cooldown, proof);
        /*
         * 签发事务提交后再投递。失败仅撤销本次口令，保留重发间隔及其他实例后来签发的口令。
         */
        try {
            mail.send(user.getEmail(), code, policy.emailSeconds, policy.mailFrom);
        } catch (RuntimeException failed) {
            tx.executeWithoutResult(status -> remove(proof));
            throw new LoginDenied("email_unavailable", 503);
        }
    }

    /**
     * 在同一事务内登记邮箱重发间隔，并用本次口令替换旧口令。
     *
     * @param cooldown 所有登录入口共享的邮箱重发记录
     * @param proof 本次口令，账号不可用时为空且仅登记重发间隔
     * @throws LoginDenied 邮箱仍在重发间隔内，或其他实例已抢先登记
     */
    private void reserveEmail(LoginProof cooldown, LoginProof proof) {
        String key = cooldown.getProofKey();
        try {
            tx.executeWithoutResult(status -> {
                var expired = WhereBuild.get().eq("proof_key", key).lte("expires_at", SystemClock.now());
                orm.delete(expired, LoginProof.class);
                checkCooldown(key);
                save(cooldown);
                if (proof != null) {
                    orm.delete(WhereBuild.get().eq("proof_key", proof.getProofKey()), LoginProof.class);
                    save(proof);
                }
            });
        } catch (RuntimeException conflict) {
            /*
             * 并发登记可能在插入时才触发主键冲突。回滚后复查，其他数据库错误保留原异常。
             */
            checkCooldown(key);
            throw conflict;
        }
    }

    /**
     * 删除过期记录后或并发写入回滚后，按邮箱摘要检查重发限制。
     *
     * @param key 重发记录的主键
     * @throws LoginDenied 存在尚未清除的重发记录
     */
    private void checkCooldown(String key) {
        if (orm.queryByPrimaryKey(key, LoginProof.class) != null) {
            throw new LoginDenied("too_many_attempts", 429);
        }
    }

    /**
     * 原子消费邮箱口令，错误输入也使原口令失效。
     *
     * @param input 已确认携带非空口令的邮箱登录请求
     * @param user 当前有效账号
     * @return 是否成功消费且口令一致
     */
    boolean email(LoginAccount input, SecurityUser user) {
        LoginProof proof = consume(mailKey(input, user));
        String code = input.getEmailCode();
        return proof != null && code.matches("[0-9]{6}") && matches(proof, code);
    }

    /**
     * 邮箱凭据绑定入口、租户、账号、邮箱及当前密码版本，改密后旧口令失效。
     *
     * @param input 当前请求
     * @param user 用户池记录
     * @return 摘要计算前的内部标识
     */
    private static String mailKey(LoginAccount input, SecurityUser user) {
        return "email:" + input.isPortal() + SP.COLON + input.getTenantId() + SP.COLON + user.getUserId()
                + SP.COLON + user.getPwdSalt() + SP.COLON + user.getEmail();
    }

    /**
     * 在独立事务内消费凭据，避免外层登录失败回滚已消费的挑战。
     *
     * @param name 带用途前缀的凭据标识
     * @return 唯一成功者取得的记录，过期或已使用返回空
     */
    private LoginProof consume(String name) {
        return tx.execute(status -> {
            var proof = orm.queryByPrimaryKey(DigestUtil.sha256Hex(name), LoginProof.class);
            if (proof == null || proof.getExpiresAt() <= SystemClock.now()) {
                return null;
            }
            return remove(proof) == 1 ? proof : null;
        });
    }

    /**
     * 只删除本次读到的版本，不误删重发后的验证码。
     *
     * @param proof 已读取的凭据
     * @return 实际删除行数
     */
    private int remove(LoginProof proof) {
        var version = WhereBuild.get()
                .eq("proof_key", proof.getProofKey())
                .eq("answer_hash", proof.getAnswerHash())
                .eq("expires_at", proof.getExpiresAt());
        return orm.delete(version, LoginProof.class);
    }

    /**
     * 对业务标识取摘要并按有效期计算到期时间。
     *
     * @param name 逻辑键
     * @param seconds 有效秒数
     * @return 未保存的记录
     */
    private static LoginProof newProof(String name, int seconds) {
        var proof = new LoginProof();
        proof.setProofKey(DigestUtil.sha256Hex(name));
        proof.setExpiresAt(SystemClock.now() + seconds * 1000L);
        return proof;
    }

    /**
     * 写入临时表，当前节点至多每分钟清理一次过期记录。
     *
     * @param proof 新记录
     * @throws EasyException 主库未返回已保存的记录
     */
    private void save(LoginProof proof) {
        long now = SystemClock.now();
        long next = nextCleanup.get();
        if (now >= next && nextCleanup.compareAndSet(next, now + MINUTE_MILLIS)) {
            orm.delete(WhereBuild.get().lt("expires_at", now), LoginProof.class);
        }
        CheckUtils.checkTrue(orm.save(proof, LoginProof.class) == null, "登录验证保存失败");
    }

    /**
     * 在绘图或投递前限制单个来源请求数，限制内存中的键数量。
     *
     * @param source 含用途的直连地址
     * @param maximum 每分钟上限
     * @throws LoginDenied 超限
     */
    private synchronized void limit(String source, int maximum) {
        long minute = SystemClock.now() / MINUTE_MILLIS;
        if (windowMinute != minute) {
            requests.clear();
            windowMinute = minute;
        }
        if (requests.size() >= MAX_SOURCES || requests.merge(source, 1, Integer::sum) > maximum) {
            throw new LoginDenied("too_many_attempts", 429);
        }
    }

    /**
     * 使用固定长度摘要比对用户输入。
     *
     * @param proof 本次消费的凭据
     * @param value 待核验答案
     * @return 答案是否匹配
     */
    private boolean matches(LoginProof proof, String value) {
        return signer.verify(proof.getAnswerHash().getBytes(StandardCharsets.US_ASCII),
                sign(proof, value).getBytes(StandardCharsets.US_ASCII));
    }

    /**
     * 由应用独立的 HMAC 签名器在线程间安全复用密钥。
     *
     * @param proof 已分配主键的凭据
     * @param value 本次答案
     * @return 密钥保护的答案摘要
     */
    private String sign(LoginProof proof, String value) {
        return signer.digestHex(proof.getProofKey() + SP.COLON + value);
    }
}
