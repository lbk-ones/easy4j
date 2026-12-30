package io.github.lbkones.sauth.login;

import io.github.lbkones.pure.text.StrUtil;
import org.springframework.context.ApplicationContext;
import org.springframework.mail.MailSender;
import org.springframework.mail.SimpleMailMessage;

/**
 * 按需桥接 Spring 邮件服务。只在类路径存在 Spring Mail 且应用启用邮箱口令时加载。
 * 连接池、超时和关闭由应用注册的邮件服务管理。
 */
public final class SpringLoginMail {

    /**
     * 仅提供邮件服务适配入口。
     */
    private SpringLoginMail() {
    }

    /**
     * 优先使用策略配置的发件地址，缺省时使用应用的 SMTP 账号。
     *
     * @param context 当前应用容器
     * @return 邮件适配器，容器未提供发送器时返回 null
     */
    public static LoginMailSender adapt(ApplicationContext context) {
        MailSender sender = context.getBeanProvider(MailSender.class).getIfAvailable();
        if (sender == null) {
            return null;
        }

        String defaultFrom = context.getEnvironment().getProperty("spring.mail.username");
        return (email, code, seconds, from) -> {
            var message = new SimpleMailMessage();
            message.setFrom(StrUtil.blankToDefault(from, defaultFrom));
            message.setTo(email);
            message.setSubject("登录验证码");
            message.setText("本次登录验证码为 " + code + "，" + seconds + " 秒内有效。"
                    + "请勿转发。如非本人操作，请忽略。");
            sender.send(message);
        };
    }
}
