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
package io.github.lbkones.sauth.authorization;

import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.context.Easy4jContext;
import io.github.lbkones.context.THConstant;
import io.github.lbkones.sauth.annotations.HasPermission;
import io.github.lbkones.sauth.annotations.HasRole;
import io.github.lbkones.sauth.annotations.NoLogin;
import io.github.lbkones.sauth.annotations.OpenApi;
import io.github.lbkones.sauth.controller.IdentityController;
import io.github.lbkones.sauth.controller.RbacController;
import io.github.lbkones.sauth.controller.SAuthController;
import io.github.lbkones.sauth.domain.ISecurityEasy4jUser;
import io.github.lbkones.sauth.domain.OnlineUserInfo;
import io.github.lbkones.sauth.domain.SecurityAuthority;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.util.function.SingletonSupplier;
import org.springframework.web.method.HandlerMethod;

import java.lang.reflect.Method;
import java.util.Set;
import java.util.Arrays;
import java.util.stream.Stream;
import java.util.stream.Collectors;

/**
 * 统一判断 MVC 处理方法的登录要求和角色、权限约束。
 *
 * @author bokun.li
 * @date 2025-05
 */
public abstract class AbstractAuthorizationStrategy implements SecurityAuthorization {


    /**
     * 同时执行角色和权限约束，空授权集合只能访问未声明限制的入口。
     *
     * @param request 当前请求
     * @param securityUserInfo 已认证用户及其授权
     * @param handlerMethod 访问目标
     * @throws EasyException 角色或权限不满足
     */
    @Override
    public void authorization(HttpServletRequest request, OnlineUserInfo securityUserInfo, HandlerMethod handlerMethod) {
        Set<SecurityAuthority> grants = securityUserInfo == null ? null : securityUserInfo.getAuthorityList();
        Set<SecurityAuthority> authorities = grants == null ? Set.of() :
                grants.stream().filter(SecurityAuthority::isEnabled).collect(Collectors.toSet());
        Method method = handlerMethod.getMethod();
        Class<?> classType = handlerMethod.getBeanType();
        boolean role = hasRole(authorities, method, classType);
        boolean permission = hasPermission(authorities, method, classType);
        if (!(role && permission)) {
            String message = getMessage(method, classType);
            String requestURI = request.getRequestURI();
            throw EasyException.wrap(message, requestURI);
        }
    }

    /**
     * 选择拒绝访问时的消息，权限注解优先于角色注解。
     *
     * @param method 当前方法
     * @param aClass 控制器类型
     * @return 对应业务消息或默认拒绝码
     */
    private String getMessage(Method method, Class<?> aClass) {
        HasPermission hasPermissionAnnotation = getHasPermissionAnnotation(method, aClass);
        HasRole hasRole = getHasRole(method, aClass);
        String message = BusCode.A00051;
        if (hasRole != null) {
            message = hasRole.message();
        }
        if (hasPermissionAnnotation != null) {
            message = hasPermissionAnnotation.message();
        }
        return message;
    }

    /**
     * 解析有效权限规则，空白方法注解沿用类上的规则。
     *
     * @param method 当前方法
     * @param aClass 控制器类型
     * @return 首个包含有效编码或分组的注解，无规则时返回空
     */
    private HasPermission getHasPermissionAnnotation(Method method, Class<?> aClass) {
        return Stream.of(method.getAnnotation(HasPermission.class), aClass.getAnnotation(HasPermission.class))
                .filter(java.util.Objects::nonNull)
                .filter(rule -> Stream.concat(Arrays.stream(rule.value()), Arrays.stream(rule.group()))
                        .anyMatch(StrUtil::isNotBlank))
                .findFirst().orElse(null);
    }

    /**
     * 解析有效角色规则，方法未指定角色时继承类规则。
     *
     * @param method 当前方法
     * @param aClass 控制器类型
     * @return 首个指定角色的注解，无规则时返回空
     */
    private HasRole getHasRole(Method method, Class<?> aClass) {
        return Stream.of(method.getAnnotation(HasRole.class), aClass.getAnnotation(HasRole.class))
                .filter(java.util.Objects::nonNull)
                .filter(rule -> Arrays.stream(rule.value()).anyMatch(StrUtil::isNotBlank))
                .findFirst().orElse(null);
    }

    /**
     * 按注解约定分别判断权限组和权限编码。每一项单独计算，避免前一项命中影响后续项。
     *
     * @param authorities 有效授权集合
     * @param method 请求方法
     * @param aClass 控制器类型
     * @return 未限制或满足组合条件时为真
     */
    private boolean hasPermission(Set<SecurityAuthority> authorities, Method method, Class<?> aClass) {
        HasPermission rule = getHasPermissionAnnotation(method, aClass);
        if (rule == null) return true;
        /*
         * 只有将角色编码作为权限匹配时才需要判断租户模式。
         * 同一轮匹配使用同一开关值，下次授权再读取当前环境。
         */
        var allowRoleCode = SingletonSupplier.of(() -> !Easy4j.getSauthProperties().isRbacEnabled());
        Stream<Boolean> groups = Arrays.stream(rule.group()).filter(StrUtil::isNotBlank)
                .map(group -> authorities.stream().anyMatch(a -> group.equals(a.getGroup())));
        Stream<Boolean> codes = Arrays.stream(rule.value()).filter(StrUtil::isNotBlank)
                .map(code -> authorities.stream().anyMatch(a -> code.equals(a.getAuthorityCode())
                        || code.equals(a.getMenuCode()) || code.equals(a.getPath())
                        || (code.equals(a.getRoleCode()) && allowRoleCode.obtain())));
        Stream<Boolean> matches = Stream.concat(groups, codes);
        return rule.and() ? matches.allMatch(Boolean::booleanValue) : matches.anyMatch(Boolean::booleanValue);
    }

    /**
     * 根据角色注解选择全部匹配或任一匹配。
     *
     * @param authorities 当前租户内有效的授权
     * @param method 请求方法
     * @param aClass 控制器类型
     * @return 未限制或满足角色条件时为真
     */
    private boolean hasRole(Set<SecurityAuthority> authorities, Method method, Class<?> aClass) {
        HasRole rule = getHasRole(method, aClass);
        if (rule == null) return true;
        Stream<Boolean> matches = Arrays.stream(rule.value()).filter(StrUtil::isNotBlank)
                .map(code -> authorities.stream().anyMatch(a -> code.equals(a.getRoleCode())));
        return rule.and() ? matches.allMatch(Boolean::booleanValue) : matches.anyMatch(Boolean::booleanValue);
    }

    /**
     * 先执行显式授权规则，再对内置认证控制器和业务扫描范围内的处理方法检查免登录注解。
     *
     * @param handlerMethod MVC 处理方法
     * @param httpServerRequest 当前请求
     * @param httpServerResponse 当前响应
     * @return 需要认证时为真
     */
    @Override
    public boolean isNeedLogin(HandlerMethod handlerMethod, HttpServletRequest httpServerRequest,
                               HttpServletResponse httpServerResponse) {
        Method method = handlerMethod.getMethod();
        Class<?> beanType = handlerMethod.getBeanType();

        /*
         * 显式权限规则在扫描范围之外也要执行。
         */
        if (getHasRole(method, beanType) != null || getHasPermissionAnnotation(method, beanType) != null) {
            return true;
        }
        /*
         * 内置身份、租户和远程会话接口依赖拦截器绑定的用户，业务扫描包通常不包含这些控制器。
         * 按类型识别它们及其代理子类，避免扩大到其他框架入口。公开的登录入口仍由下方注解决定。
         */
        boolean builtIn = IdentityController.class.isAssignableFrom(beanType)
                || RbacController.class.isAssignableFrom(beanType)
                || SAuthController.class.isAssignableFrom(beanType);
        if (!builtIn) {
            String configured = Easy4j.getSauthProperties().getScanPackagePrefix();
            String packages = StrUtil.blankToDefault(configured, Easy4j.mainClassPath);
            if (Arrays.stream(packages.split(SP.COMMA)).noneMatch(beanType.getName()::startsWith)) {
                return false;
            }
        }

        boolean classRpcNoLogin = beanType.isAnnotationPresent(NoLogin.class) && beanType.getAnnotation(NoLogin.class).rpcNoLogin();
        boolean methodRpcNoLogin = method.isAnnotationPresent(NoLogin.class) && method.getAnnotation(NoLogin.class).rpcNoLogin();
        /*
         * 跳过登录仅由应用代码上的注解决定。RPC 标记只向下游传递已授权的决定。
         */
        boolean exempt = beanType.isAnnotationPresent(NoLogin.class) || method.isAnnotationPresent(NoLogin.class);
        getContext().registerThreadHash(THConstant.EASY4J_IS_NO_LOGIN, THConstant.EASY4J_IS_NO_LOGIN, exempt);
        if (classRpcNoLogin || methodRpcNoLogin) {
            getContext().registerThreadHash(THConstant.EASY4J_RPC_NO_LOGIN, THConstant.EASY4J_RPC_NO_LOGIN, "1");
        }
        return !exempt;
    }

    private Easy4jContext getContext() {
        return Easy4j.getContext();
    }

    @Override
    public boolean needTakeToken(HandlerMethod handlerMethod, HttpServletRequest httpServerRequest, HttpServletResponse httpServerResponse) {
        String header = httpServerRequest.getHeader(SysConstant.EASY4J_NO_NEED_TOKEN);
        Method method = handlerMethod.getMethod();
        if (method.isAnnotationPresent(OpenApi.class)) {
            return false;
        }
        return !StrUtil.equals(header, "1");
    }

    @Override
    public void checkByUserInfo(ISecurityEasy4jUser securityUserInfo) {

    }
}
