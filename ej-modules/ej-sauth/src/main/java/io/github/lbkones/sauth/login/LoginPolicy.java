package io.github.lbkones.sauth.login;

import io.github.lbkones.common.exception.EasyException;

import io.github.lbkones.base.properties.SauthProperties;
import io.github.lbkones.base.properties.SauthProperties.Login;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.pure.text.StrUtil;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * 合并普通和单点登录策略。默认沿用账号密码和管理员设置密码时的长度要求。
 * 实例只保存不可变配置与已编译表达式，可在同一应用的请求之间共享。
 */
public final class LoginPolicy {
    private static final Set<String> SUPPORTED = Set.of("username", "email", "phone", "idCard");
    final List<String> identifiers;
    final boolean emailCode;
    final boolean captcha;
    final boolean slider;
    final boolean count;
    final int maxFailures;
    final int lockSeconds;
    final int maxDays;
    final int challengeSeconds;
    final int emailSeconds;
    final int resend;
    final String mailFrom;
    private final Pattern password;
    private final String rule;

    /**
     * 解析入口专属设置并在启动时检查边界，防止错误配置导致静默放宽验证。
     *
     * @param settings 当前服务配置
     * @param oauth 是否为统一登录
     * @throws IllegalArgumentException 模板、正则、标识或时限无效
     */
    public LoginPolicy(SauthProperties settings, boolean oauth) {
        Login base = settings.getLogin();
        Login override = oauth ? settings.getOauth2().getLogin() : base;
        identifiers = read(base, override, Login::getIdentifiers, List.of("username")).stream()
                .map(value -> "id-card".equals(value) || "id_card".equals(value) ? "idCard" : value)
                .distinct().toList();
        if (identifiers.isEmpty() || !SUPPORTED.containsAll(identifiers)) {
            throw new IllegalArgumentException("登录标识仅支持 username、email、phone、idCard");
        }
        emailCode = read(base, override, Login::getEmailCode, false);
        captcha = read(base, override, Login::getCaptcha, false);
        slider = read(base, override, Login::getSlider, false);
        maxFailures = range(read(base, override, Login::getMaxFailures, 0), 0, 1000, "max-failures");
        count = maxFailures > 0 || read(base, override, Login::getCountFailures, false);
        lockSeconds = range(read(base, override, Login::getLockSeconds, 900), 1, 604800, "lock-seconds");
        maxDays = range(read(base, override, Login::getPasswordMaxDays, 0), 0, 36500, "password-max-days");
        challengeSeconds = range(read(base, override, Login::getChallengeSeconds, 120), 10, 600, "challenge-seconds");
        emailSeconds = range(read(base, override, Login::getEmailCodeSeconds, 300), 30, 900, "email-code-seconds");
        resend = range(read(base, override, Login::getResendSeconds, 60), 10, 900, "resend-seconds");
        mailFrom = read(base, override, Login::getMailFrom, "");
        String template = read(base, override, Login::getPasswordTemplate, "standard").toLowerCase(Locale.ROOT);
        String regex = read(base, override, Login::getPasswordRegex, "");
        if (override.getPasswordTemplate() == null && (StrUtil.isNotBlank(override.getPasswordRegex())
                || base.getPasswordTemplate() == null && StrUtil.isNotBlank(regex))) {
            template = "custom";
        }
        /*
         * 只对设置和更换密码执行复杂度检查。旧密码仍需先通过摘要校验，不能在登录时按明文模板过滤。
         */
        switch (template) {
            case "basic" -> {
                password = Pattern.compile(".{8,128}");
                rule = "8～128 位";
            }
            case "standard" -> {
                password = Pattern.compile(".{12,128}");
                rule = "12～128 位";
            }
            case "strong" -> {
                password = Pattern.compile("(?=.*[a-z])(?=.*[A-Z])(?=.*[0-9]).{12,128}");
                rule = "12～128 位，含大小写英文字母和数字";
            }
            case "strict" -> {
                password = Pattern.compile("(?=.*[a-z])(?=.*[A-Z])(?=.*[0-9])(?=.*[\\p{P}\\p{S}]).{14,128}");
                rule = "14～128 位，含大小写英文字母、数字和符号";
            }
            case "custom" -> {
                if (StrUtil.isBlank(regex)) throw new IllegalArgumentException("自定义密码规则需要 password-regex");
                password = Pattern.compile(regex);
                rule = "符合应用自定义规则，最长 128 位";
            }
            default -> throw new IllegalArgumentException("未知密码模板 " + template);
        }
    }

    /**
     * 未配置字段逐级回退，显式 false 和 0 不能被默认值覆盖。
     *
     * @param base 普通策略
     * @param override 入口策略
     * @param field 字段读取器
     * @param fallback 内置默认值
     * @param <T> 配置类型
     * @return 优先级最高的非空值
     */
    private static <T> T read(Login base, Login override, Function<Login, T> field, T fallback) {
        T value = field.apply(override);
        if (value == null) value = field.apply(base);
        return value == null ? fallback : value;
    }

    /**
     * 检查数字在闭区间内。
     *
     * @param value 实际值
     * @param min 下限
     * @param max 上限
     * @param name 配置键
     * @return 原值
     * @throws IllegalArgumentException 超出范围
     */
    private static int range(int value, int min, int max, String name) {
        if (value < min || value > max) throw new IllegalArgumentException(name + " 超出范围 " + min + "～" + max);
        return value;
    }

    /**
     * 判断登录时是否需要主库的一次性校验表。
     *
     * @return 任一挑战或邮箱登录开启时为真
     */
    public boolean needsProof() {
        return captcha || slider || emailCode;
    }

    /**
     * 检查当前入口是否需要邮件投递服务。
     *
     * @return 是否启用邮箱验证码
     */
    public boolean usesMail() {
        return emailCode;
    }

    /**
     * 判断内置认证器是否需要使用增强流程。
     *
     * @return 只配置写入规则时仍沿用默认认证器
     */
    public boolean enabled() {
        return needsProof() || count || maxDays > 0 || !identifiers.equals(List.of("username"));
    }

    /**
     * 收集所有生效的密码写入约束，账号跨入口共享，管理员重置也必须同时满足。
     *
     * @return 当前应用生效策略
     */
    private static List<LoginPolicy> active() {
        var settings = Easy4j.getEjSysProperties().getSauth();
        var local = new LoginPolicy(settings, false);
        return settings.getOauth2().isServerEnabled() ? List.of(local, new LoginPolicy(settings, true)) : List.of(local);
    }

    /**
     * 提供管理端和用户端统一的密码提示，不公开自定义表达式。
     *
     * @return 合并并去重后的要求
     */
    public static String passwordRule() {
        return describe(active());
    }

    /**
     * 合并两个已绑定入口的提示，避免未登录请求依赖线程环境重新绑定。
     *
     * @param rules 同一用户池使用的入口规则
     * @return 去重的密码要求
     */
    static String describe(List<LoginPolicy> rules) {
        return String.join("，同时满足 ", rules.stream().map(p -> p.rule).distinct().toList());
    }

    /**
     * 校验创建、重置和到期更换密码。长度上限先于正则校验。
     *
     * @param password 待写入的明文
     * @throws EasyException 为空、过长或任一策略不通过
     */
    public static void validatePassword(String password) {
        validate(active(), password);
    }

    /**
     * 使用启动时已绑定的策略校验待设置密码。
     *
     * @param rules 当前账号共用的规则
     * @param password 待写入的明文
     * @throws EasyException 密码不符合策略
     */
    static void validate(List<LoginPolicy> rules, String password) {
        for (LoginPolicy policy : rules) {
            CheckUtils.checkTrue(StrUtil.isBlank(password) || password.length() > 128
                    || !policy.password.matcher(password).matches(), "密码要求 " + policy.rule);
        }
    }

    /**
     * 向未登录页面公开所需的输入项，不返回锁定阈值和邮件配置。
     *
     * @param requirements 两个入口共用的新密码约束
     * @return 页面展示参数
     */
    Map<String, Object> options(String requirements) {
        return Map.of("identifiers", identifiers, "emailCode", emailCode, "captcha", captcha, "slider", slider,
                "passwordRule", requirements, "resendSeconds", resend, "passwordMaxDays", maxDays);
    }
}
