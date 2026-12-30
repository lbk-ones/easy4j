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
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.bean.BeanUtil;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.pure.collection.SetUtil;
import io.github.lbkones.pure.crypto.HMac;
import io.github.lbkones.pure.crypto.HmacAlgorithm;
import io.github.lbkones.pure.crypto.KeyUtil;
import io.github.lbkones.pure.crypto.SecureUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.sauth.domain.ISecurityEasy4jUser;
import io.github.lbkones.sauth.domain.SecurityUser;
import io.github.lbkones.sauth.encryption.IPwdEncryptionService;
import io.github.lbkones.sauth.encryption.PwdEncryptionService;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.core.env.Environment;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ConcurrentMap;

/**
 * 非租户认证服务端的固定账号加载器。登录和令牌鉴权共用应用内的凭据索引，
 * 从所属应用的配置读取账号变更，不订阅配置中心，也不回退到用户表。
 * 索引只缓存模板和摘要，随容器释放。并发查询各自返回独立的用户副本。
 */
public final class FixedAccounts implements LoadUserByDb {
    private final Environment environment;
    private final IPwdEncryptionService passwords;
    private final HMac passwordTags = SecureUtil.hmacSha256(
            KeyUtil.generateKey(HmacAlgorithm.HmacSHA256.getValue()).getEncoded());
    private final ConcurrentMap<String, CachedAccount> users = MapUtil.newConcurrentMap();

    /**
     * 缓存账号模板和仅在本加载器内有效的配置口令标记，发布后不再修改。
     * 标记只用于判断是否需要重新派生摘要，登录校验始终由应用的密码服务完成。
     *
     * @param template 不含请求状态的账号模板
     * @param passwordTag 使用本实例随机密钥计算的配置口令标记
     */
    private record CachedAccount(SecurityUser template, byte[] passwordTag) {
    }

    /**
     * 按给定列表建立静态索引，供未绑定应用环境的调用方使用。
     *
     * @param accounts 以零为起点连续配置的账号列表
     * @param passwords 与登录校验使用同一实现的摘要服务
     * @throws IllegalStateException 账号缺失、名称重复或密码未配置
     */
    public FixedAccounts(List<FixedAccount> accounts, IPwdEncryptionService passwords) {
        this(accounts, passwords, null);
    }

    /**
     * 校验启动配置并保存应用环境。后续查询只读取该环境，其他应用的同名账号不会参与匹配。
     *
     * @param accounts 从零连续配置的非空账号列表
     * @param passwords 与认证过程相同的密码服务
     * @param environment 当前应用环境，为空时始终使用启动快照
     * @throws IllegalStateException 账号缺失、名称重复或密码未配置
     */
    public FixedAccounts(List<FixedAccount> accounts, IPwdEncryptionService passwords, Environment environment) {
        this.environment = environment;
        this.passwords = passwords;
        if (ListTs.isEmpty(accounts)) {
            throw new IllegalStateException("easy4j.sauth.accounts 至少需要一个账号");
        }
        for (int i = 0; i < accounts.size(); i++) {
            var entry = accounts.get(i);
            String key = "easy4j.sauth.accounts[" + i + "]";
            if (!valid(entry)) {
                throw new IllegalStateException("请检查 " + key + " 的用户名和密码");
            }
            if (users.containsKey(entry.getUsername())) {
                throw new IllegalStateException(key + " 的用户名重复");
            }
            users.put(entry.getUsername(), createAccount(entry, passwordTags.digest(entry.getPassword())));
        }
    }

    /**
     * 启动和动态读取使用相同的凭据规则，拒绝未解析的占位符，保留口令中的空白和美元符号。
     *
     * @param entry 绑定后的账号，允许为空
     * @return 用户名和密码均可用于认证时为真
     */
    private static boolean valid(FixedAccount entry) {
        return entry != null && !StrUtil.hasBlank(entry.getUsername(), entry.getPassword())
                && !entry.getUsername().contains("${") && !entry.getPassword().contains("${");
    }

    /**
     * 仅为首次出现或口令改变的账号生成独立的盐和密码摘要，不在索引中保存配置明文。
     *
     * @param entry 已通过校验的账号
     * @param tag 当前口令的配置变更标记
     * @return 不含请求上下文的账号模板和变更标记
     */
    private CachedAccount createAccount(FixedAccount entry, byte[] tag) {
        var user = SecurityUser.of(null, entry.getUsername(), entry.getUsernameCn());
        user.setEnabled(!entry.isDisabled());
        user.setPwdSalt(PwdEncryptionService.newSalt());
        user.setPassword(passwords.encrypt(entry.getPassword(), user));
        return new CachedAccount(user, tag);
    }

    /**
     * 按登录名精确查找。未命中时核对最新列表，命中时也要检查禁用状态和凭据。
     * 禁用账号交由统一认证流程返回禁用提示，令牌和扩展属性只属于本次请求。
     *
     * @param request 携带登录名的请求，允许为空
     * @return 独立的用户副本，登录名为空、未配置或无法唯一匹配时返回空
     * @throws BindException 当前账号配置无法绑定时拒绝请求，不沿用旧凭据
     */
    @Override
    public SecurityUser loadUserByUserName(ISecurityEasy4jUser request) {
        if (request == null || StrUtil.isBlank(request.getUsername())) {
            return null;
        }
        String username = request.getUsername();
        var cached = users.get(username);
        FixedAccount match = null;
        if (environment != null) {
            /*
             * Spring 按配置源整体覆盖列表。一次查询只使用同一份绑定结果，按用户名匹配，
             * 避免列表调序后把另一账号的禁用状态或口令带入本次请求。
             */
            var settings = Easy4j.getSauthPropertiesFromEnv(environment);
            if (!settings.useFixedAccounts()) return null;
            var accounts = settings.getAccounts();
            for (var entry : accounts) {
                if (entry == null || !username.equals(entry.getUsername())) continue;
                if (match != null) return null;
                match = entry;
            }
            if (!valid(match)) return null;
            byte[] tag = passwordTags.digest(match.getPassword());
            if (cached == null || !Arrays.equals(cached.passwordTag(), tag)) {
                cached = refresh(match, tag, accounts);
            }
        }
        if (cached == null) {
            return null;
        }
        var user = BeanUtil.copyProperties(cached.template(), SecurityUser.class);
        if (match != null) {
            user.setUsernameCn(match.getUsernameCn());
            user.setEnabled(!match.isDisabled());
        }
        user.setExtMap(MapUtil.newHashMap());
        return user;
    }

    /**
     * 在同一账号首次被并发请求时仅派生一次摘要。增加索引项时清理已移除的账号，
     * 让缓存大小随配置列表变化，未配置的登录名不占用缓存。
     *
     * @param match 当前请求唯一命中的账号
     * @param tag 与配置口令对应的变更标记
     * @param accounts 本次绑定的完整列表
     * @return 与本次配置口令匹配的账号模板
     */
    private CachedAccount refresh(FixedAccount match, byte[] tag, List<FixedAccount> accounts) {
        if (!users.containsKey(match.getUsername())) {
            var names = SetUtil.<String>newHashSet();
            for (var entry : accounts) {
                if (entry != null) names.add(entry.getUsername());
            }
            users.keySet().retainAll(names);
        }
        return users.compute(match.getUsername(), (name, current) ->
                current != null && Arrays.equals(current.passwordTag(), tag) ? current : createAccount(match, tag));
    }
}
