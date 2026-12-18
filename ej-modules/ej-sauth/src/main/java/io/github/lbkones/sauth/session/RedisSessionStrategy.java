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

import io.github.lbkones.pure.core.LogUtil;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.sauth.domain.SecuritySession;
import jakarta.annotation.Resource;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.BeanFactoryAware;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;

/**
 * 通过所属应用的指定 Redis 缓存管理器读写认证会话，连接由管理器持有并释放。
 *
 * @author bokun.li
 * @date 2025-05
 */
public class RedisSessionStrategy extends AbstractSessionStrategy implements BeanFactoryAware {

    @Resource(name = SysConstant.REDIS_CACHE_MANAGER)
    CacheManager cacheManager;

    /**
     * 在 AOT 工厂只声明会话接口时补齐 Redis 管理器，已有的资源注入保持不变。
     *
     * @param factory 当前应用的 Bean 工厂
     */
    @Override
    public void setBeanFactory(BeanFactory factory) {
        /*
         * 保持显式资源名约束。未配置专用管理器时应在启动期失败，避免误用其他缓存。
         */
        if (cacheManager == null) {
            cacheManager = factory.getBean(SysConstant.REDIS_CACHE_MANAGER, CacheManager.class);
        }
    }

    @Override
    public SecuritySession getSession(String token) {

        Cache cache = cacheManager.getCache(SysConstant.PARAM_PREFIX_SESSION);
        assert cache != null;
        Cache.ValueWrapper valueWrapper = cache.get(token);
        if (valueWrapper == null) {
            return null;
        }
        Object o = valueWrapper.get();
        if (o == null) return null;
        return JacksonUtil.toObject(JacksonUtil.toJson(o), SecuritySession.class);
    }

    @Override
    public SecuritySession saveSession(SecuritySession securitySession) {
        if (null == securitySession) {
            Easy4j.error(LogUtil.compact("securitySession is null"));
            return null;
        }
        String shaToken = securitySession.getShaToken();
        Cache cache = cacheManager.getCache(SysConstant.PARAM_PREFIX_SESSION);
        assert cache != null;
        cache.put(shaToken, securitySession);
        return securitySession;
    }

    @Override
    public void deleteSession(String token) {
        Cache cache = cacheManager.getCache(SysConstant.PARAM_PREFIX_SESSION);
        assert cache != null;
        cache.evict(token);
    }


}
