package io.github.lbkones.sauth.oauth;

/**
 * 应用通过单例 Bean 定制登录页，可按租户、客户端或应用编码选择不同的可信模板。
 * 仅在需要渲染登录页时回调，不改变授权校验或跳转目标。实现必须线程安全，
 * 不应持有请求数据、直接拼接查询参数或按请求参数读取任意资源。
 */
@FunctionalInterface
public interface OAuthPortalCustomizer {
    /**
     * 在替换标题、租户和登录表单占位符前选择或调整完整 HTML。
     * 传入标识只适合与已知值比较，不能作为鉴权结果或直接写入 HTML。
     *
     * @param tenantId 登录目标租户，可为空，登录前尚未验证用户的成员关系
     * @param clientId 请求中的客户端标识，可为空
     * @param appCode 直达入口中的应用编码，可为空，可能尚未登记
     * @param template 应用配置或模块内置的模板，可原样返回
     * @return 本次请求使用的可信 HTML 模板，返回空值或空白时沿用原模板
     */
    String customize(Long tenantId, String clientId, String appCode, String template);
}
