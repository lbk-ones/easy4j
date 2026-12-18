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
package io.github.lbkones.scache;

import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.module.ModuleBoolean;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.common.utils.json.JacksonUtil;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.DependsOn;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.GenericJacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext;
import org.springframework.data.redis.serializer.StringRedisSerializer;

import java.time.Duration;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 为当前应用配置 Redis 共享缓存与独立的 Caffeine 本地缓存。
 *
 * @author bokun.li
 * @date 2025/6/12
 */
@EnableCaching
@Configuration
public class Config {


    /**
     * 为不同区域设置有效期，使用与 RedisTemplate 相同的无类型标记 JSON 值。
     *
     * @param connectionFactory Spring 管理的连接工厂
     * @return 禁止缓存空值的共享缓存管理器
     */
    @Bean(SysConstant.REDIS_CACHE_MANAGER)
    @DependsOn(SysConstant.REDIS_CONNECTION_FACTORY)
    @Primary
    @ModuleBoolean(SysConstant.EASY4J_REDIS_ENABLE)
    public CacheManager redisCacheManager(RedisConnectionFactory connectionFactory) {
        var values = new GenericJacksonJsonRedisSerializer(JacksonUtil.getMapper());
        RedisCacheConfiguration defaultConfig = RedisCacheConfiguration.defaultCacheConfig()
                .computePrefixWith(cacheName -> cacheName + SP.COLON)
                .serializeKeysWith(RedisSerializationContext.SerializationPair.fromSerializer(new StringRedisSerializer()))
                .serializeValuesWith(RedisSerializationContext.SerializationPair.fromSerializer(values))
                .disableCachingNullValues();

        /*
         * 普通区域与会话区域分开配置，调整会话过期时间不影响普通缓存。
         */
        Map<String, RedisCacheConfiguration> cacheConfigurations = new HashMap<>();
        cacheConfigurations.put(SysConstant.PARAM_PREFIX, defaultConfig.entryTtl(Duration.ofMinutes(20)));
        long seconds = Easy4j.getEjSysProperties().getSauth().getSessionExpireTimeSeconds();
        cacheConfigurations.put(SysConstant.PARAM_PREFIX_SESSION, defaultConfig.entryTtl(Duration.ofSeconds(seconds)));

        return RedisCacheManager.builder(connectionFactory)
                .withInitialCacheConfigurations(cacheConfigurations)
                .cacheDefaults(defaultConfig)
                .build();
    }

    // Caffeine 缓存管理器
    @Bean(SysConstant.CAFFEINE_CACHE_MANAGER)
    public CacheManager caffeineCacheManager() {
        CaffeineCacheManager cacheManager = new CaffeineCacheManager();

        // 配置 Caffeine 缓存
        cacheManager.setCaffeine(Caffeine.newBuilder()
                .maximumSize(1000)
                .expireAfterWrite(10, TimeUnit.MINUTES)
                .recordStats());

        // 设置缓存区域
        cacheManager.setCacheNames(Arrays.asList("localCache", "sessionCache"));

        return cacheManager;
    }

    // 自定义缓存解析器，根据缓存名称选择缓存管理器
//    @Bean
//    public CacheResolver cacheResolver(CacheManager redisCacheManager) {
//        return new CustomCacheResolver(
//                redisCacheManager,
//                caffeineCacheManager()
//        );
//    }

//    @Bean
//    @DependsOn("redissonCacheManager")
//    public RedisEasy4jCache redisEasy4jCache(@Qualifier("redissonCacheManager") CacheManager redisCacheManager) {
//        return new RedisEasy4jCacheImpl(redisCacheManager);
//    }

}
