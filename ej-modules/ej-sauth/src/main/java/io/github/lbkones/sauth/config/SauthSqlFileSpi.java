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

import io.github.lbkones.sauth.login.LoginPolicy;
import io.github.lbkones.sauth.login.LoginProof;

import io.github.lbkones.base.properties.EjSysProperties;
import io.github.lbkones.base.properties.SauthProperties;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.dbaccess.SqlFileEnums;
import io.github.lbkones.dbaccess.SqlFileSpi;
import io.github.lbkones.sauth.domain.SecuritySession;
import io.github.lbkones.sauth.domain.SecurityUser;
import io.github.lbkones.sauth.enums.SecuritySessionType;
import io.github.lbkones.sauth.oauth.OAuthGrant;
import io.github.lbkones.sauth.rbac.RbacTables;
import io.github.lbkones.sauth.session.DbSessionStrategy;
import io.github.lbkones.sauth.session.SessionStrategy;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.context.ConfigurableApplicationContext;

import java.util.ArrayList;
import java.util.List;

/**
 * 为主库迁移声明认证模块持有的实体。实现无状态，可由 SPI 在多个应用间复用。
 * 迁移前只查配置和 Bean 定义，避免提前实例化依赖数据库的认证组件。
 */
public final class SauthSqlFileSpi implements SqlFileSpi {

    /**
     * 只为认证服务端收集当前配置要求的表，远程客户端无需在本地创建认证表。
     *
     * @return 用户、会话和租户授权实体组，未启用时为空
     * @throws IllegalStateException 固定账号配置无效时阻止认证表迁移
     */
    @Override
    public List<SqlFileEnums> collect() {
        var properties = Easy4j.getEjSysProperties();
        var settings = properties.getSauth();
        Config.validateFixedAccounts(settings);
        if (!settings.isEnabled() || !settings.isServer()) return List.of();
        return entries(settings, databaseSessions(properties));
    }

    /**
     * 迁移和实际装配共用存储判定。内存限本地认证服务端，避免远程客户端将中心会话保存在本机。
     *
     * @param properties 当前应用绑定的配置
     * @return 实际使用的内置策略，未启用 Redis 组件或未识别配置时沿用数据库策略
     */
    static SecuritySessionType sessionType(EjSysProperties properties) {
        var settings = properties.getSauth();
        var type = SecuritySessionType.get(settings.getSessionStorageType());
        if (type == SecuritySessionType.JVM_MEMORY && settings.isServer()) return type;
        if (type == SecuritySessionType.REDIS && properties.isRedisEnable()) return type;
        return SecuritySessionType.DB;
    }

    /**
     * 在 Flyway 创建期间识别自定义会话 Bean，避免取出正在初始化或依赖迁移的服务。
     * 内置工厂的声明类型为接口，按相同的配置条件判断实际实现。
     *
     * @param properties 当前应用配置
     * @return 当前服务端是否需要数据库会话表
     */
    private static boolean databaseSessions(EjSysProperties properties) {
        if (Easy4j.currentApplicationContext() instanceof ConfigurableApplicationContext context) {
            var factory = context.getBeanFactory();
            for (String name : factory.getBeanNamesForType(SessionStrategy.class, true, false)) {
                Class<?> type = factory.getType(name, false);
                if (type != null && type != SessionStrategy.class) {
                    return DbSessionStrategy.class.isAssignableFrom(type);
                }
                if (factory.containsBeanDefinition(name)
                        && factory.getBeanDefinition(name) instanceof AnnotatedBeanDefinition definition
                        && definition.getFactoryMethodMetadata() != null
                        && !Config.class.getName().equals(definition.getFactoryMethodMetadata().getDeclaringClassName())) {
                    return false;
                }
            }
        }
        return sessionType(properties) == SecuritySessionType.DB;
    }

    /**
     * 迁移和无 Flyway 的启动回调均按本顺序初始化。内置授权可以独立于默认用户加载策略开启。
     *
     * @param settings 已启用的服务端认证配置
     * @param databaseSessions 当前会话策略是否使用数据库
     * @return 本服务端持有的实体组
     */
    static List<SqlFileEnums> entries(SauthProperties settings, boolean databaseSessions) {
        List<SqlFileEnums> items = new ArrayList<>();
        /*
         * 固定账号列表完全替代账号表，会话存储独立选择。
         */
        boolean userTable = "default".equals(settings.getUserImplType()) && !settings.hasFixedAccounts();
        if (userTable) items.add(SqlFileEnums.DB_AUTH_USER);
        if (userTable && (new LoginPolicy(settings, false).needsProof()
                || settings.getOauth2().isServerEnabled() && new LoginPolicy(settings, true).needsProof())) {
            items.add(SqlFileEnums.DB_AUTH_LOGIN);
        }
        if (databaseSessions) items.add(SqlFileEnums.DB_AUTH_USER_SESSION);
        if (settings.isRbacEnabled()) items.add(SqlFileEnums.DB_AUTH_RBAC);
        if (settings.isRbacEnabled() && userTable
                && settings.getOauth2().isServerEnabled()) {
            items.add(SqlFileEnums.DB_AUTH_OAUTH);
        }
        return items;
    }

    /**
     * 将枚举映射到认证模块的实体。显式提前建表与自动收集共用此映射。
     *
     * @param item 请求初始化的枚举项
     * @return 对应实体，非认证项返回空列表
     */
    @Override
    public List<Class<?>> models(SqlFileEnums item) {
        return switch (item) {
            case DB_AUTH_USER -> List.of(SecurityUser.class);
            case DB_AUTH_USER_SESSION -> List.of(SecuritySession.class);
            case DB_AUTH_LOGIN -> List.of(LoginProof.class);
            case DB_AUTH_OAUTH -> List.of(OAuthGrant.class);
            case DB_AUTH_RBAC -> List.of(RbacTables.models());
            default -> List.of();
        };
    }
}
