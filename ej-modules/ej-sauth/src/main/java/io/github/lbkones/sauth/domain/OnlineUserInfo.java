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
 * 在线信息、用户信息、权限信息组合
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

    private static SecurityContext context;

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
        if (Easy4j.getEjSysProperties().getSauth().isRbacEnabled()) {
            var rbac = Easy4j.currentApplicationContext().getBean(RbacService.class);
            this.authorityList = rbac.authorities(user.getUserId(), user.getTenantId());
            return;
        }
        if (ListTs.isNotEmpty(this.authorityList)) {
            return;
        }
        if (context == null) {
            context = SpringUtil.getBean(SecurityContext.class);
        }
        Set<SecurityAuthority> authority = context.getAuthority(username);
        if (null != authority) {
            this.authorityList = authority;
            return;
        }
        // 权限可以缓存一下
        username = getUsername(username);
        boolean redisEnable = Easy4j.getProperty(SysConstant.EASY4J_REDIS_ENABLE, boolean.class);
        boolean isCache = Easy4j.getEjSysProperties().getSauth().isCacheAuthority();
        if (redisEnable && isCache) {
            try {
                Object bean = SpringUtil.getBean(SysConstant.REDIS_TEMPLATE_BEAN);
                if (bean != null) {
                    RedisTemplate<String, Object> redisTemplate = (RedisTemplate<String, Object>) bean;
                    HashOperations<String, String, Object> hp = redisTemplate.opsForHash();
                    Object o1 = hp.get(REDIS_KEY_PREFIX_AUTHORITY_KEY, username);
                    if (null != o1) {
                        this.authorityList = JacksonUtil.toSet(JacksonUtil.toJson(o1), SecurityAuthority.class);
                        // 这里还是刷一下吧
                        if(ListTs.isEmpty(this.authorityList)){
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
                // degrade
                this.authorityList = LoadAuthorityApi.getAuthorityList(username);
            }
        } else {
            this.authorityList = LoadAuthorityApi.getAuthorityList(username);
        }
        context.setAuthority(username, this.authorityList);
    }

    /**
     * 清除所有权限缓存
     */
    public void clearAllAuthorityList() {
        boolean redisEnable = Easy4j.getProperty(SysConstant.EASY4J_REDIS_ENABLE, boolean.class);
        boolean isCache = Easy4j.getEjSysProperties().getSauth().isCacheAuthority();
        if (redisEnable && isCache) {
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

    public void clearAuthorityList(String key) {
        if(StrUtil.isBlank(key)) return;
        boolean redisEnable = Easy4j.getProperty(SysConstant.EASY4J_REDIS_ENABLE, boolean.class);
        boolean isCache = Easy4j.getEjSysProperties().getSauth().isCacheAuthority();
        if (redisEnable && isCache) {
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
     * 内部类进行处理
     * 如果当前是客户端，且用户信息应该在服务端查询
     * 如果当前就是服务端那就应该是直接查询数据库，这一次查询出来的用户信息缓存到当前线程去
     */
    public static class Handler {

        private volatile SessionStrategy sessionStrategy;
        private volatile SecurityContext securityContext;
        private volatile LoadUserBy loadUserByUserName;

        public SessionStrategy getSessionStrategy() {
            if (sessionStrategy == null) {
                synchronized (Handler.class) {
                    if (sessionStrategy == null) {
                        sessionStrategy = SpringUtil.getBean(SessionStrategy.class);
                    }
                }
            }
            return sessionStrategy;
        }

        public SecurityContext getSecurityContext() {
            if (securityContext == null) {
                synchronized (Handler.class) {
                    if (securityContext == null) {
                        securityContext = SpringUtil.getBean(SecurityContext.class);
                    }
                }
            }
            return securityContext;
        }

        public LoadUserBy getLoadUserByUserName() {
            if (loadUserByUserName == null) {
                synchronized (Handler.class) {
                    if (loadUserByUserName == null) {
                        loadUserByUserName = SpringUtil.getBean(LoadUserBy.class);
                    }
                }
            }
            return loadUserByUserName;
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
