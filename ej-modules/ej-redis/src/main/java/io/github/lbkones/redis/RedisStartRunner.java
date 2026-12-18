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

import io.github.lbkones.pure.core.LogUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;

import jakarta.annotation.Resource;


@Slf4j
public class RedisStartRunner implements CommandLineRunner {

    @Resource
    RedisTemplate<String, String> redisTemplate;

    @Override
    public void run(String... args) throws Exception {
        isRedisAvailable();
    }

    public void isRedisAvailable() {
        RedisConnection connection = null;
        try {
            log.info(LogUtil.compact("check redis"));
            // 获取Redis连接
            RedisConnectionFactory connectionFactory = redisTemplate.getConnectionFactory();
            if (connectionFactory == null) {
                System.err.println("无法获取Redis连接工厂");
                return;
            }

            connection = connectionFactory.getConnection();

            // 执行PING命令
            String response = connection.ping();

            // 根据PING命令的响应判断Redis是否正常
            log.info(LogUtil.compact("redis server return " + response));
            log.info(LogUtil.compact("redis server reachable"));

        } catch (Exception e) {
            log.error("检测Redis服务时出错: " + e.getMessage());
        } finally {
            // 确保释放连接
            if (connection != null) {
                connection.close();
            }
        }
    }
}
