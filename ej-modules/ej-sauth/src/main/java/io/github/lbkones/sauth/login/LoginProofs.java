package io.github.lbkones.sauth.login;

import io.github.lbkones.pure.crypto.HMac;
import io.github.lbkones.pure.crypto.HmacAlgorithm;

import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import io.github.lbkones.sauth.domain.SecurityUser;
import io.github.lbkones.pure.crypto.DigestUtil;
import io.github.lbkones.pure.time.SystemClock;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 通过主库条件删除实现跨实例的一次性校验。每个应用保留有上限的单分钟请求计数，不启动线程。
 * 邮件在签发事务提交后投递，失败只清除本次凭据，保留防刷间隔。
 */
final class LoginProofs {
    private final IDBAccess orm;
    private final TransactionTemplate tx;
    private final LoginMailSender mail;
    private final HMac signer;
    private final Map<String, Integer> limits = new HashMap<>();
    private long window;
    private final AtomicLong cleanup = new AtomicLong();

    /**
     * 使用服务端密钥派生独立用途的挑战签名密钥。
     *
     * @param orm 主库事务访问器
     * @param tx 独立提交模板
     * @param mail 可为空的投递器
     * @param secret 同一集群共享的认证密钥
     */
    LoginProofs(IDBAccess orm, TransactionTemplate tx, LoginMailSender mail, String secret) {
        this.orm = orm;
        this.tx = tx;
        this.mail = mail;
        signer = new HMac(HmacAlgorithm.HmacSHA256, DigestUtil.sha256().digest("login-proof:" + secret));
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
        if (!policy.captcha && !policy.slider) return Map.of();
        limit("picture:" + ip, 60);
        byte[] bytes = new byte[32];
        LoginImages.RANDOM.nextBytes(bytes);
        String id = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        var row = record("picture:" + portal + ":" + id, policy.challengeSeconds);
        var images = new LinkedHashMap<String, Object>();
        images.put("challengeId", id);
        String answer = policy.captcha ? LoginImages.captcha() : "";
        row.setAnswerHash(hash(row.getProofKey(), answer));
        if (policy.captcha) images.put("captchaImage", LoginImages.draw(answer, null));
        if (policy.slider) {
            row.setSliderTarget(LoginImages.RANDOM.nextInt(12, 89));
            images.put("sliderImage", LoginImages.draw(null, row.getSliderTarget()));
        }
        tx.executeWithoutResult(status -> save(row));
        return images;
    }

    /**
     * 所有已开启的挑战都必须通过。即使答案错误也消费整组挑战。
     *
     * @param policy 当前入口策略
     * @param input 请求及其入口，直接调用认证服务时可为空
     * @throws LoginDenied 挑战缺失、错误、已消费或已过期
     */
    void verify(LoginPolicy policy, LoginAccount input) {
        if (!policy.slider && !policy.captcha) return;
        if (input == null || input.getChallengeId() == null || !input.getChallengeId().matches("[\\w-]{43}")) {
            throw new LoginDenied("invalid_challenge", 400);
        }
        var row = consume("picture:" + input.isPortal() + ":" + input.getChallengeId());
        if (row == null || policy.captcha && (input.getImageCode() == null || input.getImageCode().length() != 5
                || !matches(row, input.getImageCode().toUpperCase(Locale.ROOT)))) {
            throw new LoginDenied("invalid_challenge", 400);
        }
        if (policy.slider) {
            String value = input.getSlider();
            if (row.getSliderTarget() == null || value == null || !value.matches("[0-9]{1,3}")
                    || Math.abs(Integer.parseInt(value) - row.getSliderTarget()) > 3) {
                throw new LoginDenied("invalid_challenge", 400);
            }
        }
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
        var cooldown = record("resend:" + address, policy.resend);
        String code = String.format(Locale.ROOT, "%06d", LoginImages.RANDOM.nextInt(1_000_000));
        var proof = user == null ? null : record(mailKey(input, user), policy.emailSeconds);
        if (proof != null) proof.setAnswerHash(hash(proof.getProofKey(), code));
        try {
            tx.executeWithoutResult(status -> {
                var id = cooldown.getProofKey();
                orm.delete(WhereBuild.get().eq("proof_key", id).lte("expires_at", SystemClock.now()), LoginProof.class);
                if (orm.queryByPrimaryKey(id, LoginProof.class) != null) throw new LoginDenied("too_many_attempts", 429);
                save(cooldown);
                if (proof != null) {
                    orm.delete(WhereBuild.get().eq("proof_key", proof.getProofKey()), LoginProof.class);
                    save(proof);
                }
            });
        } catch (RuntimeException conflict) {
            /*
             * 两个实例同时申请时，主键竞争的失败方不能再次投递。
             */
            if (orm.queryByPrimaryKey(cooldown.getProofKey(), LoginProof.class) != null) {
                throw new LoginDenied("too_many_attempts", 429);
            }
            throw conflict;
        }
        if (user == null) return;
        try {
            mail.send(user.getEmail(), code, policy.emailSeconds, policy.mailFrom);
        } catch (RuntimeException failed) {
            tx.executeWithoutResult(status -> remove(proof));
            throw new LoginDenied("email_unavailable", 503);
        }
    }

    /**
     * 原子消费邮箱口令，错误输入也使原口令失效。
     *
     * @param input 邮箱登录请求
     * @param user 当前有效账号
     * @return 是否成功消费且口令一致
     */
    boolean email(LoginAccount input, SecurityUser user) {
        LoginProof proof = consume(mailKey(input, user));
        return proof != null && input.getEmailCode().matches("[0-9]{6}") && matches(proof, input.getEmailCode());
    }

    /**
     * 邮箱凭据绑定入口、租户、账号、邮箱及当前密码版本，改密后旧口令失效。
     *
     * @param input 当前请求
     * @param user 用户池记录
     * @return 摘要计算前的内部标识
     */
    private String mailKey(LoginAccount input, SecurityUser user) {
        return "email:" + input.isPortal() + ":" + input.getTenantId() + ":" + user.getUserId()
                + ":" + user.getPwdSalt() + ":" + user.getEmail();
    }

    /**
     * 在独立事务内消费凭据，避免外层登录失败回滚已消费的挑战。
     *
     * @param name 带用途前缀的凭据标识
     * @return 唯一成功者取得的记录，过期或已使用返回空
     */
    private LoginProof consume(String name) {
        return tx.execute(status -> {
            var row = orm.queryByPrimaryKey(DigestUtil.sha256Hex(name), LoginProof.class);
            if (row == null || row.getExpiresAt() <= SystemClock.now() || remove(row) != 1) return null;
            return row;
        });
    }

    /**
     * 只删除本次读到的版本，不误删重发后的验证码。
     *
     * @param row 已读取的凭据
     * @return 实际删除行数
     */
    private int remove(LoginProof row) {
        return orm.delete(WhereBuild.get().eq("proof_key", row.getProofKey())
                .eq("answer_hash", row.getAnswerHash()).eq("expires_at", row.getExpiresAt()), LoginProof.class);
    }

    /**
     * 构建无明文标识的过期记录。
     *
     * @param name 逻辑键
     * @param seconds 有效秒数
     * @return 未保存的记录
     */
    private LoginProof record(String name, int seconds) {
        var row = new LoginProof();
        row.setProofKey(DigestUtil.sha256Hex(name));
        row.setExpiresAt(SystemClock.now() + seconds * 1000L);
        return row;
    }

    /**
     * 写入临时表，当前节点至多每分钟清理一次过期记录。
     *
     * @param proof 新记录
     */
    private void save(LoginProof proof) {
        long now = SystemClock.now();
        long next = cleanup.get();
        if (now >= next && cleanup.compareAndSet(next, now + 60_000L)) {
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
        long now = SystemClock.now() / 60_000L;
        if (window != now) {
            limits.clear();
            window = now;
        }
        if (limits.size() >= 20_000 || limits.merge(source, 1, Integer::sum) > maximum) {
            throw new LoginDenied("too_many_attempts", 429);
        }
    }

    /**
     * 使用固定长度摘要比对用户输入。
     *
     * @param row 本次消费的凭据
     * @param value 待核验答案
     * @return 答案是否匹配
     */
    private boolean matches(LoginProof row, String value) {
        return signer.verify(row.getAnswerHash().getBytes(StandardCharsets.US_ASCII),
                hash(row.getProofKey(), value).getBytes(StandardCharsets.US_ASCII));
    }

    /**
     * 由应用独立的 HMAC 签名器在线程间安全复用密钥。
     *
     * @param name 记录主键
     * @param value 本次答案
     * @return 密钥保护的答案摘要
     */
    private String hash(String name, String value) {
        return signer.digestHex(name + ":" + value);
    }
}
