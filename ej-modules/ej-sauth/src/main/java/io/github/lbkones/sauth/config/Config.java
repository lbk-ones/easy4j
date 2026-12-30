/**
 * Copyright (c) 2025, libokun(2100370548@qq.com). All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * <p>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.lbkones.sauth.config;

import io.github.lbkones.sauth.login.LoginGuard;
import io.github.lbkones.sauth.login.LoginAuthentication;
import io.github.lbkones.sauth.login.LoginMailSender;
import io.github.lbkones.sauth.login.SpringLoginMail;
import io.github.lbkones.sauth.login.LoginPolicy;
import io.github.lbkones.sauth.oauth.OAuthPortal;
import io.github.lbkones.sauth.oauth.OAuthPortalCustomizer;
import org.springframework.util.ClassUtils;
import java.util.ArrayList;

import io.github.lbkones.base.resolve.StandAbstractEasy4jResolve;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.context.EventPublisher;
import io.github.lbkones.base.properties.SauthProperties;
import io.github.lbkones.sauth.rpc.RpcSecurityService;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;
import io.github.lbkones.context.event.NacosServicesRegisterEvent;
import io.github.lbkones.dbaccess.OrmInternal;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.sauth.rbac.RbacService;
import io.github.lbkones.sauth.oauth.OAuthServer;
import io.github.lbkones.sauth.oauth.OAuthServlet;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationContext;
import org.springframework.core.annotation.Order;
import org.springframework.core.Ordered;
import io.github.lbkones.sauth.authorization.DefaultAuthorizationStrategy;
import io.github.lbkones.sauth.authorization.SecurityAuthorization;
import io.github.lbkones.sauth.context.Easy4jSecurityContext;
import io.github.lbkones.sauth.context.SecurityContext;
import io.github.lbkones.sauth.controller.SAuthController;
import io.github.lbkones.sauth.controller.IdentityController;
import io.github.lbkones.sauth.controller.RbacController;
import io.github.lbkones.sauth.controller.RbacIdentity;
import io.github.lbkones.sauth.authentication.IntrospectionIdentityProvider;
import io.github.lbkones.sauth.authentication.AuthenticationCore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.context.annotation.Lazy;
import io.github.lbkones.sauth.authentication.OAuth2IdentityProvider;
import io.github.lbkones.sauth.core.Easy4jSecurityService;
import io.github.lbkones.sauth.core.SecurityService;
import io.github.lbkones.sauth.core.loadauthority.LoadAuthorityApi;
import io.github.lbkones.sauth.core.loadauthority.LoadAuthorityByRpc;
import io.github.lbkones.sauth.core.loadauthority.LoadAuthorityByRpcDefault;
import io.github.lbkones.sauth.core.loaduser.FixedAccounts;
import io.github.lbkones.sauth.core.loaduser.LoadUserByDb;
import io.github.lbkones.sauth.core.loaduser.LoadUserByDbDefault;
import io.github.lbkones.sauth.core.loaduser.LoadUserByRpc;
import io.github.lbkones.sauth.core.loaduser.LoadUserByRpcDefault;
import io.github.lbkones.sauth.encryption.IPwdEncryptionService;
import io.github.lbkones.sauth.encryption.PwdEncryptionService;
import io.github.lbkones.sauth.session.DbSessionStrategy;
import io.github.lbkones.sauth.session.JvmMemorySessionStrategy;
import io.github.lbkones.sauth.session.RedisSessionStrategy;
import io.github.lbkones.sauth.session.SessionStrategy;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.web.servlet.config.annotation.PathMatchConfigurer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import javax.sql.DataSource;

/**
 * 装配认证、会话与可选租户授权。先初始化本地存储，随后按配置向注册中心发布服务。
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
@Slf4j
@Configuration
public class Config extends StandAbstractEasy4jResolve implements CommandLineRunner {

    /**
     * 按绑定后的认证配置装配公共认证组件，缺省开关由固定账号列表决定。
     */
    static class Enabled implements Condition {
        /**
         * 读取当前应用的有效认证开关，避免只检查显式配置键。
         *
         * @param context 当前应用的条件装配环境
         * @param metadata 待装配组件的注解信息
         * @return 已启用本地或远程认证时返回真
         */
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return Easy4j.getEjSysPropertiesFromEnv(context.getEnvironment()).getSauth().isEnabled();
        }
    }

    /**
     * 本地认证服务端才提供身份接口和登录策略。
     */
    static class LocalServer implements Condition {
        /**
         * 同时检查认证开关和服务角色，显式关闭任意一项都不注册本地接口。
         *
         * @param context 当前应用的条件装配环境
         * @param metadata 待装配组件的注解信息
         * @return 已启用本地认证服务时返回真
         */
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            var settings = Easy4j.getEjSysPropertiesFromEnv(context.getEnvironment()).getSauth();
            return settings.isEnabled() && settings.isServer();
        }
    }

    /**
     * Nacos 内部 HTTP 接口与认证中心注册共用生效后的注册开关，租户模式不提供内部接口。
     */
    static class NacosProvider implements Condition {
        /**
         * 按服务角色和注册选项判断是否可以暴露内部端点。
         *
         * @param context 当前应用的条件装配环境
         * @param metadata 待装配组件的注解信息
         * @return 允许注册的非租户本地认证端返回真
         */
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            var settings = Easy4j.getEjSysPropertiesFromEnv(context.getEnvironment()).getSauth();
            return settings.isEnabled() && settings.isServer() && settings.isRegisterToNacos()
                    && !settings.isRbacEnabled();
        }
    }

    /**
     * 服务端和原 Nacos 客户端沿用原有的存储与加载器。
     * ej-rpc 客户端只消费已核验的身份，无需装配数据源、远程查表或会话写入流程。
     */
    public static class LocalOrNacos implements Condition {
        /**
         * 按应用启动环境决定是否装配传统组件。
         *
         * @param context 当前条件装配环境
         * @param metadata 待装配组件的注解信息
         * @return 未选择 ej-rpc 客户端时返回真
         */
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            var settings = Easy4j.getEjSysPropertiesFromEnv(context.getEnvironment()).getSauth();
            return !settings.isEnabled() || settings.isServer()
                    || settings.getClientTransport() != SauthProperties.ClientTransport.EJ_RPC;
        }
    }

    public static final String AUTH_SERVER_NAME = "easy4j-ns-server";

    @Resource
    EventPublisher eventPublisher;

    /**
     * 只给本地认证端对业务开放的身份和租户控制器添加前缀，保留内部 HTTP、OAuth2 及应用自身的路径。
     *
     * @param environment 当前 Web 应用的启动环境
     * @return 使用当前应用固定路径的 MVC 配置器，未指定前缀时不添加映射规则
     */
    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    @Conditional(LocalServer.class)
    public WebMvcConfigurer sauthApiPathConfigurer(Environment environment) {
        String prefix = Easy4j.getEjSysPropertiesFromEnv(environment).getSauth().getApiPrefix();
        return new WebMvcConfigurer() {
            /**
             * 按控制器类型匹配，避免内部认证路由或同名业务路由继承前缀。
             *
             * @param configurer 当前应用的 MVC 路径注册器
             */
            @Override
            public void configurePathMatch(PathMatchConfigurer configurer) {
                if (!prefix.isEmpty()) {
                    configurer.addPathPrefix(prefix, type -> type == IdentityController.class || type == RbacController.class);
                }
            }
        };
    }

    /**
     * 仅启用本地认证时校验固定账号。加载账号和初始化认证表前按同一规则校验，
     * 未配置列表时沿用原有用户来源，显式空列表不能回退到用户表。
     *
     * @param settings 当前应用的认证配置
     * @throws IllegalStateException 列表为空、认证模式冲突或显式配置的签名密钥无效
     */
    static void validateFixedAccounts(SauthProperties settings) {
        if (!settings.useFixedAccounts()) return;
        if (settings.getAccounts().isEmpty()) {
            throw new IllegalStateException("easy4j.sauth.accounts 至少需要一个账号");
        }
        if (settings.isRbacEnabled() || !"default".equals(settings.getUserImplType())) {
            throw new IllegalStateException("固定账号要求 easy4j.sauth.rbac-enabled=false 且使用默认账号加载器");
        }
        String secret = settings.getJwtSecret();
        if (StrUtil.isBlank(secret) || secret.contains("${") || secret.equals(new SauthProperties().getJwtSecret())) {
            throw new IllegalStateException("固定账号的 easy4j.sauth.jwt-secret 不能是空白、未解析的占位符或框架公共默认值，可省略该项以自动生成");
        }
    }

    /**
     * Flyway 通过 SPI 提前建表。该回调覆盖未启用迁移的应用，并按实际会话实现补齐必要项。
     * 同一数据源已完成的项由 OrmInternal 跳过，延迟加载时也在首个请求前完成。
     *
     * @param application 当前应用容器，按实际的会话存储和数据源选择模型
     * @return 校验账号来源并按需初始化服务端存储的回调，关闭自动建表时仍校验账号来源
     */
    @Bean
    @Lazy(false)
    public SmartInitializingSingleton sauthSchemaInitialization(ApplicationContext application) {
        return () -> {
            var environment = application.getEnvironment();
            var settings = Easy4j.getEjSysPropertiesFromEnv(environment).getSauth();
            validateFixedAccounts(settings);
            if (!settings.isEnabled() || !settings.isServer()) {
                return;
            }
            /*
             * 业务加载器会使内置 Bean 的装配条件失效。显式列表不能因此被静默跳过。
             */
            if (settings.useFixedAccounts() && !(application.getBean(LoadUserByDb.class) instanceof FixedAccounts)) {
                throw new IllegalStateException("easy4j.sauth.accounts 不能与自定义 LoadUserByDb 同时使用");
            }
            if (environment.getProperty(SysConstant.DISABLED_DB_AUTO_DDL, Boolean.class, false)) {
                return;
            }
            var items = SauthSqlFileSpi.entries(settings, application.getBean(SessionStrategy.class) instanceof DbSessionStrategy);
            if (!items.isEmpty()) {
                OrmInternal.initDb(application.getBean(DataSource.class), items);
            }
        };
    }

    /**
     * 服务开始监听后再注册远程认证入口，避免客户端过早发现尚未就绪的实例。
     *
     * @param args 应用启动参数，本模块读取统一配置
     */
    @Override
    public void run(String... args) {
        var settings = Easy4j.getEjSysProperties().getSauth();
        if (settings.isEnabled() && settings.isServer() && settings.isRegisterToNacos()) {
            eventPublisher.publishEvent(new NacosServicesRegisterEvent(this, AUTH_SERVER_NAME,
                    SysConstant.NACOS_AUTH_GROUP, Easy4j.getProperty(SysConstant.EASY4J_SERVER_PORT, int.class)));
        }
    }

    /**
     * 启用本地租户授权。外部授权模式由原有的权限加载器接管。
     *
     * @param orm 参与应用事务的 ORM
     * @return 内置权限查询服务
     */
    @Bean
    @Conditional(LocalServer.class)
    @ConditionalOnProperty(name = "easy4j.sauth.rbac-enabled", havingValue = "true")
    public RbacService rbacService(IDBAccess orm) {
        return new RbacService(orm);
    }

    /**
     * 仅为本地内置租户授权服务注册业务端只读接口。
     *
     * @param orm 当前应用的 ORM
     * @param rbac 本地租户权限服务
     * @return 业务端目录控制器
     */
    @Bean
    @Conditional(LocalServer.class)
    @ConditionalOnProperty(name = "easy4j.sauth.rbac-enabled", havingValue = "true")
    public RbacController rbacController(IDBAccess orm, RbacService rbac) {
        return new RbacController(orm, rbac);
    }

    /**
     * 登录入口共享主库与一次性校验表。邮件为可选能力，未启用时不初始化邮件服务。
     *
     * @param source 主数据源
     * @param sessions 实际会话策略
     * @param passwords 账号摘要实现
     * @param senders 业务自定义验证码发送器
     * @param application 当前应用容器
     * @return 应用独立的策略和凭据校验器
     */
    @Bean
    @Lazy(false)
    @Conditional(LocalServer.class)
    public LoginGuard loginGuard(ObjectProvider<DataSource> source, ObjectProvider<SessionStrategy> sessions,
                                 ObjectProvider<IPwdEncryptionService> passwords, ObjectProvider<LoginMailSender> senders,
                                 ApplicationContext application) {
        var settings = Easy4j.getEjSysPropertiesFromEnv(application.getEnvironment()).getSauth();
        var base = new LoginPolicy(settings, false);
        var oauth = settings.getOauth2().isServerEnabled() ? new LoginPolicy(settings, true) : base;
        if (!base.enabled() && !oauth.enabled()) return new LoginGuard(settings, null, null, null, false);
        LoginMailSender sender = senders.getIfAvailable();
        if (sender == null && (base.usesMail() || oauth.usesMail())
                && ClassUtils.isPresent("org.springframework.mail.MailSender", application.getClassLoader())) {
            sender = SpringLoginMail.adapt(application);
        }
        return new LoginGuard(settings, source.getObject(), passwords.getObject(), sender,
                sessions.getObject() instanceof DbSessionStrategy);
    }

    /**
     * 注册安全的账号登录和当前身份查询接口。
     *
     * @param service 当前应用实际选择的认证服务
     * @param rbac 内置租户服务，只在服务端开启 RBAC 时可用
     * @param orm 内置租户目录使用的数据库入口
     * @param guard 本地登录策略
     * @return 登录控制器
     */
    @Bean
    @Conditional(LocalServer.class)
    public IdentityController identityController(SecurityService service, ObjectProvider<RbacService> rbac,
                                                 ObjectProvider<IDBAccess> orm, LoginGuard guard) {
        var access = rbac.getIfAvailable();
        return new IdentityController(service, access == null ? null : new RbacIdentity(orm.getObject(), access), guard);
    }

    /**
     * 在本地租户授权服务中显式启用 OAuth2 端点。独立 Servlet 不占用业务控制器的登录拦截规则。
     *
     * @param source 本地授权主库
     * @param service 当前账号认证服务
     * @param sessions 当前应用的会话策略
     * @param guard 本地登录策略
     * @param customizer 可选的应用登录页定制器
     * @return 由容器托管的单点登录、授权和令牌端点
     * @throws IllegalStateException 已选择外部账号服务
     */
    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    @Conditional(LocalServer.class)
    @ConditionalOnProperty(name = {"easy4j.sauth.rbac-enabled",
            "easy4j.sauth.oauth2.server-enabled"}, havingValue = "true")
    public ServletRegistrationBean<OAuthServlet> oauth2Servlet(DataSource source, SecurityService service,
                                                               SessionStrategy sessions, LoginGuard guard,
                                                               ObjectProvider<OAuthPortalCustomizer> customizer) {
        var settings = Easy4j.getEjSysProperties().getSauth();
        if (!"default".equals(settings.getUserImplType())) {
            throw new IllegalStateException("内置 OAuth2 授权服务器需要使用默认账号表");
        }
        var server = new OAuthServer(source, service, sessions, settings.getOauth2());
        var portal = new OAuthPortal(settings.getOauth2(), customizer.getIfAvailable());
        return new ServletRegistrationBean<>(new OAuthServlet(server, portal, guard), "/oauth2/*");
    }

    /**
     * 存在内省配置且应用未提供外部验证器时使用内置客户端。
     *
     * @param orm 本地用户查询入口
     * @return OAuth2 主体解析器
     */
    @Bean
    @Conditional(Enabled.class)
    @ConditionalOnMissingBean(OAuth2IdentityProvider.class)
    @ConditionalOnProperty(name = "easy4j.sauth.oauth2.introspection-uri")
    public OAuth2IdentityProvider oauth2IdentityProvider(IDBAccess orm) {
        return new IntrospectionIdentityProvider(Easy4j.getEjSysProperties().getSauth().getOauth2(), orm);
    }

    // 上下文
    @Bean
    @ConditionalOnMissingBean(SecurityContext.class)
    public SecurityContext securityContext() {
        return new Easy4jSecurityContext();
    }

    /**
     * 为当前应用选择数据库、Redis 或 JVM 内存会话。自定义策略优先于内置实现。
     *
     * @return 当前应用选择的存储策略
     * @throws IllegalArgumentException JVM 会话容量、有效期或续期窗口无效
     */
    @Bean
    @ConditionalOnMissingBean(SessionStrategy.class)
    @Conditional(LocalOrNacos.class)
    public SessionStrategy sessionStrategy() {
        var properties = Easy4j.getEjSysProperties();
        return switch (SauthSqlFileSpi.sessionType(properties)) {
            case JVM_MEMORY -> new JvmMemorySessionStrategy(properties.getSauth());
            case REDIS -> new RedisSessionStrategy();
            case DB -> new DbSessionStrategy();
        };
    }

    /**
     * 使用注解检查当前身份的有效授权。
     *
     * @return 默认授权策略
     */
    @Bean
    @Conditional(Enabled.class)
    @ConditionalOnMissingBean(SecurityAuthorization.class)
    public SecurityAuthorization authorizationStrategy() {
        return new DefaultAuthorizationStrategy();
    }

    /**
     * 装配当前应用的本地或远程认证入口，本地扩展按认证名称优先匹配 Spring Bean。
     *
     * @param sessions 会话存储
     * @param authorization 授权策略
     * @param context 当前请求的安全上下文
     * @param authenticators 业务注册的认证器，可为空集合
     * @param guards 本地账号服务的可选登录策略
     * @return 负责认证和会话绑定的服务
     */
    @Bean
    @Conditional(Enabled.class)
    @ConditionalOnMissingBean(SecurityService.class)
    public SecurityService securityService(ObjectProvider<SessionStrategy> sessions, SecurityAuthorization authorization,
                                           SecurityContext context, ObjectProvider<AuthenticationCore> authenticators,
                                           ObjectProvider<LoginGuard> guards) {
        var settings = Easy4j.getEjSysProperties().getSauth();
        if (!settings.isServer() && settings.getClientTransport() == SauthProperties.ClientTransport.EJ_RPC) {
            return new RpcSecurityService(Easy4j.getContext(), context, settings.getRpcServiceName());
        }
        /*
         * 用户尚未登录时没有可供内部查询接口校验的会话。标准 Nacos 客户端
         * 先由认证中心签发令牌，业务应用只绑定核验后的身份。保留自定义认证链。
         */
        var implementations = new ArrayList<>(authenticators.orderedStream().toList());
        if (!settings.isServer() && implementations.isEmpty() && "default".equals(settings.getUserImplType())) {
            return new RpcSecurityService(Easy4j.getContext(), context);
        }
        var guard = guards.getIfAvailable();
        if (guard != null && guard.enabled()) {
            implementations.add(new LoginAuthentication(guard));
        }
        return new Easy4jSecurityService(sessions.getObject(), authorization, context, implementations);
    }

    //密码加密方式
    @Bean
    @Conditional(Enabled.class)
    @ConditionalOnMissingBean(IPwdEncryptionService.class)
    public IPwdEncryptionService encryptionService() {
        return new PwdEncryptionService();
    }


    /**
     * 仅在非租户认证端注册 Nacos 内部 HTTP 接口，避免客户端暴露服务端会话操作。
     *
     * @return 认证端内部控制器
     */
    @Bean
    @Conditional(NacosProvider.class)
    public SAuthController sAuthController() {
        return new SAuthController();
    }


    /**
     * 保留手动创建本地加载器的无参入口。容器装配时使用应用提供的密码服务。
     *
     * @return 按当前配置和默认摘要服务创建的账号加载器
     * @throws IllegalStateException 列表内容无效或账号来源与列表冲突
     */
    public LoadUserByDb loadUserByDbDefault() {
        return loadUserByDbDefault(encryptionService());
    }

    /**
     * 启动时按账号列表选择加载器。固定账号使用所属应用的环境读取后续配置，避免跨容器取错账号。
     *
     * @param passwords 应用实际使用的密码摘要服务
     * @return 当前应用专属的账号加载器
     * @throws IllegalStateException 列表内容无效、认证模式冲突或显式配置的签名密钥无效
     */
    @Bean
    @Lazy(false)
    @ConditionalOnMissingBean(LoadUserByDb.class)
    @Conditional({Enabled.class, LocalOrNacos.class})
    public LoadUserByDb loadUserByDbDefault(IPwdEncryptionService passwords) {
        var environment = Easy4j.currentEnvironment();
        var settings = Easy4j.getEjSysPropertiesFromEnv(environment).getSauth();
        if (!settings.useFixedAccounts()) {
            return new LoadUserByDbDefault();
        }
        validateFixedAccounts(settings);
        return new FixedAccounts(settings.getAccounts(), passwords, environment);
    }

    @Bean
    @Conditional({Enabled.class, LocalOrNacos.class})
    public LoadUserByRpc loadUserByRpcDefault() {
        return new LoadUserByRpcDefault();
    }


    @Bean(LoadAuthorityApi.rpcBeanName)
    @Conditional({Enabled.class, LocalOrNacos.class})
    public LoadAuthorityByRpc loadAuthorityByRpc() {
        return new LoadAuthorityByRpcDefault();
    }
}
