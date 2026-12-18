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

import io.github.lbkones.base.properties.EjSysProperties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.RedisServerCommands;

import java.util.Map;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 验证 Redis 采样的区间计数、进程重启和权限回退。
 */
class RedisMonitorServiceTest {
    /**
     * Redis 进程重启或 INFO 被拒绝时，曲线中对应增量缺失，PING 仍独立可用。
     */
    @Test
    void resetsCounterBaselineAfterRedisRestartAndKeepsPingWhenInfoFails() {
        RedisConnectionFactory factory = mock();
        RedisConnection connection = mock();
        RedisServerCommands server = mock();
        when(factory.getConnection()).thenReturn(connection);
        when(connection.ping()).thenReturn("PONG");
        when(connection.serverCommands()).thenReturn(server);
        when(server.info()).thenReturn(info("first", 100, 10, 5), info("first", 115, 13, 6),
                info("second", 7, 1, 1)).thenThrow(new IllegalStateException("INFO denied"));
        BeanFactory beans = new StaticListableBeanFactory(Map.of("redis", factory));
        var clock = new AtomicLong(200_000L);
        var settings = new EjSysProperties();
        settings.setRedisEnable(true);
        settings.getConsole().setEnabled(true);
        try (var monitor = new RedisMonitorService(beans.getBeanProvider(RedisConnectionFactory.class), settings, clock::get)) {
            for (int point = 0; point < 4; point++) {
                monitor.sampleNative();
                clock.addAndGet(15_000L);
            }
            var report = monitor.report(15, null);
            assertFalse(report.instanceTrend().get(0).values().containsKey("hitRatio"));
            assertEquals(0.75, report.instanceTrend().get(1).values().get("hitRatio"));
            assertFalse(report.instanceTrend().get(2).values().containsKey("hitRatio"));
            assertEquals("infoUnavailable", report.node().status());
            assertNotNull(report.node().latencyMillis());
            assertTrue(report.node().info().isEmpty());
            verify(connection, times(4)).close();
        }
    }

    /**
     * 创建一次可比较的 INFO 快照，同时放入用于验证字段白名单的非公开值。
     *
     * @param runId Redis 进程标识
     * @param uptime 运行秒数
     * @param hits 累计命中数
     * @param misses 累计未命中数
     * @return 模拟的 INFO 返回值
     */
    private static Properties info(String runId, int uptime, int hits, int misses) {
        var properties = new Properties();
        properties.setProperty("run_id", runId);
        properties.setProperty("uptime_in_seconds", Integer.toString(uptime));
        properties.setProperty("keyspace_hits", Integer.toString(hits));
        properties.setProperty("keyspace_misses", Integer.toString(misses));
        properties.setProperty("config_file", "hidden");
        return properties;
    }
}
