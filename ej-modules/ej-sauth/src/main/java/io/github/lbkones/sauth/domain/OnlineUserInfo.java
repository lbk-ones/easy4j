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
package io.github.lbkones.sauth.domain;

import io.github.lbkones.pure.core.LogUtil;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.spring.SpringUtil;
import com.fasterxml.jackson.annotation.JsonIgnore;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.sauth.context.SecurityContext;
import io.github.lbkones.sauth.core.loadauthority.LoadAuthorityApi;
import io.github.lbkones.sauth.core.loaduser.LoadUserApi;
import io.github.lbkones.sauth.core.loaduser.LoadUserBy;
import io.github.lbkones.sauth.session.SessionStrategy;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.RedisTemplate;

import java.util.Set;
import io.github.lbkones.sauth.rbac.RbacService;

/**
 * 组合当前请求的用户、会话和授权信息。每个实例保存已加载的权限，
 * 租户模式下重新校验成员关系，普通模式下可复用请求和 Redis 中的授权记录。
 *
 * @author bokun.li
 * @date 2025-07-26
 */
@Data
@Slf4j
public class OnlineUserInfo {

    public static final String REDIS_KEY_PREFIX_AUTHORITY = "user:authority:";
    public static final String REDIS_KEY_PREFIX_AUTHORITY_KEY = SysConstant.PARAM_PREFIX + SP.COLON + "user:authority";

    ISecurityEasy4jSession session;

    ISecurityEasy4jUser user;

    Set<SecurityAuthority> authorityList;

    @JsonIgnore
    public final static Handler handler = new Handler();

    public OnlineUserInfo() {
    }

    public OnlineUserInfo(ISecurityEasy4jSession session) {
        this.session = session;
    }

    public OnlineUserInfo(ISecurityEasy4jUser user) {
        this.user = user;
    }

    public OnlineUserInfo(ISecurityEasy4jSession session, ISecurityEasy4jUser user) {
        this.session = session;
        this.user = user;
    }

    public String getUserName() {
        if (null != user) {
            return user.getUsername();
        }
        return "";
    }

    public String getUserNameCn() {
        if (null != user) {
            return user.getUsernameCn();
        }
        return "";
    }

    /**
     * 加载当前身份的权限。租户授权每次由已验证的成员关系解析，外部实现沿用其缓存策略。
     *
     * @param username 经过身份验证的用户名
     */
    public synchronized void handlerAuthorityList(String username) {
        /*
         * 租户授权和缓存判断共用本次查询的认证配置，避免配置刷新时混用两种策略。
         */
        var settings = Easy4j.getSauthProperties();
        if (settings.isRbacEnabled()) {
            var rbac = Easy4j.currentApplicationContext().getBean(RbacService.class);
            this.authorityList = rbac.authorities(user.getUserId(), user.getTenantId());
            return;
        }
        if (ListTs.isNotEmpty(this.authorityList)) {
            return;
        }
        SecurityContext context = handler.getSecurityContext();
        Set<SecurityAuthority> authority = context.getAuthority(username);
        if (null != authority) {
            this.authorityList = authority;
            return;
        }
        username = getUsername(username);
        boolean redisEnable = Easy4j.getProperty(SysConstant.EASY4J_REDIS_ENABLE, boolean.class);
        if (redisEnable && settings.isCacheAuthority()) {
            try {
                Object bean = SpringUtil.getBean(SysConstant.REDIS_TEMPLATE_BEAN);
                if (bean != null) {
                    RedisTemplate<String, Object> redisTemplate = (RedisTemplate<String, Object>) bean;
                    HashOperations<String, String, Object> hp = redisTemplate.opsForHash();
                    Object o1 = hp.get(REDIS_KEY_PREFIX_AUTHORITY_KEY, username);
                    if (null != o1) {
                        this.authorityList = JacksonUtil.toSet(JacksonUtil.toJson(o1), SecurityAuthority.class);
                        /*
                         * 空的缓存记录沿用未命中时的重新加载规则，允许授权变更及时生效。
                         */
                        if (ListTs.isEmpty(this.authorityList)) {
                            Set<SecurityAuthority> authorityList1 = LoadAuthorityApi.getAuthorityList(username);
                            hp.put(REDIS_KEY_PREFIX_AUTHORITY_KEY, username, authorityList1);
                            this.authorityList = authorityList1;
                        }
                    } else {
                        Set<SecurityAuthority> authorityList1 = LoadAuthorityApi.getAuthorityList(username);
                        hp.put(REDIS_KEY_PREFIX_AUTHORITY_KEY, username, authorityList1);
                        this.authorityList = authorityList1;
                    }
                }
            } catch (Throwable e) {
                if (log.isErrorEnabled()) {
                    log.error(LogUtil.compact(REDIS_KEY_PREFIX_AUTHORITY_KEY + " redis is error " + e.getMessage() + " so now use degrade methods!"));
                }
                /*
                 * 保留 Redis 不可用时直接从原有授权来源读取的降级路径。
                 */
                this.authorityList = LoadAuthorityApi.getAuthorityList(username);
            }
        } else {
            this.authorityList = LoadAuthorityApi.getAuthorityList(username);
        }
        context.setAuthority(username, this.authorityList);
    }

    /**
     * 开启 Redis 权限缓存时清除所有用户的缓存，清理失败仅记录日志。
     */
    public void clearAllAuthorityList() {
        boolean redisEnable = Easy4j.getProperty(SysConstant.EASY4J_REDIS_ENABLE, boolean.class);
        if (redisEnable && Easy4j.getSauthProperties().isCacheAuthority()) {
            try {
                Object bean = SpringUtil.getBean(SysConstant.REDIS_TEMPLATE_BEAN);
                if (bean != null) {
                    RedisTemplate<String, Object> redisTemplate = (RedisTemplate<String, Object>) bean;
                    HashOperations<String, String, Object> hp = redisTemplate.opsForHash();
                    hp.delete(REDIS_KEY_PREFIX_AUTHORITY_KEY);
                }
            } catch (Exception e) {
                if (log.isErrorEnabled()) {
                    log.error(LogUtil.compact("clearAuthorityList exception because redis is error: " + e.getMessage()));
                }
            }
        }
    }

    /**
     * 开启 Redis 权限缓存时清除指定用户的缓存，清理失败仅记录日志。
     *
     * @param key 权限缓存中的用户标识，为空白时跳过清理
     */
    public void clearAuthorityList(String key) {
        if (StrUtil.isBlank(key)) return;
        boolean redisEnable = Easy4j.getProperty(SysConstant.EASY4J_REDIS_ENABLE, boolean.class);
        if (redisEnable && Easy4j.getSauthProperties().isCacheAuthority()) {
            try {
                Object bean = SpringUtil.getBean(SysConstant.REDIS_TEMPLATE_BEAN);
                if (bean != null) {
                    RedisTemplate<String, Object> redisTemplate = (RedisTemplate<String, Object>) bean;
                    HashOperations<String, String, Object> hp = redisTemplate.opsForHash();
                    hp.delete(REDIS_KEY_PREFIX_AUTHORITY_KEY,key);
                }
            } catch (Exception e) {
                if (log.isErrorEnabled()) {
                    log.error(LogUtil.compact("clearAuthorityList exception because redis is error: " + e.getMessage()));
                }
            }
        }
    }


    private String getUsername(String username) {
        if (StrUtil.isBlank(username)) {
            if (user != null) {
                username = user.getUsername();
            }
            if (StrUtil.isBlank(username) && session != null) {
                username = session.getUsername();
            }
        }
        return username;
    }

    // session获取
    public void handlerSession(String username) {
        if (session == null || !session.isValid()) {
            username = getUsername(username);
            this.session = handler.getSessionStrategy().getSessionByUserName(username);
        }
    }

    public void handlerUserInfo(ISecurityEasy4jUser reqUser) {
        if (user == null) {
            this.user = handler.getOnlineUserInfoByUserName(reqUser);
        }
    }


    /**
     * 按调用时的容器加载会话和账号，静态入口不持有应用级会话或上下文。
     */
    public static class Handler {

        /**
         * 在访问会话时解析实际的存储。
         *
         * @return 当前应用的会话策略
         */
        public SessionStrategy getSessionStrategy() {
            return SpringUtil.getBean(SessionStrategy.class);
        }

        /**
         * 查询当前应用用于隔离请求身份的上下文。
         *
         * @return 当前应用的安全上下文
         */
        public SecurityContext getSecurityContext() {
            return SpringUtil.getBean(SecurityContext.class);
        }

        /**
         * 从当前容器按类型获取账号加载器。
         *
         * @return 应用选择的账号加载器
         */
        public LoadUserBy getLoadUserByUserName() {
            return SpringUtil.getBean(LoadUserBy.class);
        }

        /**
         * 根据用户ID查询用户信息
         *
         * @author bokun.li
         * @date 2025-07-26
         */
        public ISecurityEasy4jUser getOnlineUserInfoByUserId(long userId) {

            return LoadUserApi.getUserByUserId(userId);
        }

        /**
         * 根据用户名查询用户信息
         *
         * @author bokun.li
         * @date 2025-07-26
         */
        public ISecurityEasy4jUser getOnlineUserInfoByUserName(ISecurityEasy4jUser reqUser) {

            return LoadUserApi.getByUserName(reqUser);
        }


    }


}
