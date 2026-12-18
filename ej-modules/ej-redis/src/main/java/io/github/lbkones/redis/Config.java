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
package io.github.lbkones.redis;

import io.github.lbkones.common.module.ModuleBoolean;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.context.api.cache.RedisEasy4jCache;
import io.github.lbkones.context.api.idempotent.Easy4jIdempotentStorage;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.serializer.GenericJacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.StringRedisSerializer;

import java.time.Duration;

/**
 * 为当前应用装配 Redis 模板、缓存和幂等存储。共享的连接工厂由 Spring 管理。
 *
 * @author bokun.li
 * @date 2025-05
 */
@Configuration(proxyBeanMethods = false)
@ModuleBoolean(SysConstant.EASY4J_REDIS_ENABLE)
public class Config {

    @Bean
    public CustomRedisson customRedisson() {
        return new CustomRedisson();
    }

    /**
     * 用同一套 Jackson 3 规则处理普通值和 Hash 值，不从缓存内容推断 Java 类型。
     *
     * @param redisConnectionFactory 容器持有的连接工厂
     * @return 已配置键值编码的 Redis 模板
     */
    @Bean(name = SysConstant.REDIS_TEMPLATE_BEAN)
    public RedisTemplate<String, Object> redisTemplate(RedisConnectionFactory redisConnectionFactory) {
        RedisTemplate<String, Object> template = new RedisTemplate<>();
        template.setConnectionFactory(redisConnectionFactory);
        var keys = new StringRedisSerializer();
        var values = new GenericJacksonJsonRedisSerializer(JacksonUtil.getMapper());
        template.setKeySerializer(keys);
        template.setHashKeySerializer(keys);
        template.setValueSerializer(values);
        template.setHashValueSerializer(values);
        /*
         * 工厂方法也可被独立的 Redis 客户端调用，没有 Bean 生命周期回调时同样需要就绪。
         */
        template.afterPropertiesSet();
        return template;
    }

    @Bean("redisIdempotentStorage")
    public Easy4jIdempotentStorage redisIdempotentStorage() {
        return new RedisEasy4jIdempotentStorage();
    }


    @Bean
    RedisStartRunner redisStartRunner() {
        return new RedisStartRunner();
    }


    /**
     * 创建普通 Redis 缓存。
     *
     * @param redisTemplate Easy4j 配置的 Redis 模板
     * @return 默认有效期为三十分钟的普通缓存
     */
    public RedisEasy4jCache redisEasy4jCache(RedisTemplate<String, Object> redisTemplate) {
        return new RedisEasy4jCacheImpl("redis-easy4j-cache-impl", redisTemplate, Duration.ofMinutes(30L));
    }

    /**
     * 将普通 Redis 缓存登记到当前应用的采集器。
     *
     * @param redisTemplate Easy4j 配置的 Redis 模板
     * @param monitoring 当前应用的可选监控服务
     * @return 已装配的普通缓存
     */
    @Bean("redisEasy4jCache")
    RedisEasy4jCache monitoredRedisEasy4jCache(RedisTemplate<String, Object> redisTemplate,
                                              ObjectProvider<RedisMonitorService> monitoring) {
        var cache = redisEasy4jCache(redisTemplate);
        if (cache instanceof RedisEasy4jCacheImpl instrumented) {
            instrumented.bindMonitor(monitoring.getIfUnique());
        }
        return cache;
    }
}
