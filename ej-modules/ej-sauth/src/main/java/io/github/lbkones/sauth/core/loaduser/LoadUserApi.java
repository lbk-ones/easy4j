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
package io.github.lbkones.sauth.core.loaduser;

import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.pure.spring.SpringUtil;
import io.github.lbkones.sauth.domain.ISecurityEasy4jUser;

/**
 * 根据应用当前的账号加载器查询用户。由 Spring 容器管理加载器生命周期，避免跨容器复用旧账号。
 *
 * @author bokun.li
 * @date 2025-07-26
 */
public final class LoadUserApi {

    /**
     * 本地服务优先使用所选的用户来源，远程客户端交由 RPC 查询。
     *
     * @param userName 包含待查询账号的身份对象
     * @return 请求专用的用户信息，未命中时为空
     * @throws EasyException 没有可用的用户加载策略
     */
    public static ISecurityEasy4jUser getByUserName(ISecurityEasy4jUser userName) {
        var local = SpringUtil.getBean(LoadUserByDb.class);
        if (local.select()) {
            return local.loadUserByUserName(userName);
        }
        var remote = SpringUtil.getBean(LoadUserByRpc.class);
        if (!remote.select()) {
            throw new EasyException("not determine user load rule please check!");
        }
        return remote.loadUserByUserName(userName);
    }

    public static ISecurityEasy4jUser getUserByUserId(long userId) {
        return null;
    }

    /**
     * 为 Simple 认证按请求登录名查找固定账号，不向数据库或远程账号源回退。
     *
     * @param request 待登录的请求，缺少登录名时拒绝
     * @return 命中的固定账号副本，没有匹配项时为空
     */
    public static ISecurityEasy4jUser getSimpleUser(ISecurityEasy4jUser request) {
        var loader = SpringUtil.getBean(LoadUserByDb.class);
        return loader instanceof FixedAccounts accounts ? accounts.loadUserByUserName(request) : null;
    }
}
