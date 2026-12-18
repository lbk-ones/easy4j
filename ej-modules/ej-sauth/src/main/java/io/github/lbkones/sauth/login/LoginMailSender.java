package io.github.lbkones.sauth.login;

/**
 * 应用可注入线程安全的实现连接自己的邮件服务。调用失败时抛出异常，禁止记录验证码。
 */
@FunctionalInterface
public interface LoginMailSender {
    /**
     * 向已绑定的单个地址发送验证码；由实现管理网络连接、超时及资源释放。
     *
     * @param email 用户池中已登记的邮箱
     * @param code 本次一次性验证码
     * @param seconds 有效秒数
     * @param from 可选发件地址，未配置时为空串
     * @throws RuntimeException 无法投递时抛出，本次凭据将失效
     */
    void send(String email, String code, int seconds, String from);
}
