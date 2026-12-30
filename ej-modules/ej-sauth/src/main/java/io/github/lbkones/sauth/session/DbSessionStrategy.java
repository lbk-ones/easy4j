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
package io.github.lbkones.sauth.session;

import io.github.lbkones.dbaccess.orm.conditions.UpdateBuild;
import io.github.lbkones.pure.time.SystemClock;
import io.github.lbkones.pure.core.LogUtil;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.bean.Convert;
import io.github.lbkones.pure.text.StrUtil;
import tools.jackson.core.type.TypeReference;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.context.api.sca.NacosInvokeDto;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.conditions.FWhereBuild;
import io.github.lbkones.dbaccess.orm.conditions.IFWhereBuild;
import io.github.lbkones.sauth.config.Config;
import io.github.lbkones.sauth.context.SecurityContext;
import io.github.lbkones.sauth.core.NacosInvokerApi;
import io.github.lbkones.sauth.domain.ISecurityEasy4jSession;
import io.github.lbkones.sauth.domain.SecuritySession;

import jakarta.annotation.Resource;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;
import org.springframework.core.env.Environment;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.util.concurrent.TimeUnit;

/**
 * 使用所属应用的数据源保存认证会话。仅启用自动建表的认证服务端启动清理线程，
 * 线程由当前 Bean 在销毁时终止。普通和 AOT 容器均不由策略管理数据源生命周期。
 * 禁用建表时显式会话操作仍可访问预建表。
 */
@Slf4j
@ConditionalOnBean(DataSource.class)
public class DbSessionStrategy extends AbstractSessionStrategy
        implements ApplicationContextAware, InitializingBean, DisposableBean {
    public static final String GET_SESSION = "/sauth/getSession";
    public static final String SAVE_SESSION = "/sauth/saveSession";
    public static final String DELETE_SESSION = "/sauth/deleteSession";
    public static final String REFRESH_SESSION = "/sauth/refreshSession";
    public static final String GET_SESSION_BY_USER_NAME = "/sauth/getSessionByUserName";

    @Autowired
    private ObjectProvider<DataSource> sources;

    @Autowired
    private Environment environment;

    private IDBAccess dbAccess;
    private Thread cleaner;

    @Resource
    SecurityContext securityContext;

    boolean isClient;

    String serverName;
    boolean sAuthEnable;
    boolean isServer;

    /**
     * 在初始化前补齐通过会话接口注册时未被 AOT 生成代码注入的依赖。
     *
     * @param application 策略所属的应用容器
     */
    @Override
    public void setApplicationContext(ApplicationContext application) {
        /*
         * 内置工厂按运行时配置选择存储，AOT 只能看到 SessionStrategy 接口。
         * 保留已有字段注入结果。缺少资源时遵循原有的默认名称优先、按类型回退规则。
         */
        if (sources == null) {
            sources = application.getBeanProvider(DataSource.class);
        }
        if (environment == null) {
            environment = application.getEnvironment();
        }
        if (securityContext == null) {
            securityContext = application.containsBean("securityContext")
                    ? application.getBean("securityContext", SecurityContext.class)
                    : application.getBean(SecurityContext.class);
        }
    }

    /**
     * 按所属应用的环境确定会话角色，避免多个容器之间误用其他应用的建表开关。
     */
    @Override
    public void afterPropertiesSet() throws Exception {
        DataSource source = sources.getIfAvailable();
        if (source != null) {
            dbAccess = OrmFactory.getInternal(source, config -> config.setInTransaction(false).setPrintSqlIs(false));
        }
        var settings = Easy4j.getSauthPropertiesFromEnv(environment);
        sAuthEnable = settings.isEnabled();
        isServer = settings.isServer();
        if (!isServer && sAuthEnable) {
            serverName = Config.AUTH_SERVER_NAME;
            isClient = true;
        }
        /*
         * 清理任务会周期删除数据库会话，即使表已存在也要遵守全局禁用开关。
         */
        if (isServer && sAuthEnable && dbAccess != null && !Easy4j.isDbAutoDdlDisabled(environment)) {
            scheduleClear();
        }
    }

    /**
     * 在容器释放策略时停止清理任务，接口工厂的 AOT 模式也能收到销毁回调。
     */
    @Override
    public void destroy() {
        stopCleaner();
    }

    /**
     * 中断当前实例的清理线程，未启动清理任务时无操作。允许在容器关闭前主动调用。
     */
    public void stopCleaner() {
        if (cleaner != null) cleaner.interrupt();
    }

    /**
     * 周期清理过期记录，覆盖服务重启前写入的数据库会话。
     */
    private void scheduleClear() {
        cleaner = Easy4jThreads.startThread(() -> {
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    TimeUnit.MINUTES.sleep(5L);
                    clearInValidSession();
                    dbAccess.delete(FWhereBuild.get(SecuritySession.class)
                            .lte(SecuritySession::getExpireTimeSeconds, SystemClock.now()), SecuritySession.class);
                } catch (InterruptedException e) {
                    log.error("db-session-clear-thread 被中断，准备退出");
                    Thread.currentThread().interrupt();
                    break;
                } catch (Exception e) {
                    log.error("user db session clear occurred exception", e);
                }
            }
            log.info("db-session-clear-thread 已退出");
        }, "db-session-clear-thread", true);
    }

    @Override
    public SecuritySession getSession(String token) {
        if (isClient) {
            if (!sAuthEnable) {
                log.error(LogUtil.compact("auth is not enable!"));
                throw EasyException.wrap(BusCode.A000031, "auth is not enable!");
            }
            // cache
            ISecurityEasy4jSession session = securityContext.getSessionByToken(token);
            if (session == null) {
                NacosInvokeDto build = NacosInvokeDto.builder()
                        .group(SysConstant.NACOS_AUTH_GROUP)
                        .serverName(serverName)
                        .accessToken(token)
                        .path(GET_SESSION + SP.SLASH + token)
                        .build();

                String res = NacosInvokerApi.getEasy4jNacosInvokerApi().get(build);

                session = NacosInvokerApi.readData(res, new TypeReference<SecuritySession>() {});
                securityContext.setSessionByToken(token, session);
            }
            return session == null ? null : Convert.convert(SecuritySession.class, session);
        } else {
            ISecurityEasy4jSession session = securityContext.getSessionByToken(token);
            if(session == null){
                IFWhereBuild<SecuritySession> eq = FWhereBuild.get(SecuritySession.class).eq(SecuritySession::getShaToken, token);
                SecuritySession securitySession = dbAccess.queryOne(eq, SecuritySession.class);
                securityContext.setSessionByToken(token,securitySession);
                return securitySession;
            }else{
                return Convert.convert(SecuritySession.class,session);
            }
        }

    }

    @Override
    public SecuritySession saveSession(SecuritySession securitySession) {
        if (isClient) {
            if (!sAuthEnable) {
                log.error(LogUtil.compact("auth is not enable!"));
                throw EasyException.wrap(BusCode.A000031, "auth is not enable!");
            }
            NacosInvokeDto build = NacosInvokeDto.builder()
                    .group(SysConstant.NACOS_AUTH_GROUP)
                    .serverName(serverName)
                    .path(SAVE_SESSION)
                    .body(securitySession)
                    .isJson(true)
                    .build();

            String res = NacosInvokerApi.getEasy4jNacosInvokerApi().post(build);
            SecuritySession data = NacosInvokerApi.readData(res, new TypeReference<SecuritySession>() {});
            securityContext.setSession(data);
            if (null != data) {
                securityContext.setSessionByToken(data.getShaToken(), data);
            }
            return data;
        } else {
            securitySession.setSessionId(null);
            SecuritySession save = dbAccess.save(securitySession, SecuritySession.class);
            if (save!=null) {
                return securitySession;
            }
            return null;
        }

    }


    @Override
    public void deleteSession(String token) {
        if (isClient) {
            if (!sAuthEnable) {
                log.error(LogUtil.compact("auth is not enable!"));
                throw EasyException.wrap(BusCode.A000031, "auth is not enable!");
            }
            NacosInvokeDto build = NacosInvokeDto.builder()
                    .group(SysConstant.NACOS_AUTH_GROUP)
                    .serverName(serverName)
                    .path(DELETE_SESSION + SP.SLASH + token)
                    .isJson(true)
                    .build();

            String res = NacosInvokerApi.getEasy4jNacosInvokerApi().delete(build);
            NacosInvokerApi.readData(res, new TypeReference<Object>() {});
            securityContext.removeSessionByToken(token);
            ISecurityEasy4jSession session = securityContext.getSession();
            if (session != null && StrUtil.equals(session.getShaToken(), token)) {
                securityContext.removeSession();
            }
        } else {
            IFWhereBuild<SecuritySession> eq = FWhereBuild.get(SecuritySession.class).eq(SecuritySession::getShaToken, token);
            dbAccess.delete(eq, SecuritySession.class);
            securityContext.removeSessionByToken(token);
        }

    }

    /**
     * 同一账号可同时登录多个租户，按令牌精确定位，再以区分大小写的方式核对。
     *
     * @param username 签名声明中的账号
     * @param token 已验证签名的令牌
     * @return 有效匹配记录，撤销后返回空
     */
    @Override
    public SecuritySession getSessionByJwt(String username, String token) {
        if (isClient) {
            return super.getSessionByJwt(username, token);
        }
        var session = dbAccess.queryOne(FWhereBuild.get(SecuritySession.class)
                .eq(SecuritySession::getUsername, username)
                .eq(SecuritySession::getRealToken, token), SecuritySession.class);
        return session != null && token.equals(session.getRealToken()) ? session : null;
    }

    @Override
    public SecuritySession getSessionByUserName(String userName) {


        if (isClient) {
            if (!sAuthEnable) {
                log.error(LogUtil.compact("auth is not enable!"));
                throw EasyException.wrap(BusCode.A000031, "auth is not enable!");
            }
            ISecurityEasy4jSession o = securityContext.getSession();
            if (o == null || !StrUtil.equals(o.getUsername(), userName)) {
                NacosInvokeDto build = NacosInvokeDto.builder()
                        .group(SysConstant.NACOS_AUTH_GROUP)
                        .serverName(serverName)
                        .path(GET_SESSION_BY_USER_NAME + SP.SLASH + userName)
                        .build();

                String res = NacosInvokerApi.getEasy4jNacosInvokerApi().get(build);
                SecuritySession data = NacosInvokerApi.readData(res, new TypeReference<SecuritySession>() {});
                o = data;
                if (data != null) {
                    securityContext.setSessionByToken(data.getShaToken(), data);
                }
            }
            return Convert.convert(SecuritySession.class, o);

        } else {
            ISecurityEasy4jSession o = securityContext.getSession();
            if (o == null) {
                IFWhereBuild<SecuritySession> eq = FWhereBuild.get(SecuritySession.class).eq(SecuritySession::getUsername, userName);
                SecuritySession securitySession = dbAccess.queryOne(eq, SecuritySession.class);
                securityContext.setSession(securitySession);
                return securitySession;
            }else if(StrUtil.equals(o.getUsername(),userName)){
                return Convert.convert(SecuritySession.class, o);
            }else{
                IFWhereBuild<SecuritySession> eq = FWhereBuild.get(SecuritySession.class).eq(SecuritySession::getUsername, userName);
                return dbAccess.queryOne(eq, SecuritySession.class);
            }

        }
    }

    /**
     * 客户端委托认证端续期，服务端按当前配置的续期窗口更新未过期且有效的会话。
     *
     * @param token 当前会话令牌
     * @param expireTime 服务端续期时长，未指定或缺少单位时使用当前配置
     * @param timeUnit 服务端续期时长单位，可为空
     * @return 当前会话，已失效或被并发撤销时返回空
     * @throws EasyException 客户端未启用认证时拒绝远程续期
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public SecuritySession refreshSession(String token, Integer expireTime, TimeUnit timeUnit) {
        if (isClient) {
            if (!sAuthEnable) {
                log.error(LogUtil.compact("auth is not enable!"));
                throw EasyException.wrap(BusCode.A000031, "auth is not enable!");
            }
            NacosInvokeDto build = NacosInvokeDto.builder()
                    .group(SysConstant.NACOS_AUTH_GROUP)
                    .serverName(serverName)
                    .path(REFRESH_SESSION + SP.SLASH + token)
                    .build();

            String res = NacosInvokerApi.getEasy4jNacosInvokerApi().get(build);
            SecuritySession data = NacosInvokerApi.readData(res, new TypeReference<SecuritySession>() {});
            if (null != data) {
                securityContext.setSessionByToken(data.getShaToken(), data);
            }
            return data;
        } else {
            /*
             * 用单条条件更新续期，避免删除再插入期间丢失会话或复活被撤销的令牌。
             */
            SecuritySession current = getSession(token);
            if (current == null || !current.isValid()) return null;
            var settings = Easy4j.getSauthProperties();
            long now = SystemClock.now();
            if (current.getExpireTimeSeconds() <= now + settings.getSessionRefreshTimeRemaining() * 1000L) {
                long duration = expireTime != null && timeUnit != null
                        ? timeUnit.toMillis(expireTime) : settings.getSessionExpireTimeSeconds() * 1000L;
                var change = new UpdateBuild()
                        .set(true, "expire_time_seconds", now + duration)
                        .set(true, "last_update_time", new java.util.Date(now))
                        .eq("sha_token", token).eq("is_invalid", 0).gt("expire_time_seconds", now);
                if (dbAccess.update(change, SecuritySession.class) == 0) return null;
                current.setExpireTimeSeconds(now + duration);
                current.setLastUpdateTime(new java.util.Date(now));
            }
            return current;
        }
    }
}
