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

import io.github.lbkones.base.properties.SauthProperties.FixedAccount;
import io.github.lbkones.pure.bean.BeanUtil;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.sauth.domain.ISecurityEasy4jUser;
import io.github.lbkones.sauth.domain.SecurityUser;
import io.github.lbkones.sauth.encryption.IPwdEncryptionService;
import io.github.lbkones.sauth.encryption.PwdEncryptionService;

import java.util.List;
import java.util.Map;

/**
 * 非租户认证服务端的固定账号加载器。每个容器启动时建立只读索引，只保留账号模板和加盐摘要。
 * 登录和令牌鉴权共用该索引，未命中时直接拒绝，不再访问用户表。
 */
public final class FixedAccounts implements LoadUserByDb {
    private final Map<String, SecurityUser> users;

    /**
     * 按配置提供的规范登录名和显示名建立账号索引，为每个账号单独生成密码摘要。
     * 校验失败时仅报告配置位置，避免泄露凭据。
     *
     * @param accounts 以零为起点连续配置的账号列表
     * @param passwords 与登录校验使用同一实现的摘要服务
     * @throws IllegalStateException 账号缺失、名称重复或密码未配置
     */
    public FixedAccounts(List<FixedAccount> accounts, IPwdEncryptionService passwords) {
        if (ListTs.isEmpty(accounts)) {
            throw new IllegalStateException("easy4j.sauth.accounts 至少需要一个账号");
        }
        Map<String, SecurityUser> index = MapUtil.newHashMap();
        for (int i = 0; i < accounts.size(); i++) {
            var entry = accounts.get(i);
            String key = "easy4j.sauth.accounts[" + i + "]";
            String username = entry == null ? null : entry.getUsername();
            String password = entry == null ? null : entry.getPassword();
            /*
             * Spring 已展开环境变量。保留口令中的空白和美元符号，拒绝未解析的占位符。
             */
            if (StrUtil.hasBlank(username, password) || username.contains("${") || password.contains("${")) {
                throw new IllegalStateException("请检查 " + key + " 的用户名和密码");
            }
            if (index.containsKey(username)) {
                throw new IllegalStateException(key + " 的用户名重复");
            }
            var user = SecurityUser.of(null, username, entry.getUsernameCn());
            user.setPwdSalt(PwdEncryptionService.newSalt());
            user.setPassword(passwords.encrypt(password, user));
            index.put(username, user);
        }
        users = Map.copyOf(index);
    }

    /**
     * 按登录名精确查找。令牌、租户和扩展属性只属于本次请求，不能写回共享模板。
     *
     * @param request 携带登录名的请求，允许为空
     * @return 独立的用户副本，登录名为空或不存在时返回空
     */
    @Override
    public SecurityUser loadUserByUserName(ISecurityEasy4jUser request) {
        if (request == null || request.getUsername() == null) {
            return null;
        }
        var template = users.get(request.getUsername());
        if (template == null) {
            return null;
        }
        var user = BeanUtil.copyProperties(template, SecurityUser.class);
        user.setExtMap(MapUtil.newHashMap());
        return user;
    }
}
