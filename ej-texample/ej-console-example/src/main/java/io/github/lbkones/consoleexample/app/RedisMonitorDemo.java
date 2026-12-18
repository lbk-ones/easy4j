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
package io.github.lbkones.consoleexample.app;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.context.api.cache.RedisEasy4jCache;
import io.github.lbkones.redis.RedisCacheWithFallback;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.system.SysConstant;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 为控制台生成真实 Redis 读写和回源流量。
 * 独立权限示例以外的配置组启用该组件，单线程轮询保证每次故障演示按顺序执行。
 */
@Component
@Profile("!sauth-demo")
final class RedisMonitorDemo implements ApplicationRunner {
    private static final Logger LOG = LoggerFactory.getLogger(RedisMonitorDemo.class);
    private static final String PREFIX = "console-example:redis-demo";
    private static final String PRODUCT_KEY = PREFIX + ":product:42";
    private static final String INVENTORY_PREFIX = PREFIX + ":inventory";
    private static final String FAULT_KEY = SysConstant.PARAM_PREFIX + ":" + INVENTORY_PREFIX + ":fault";
    private static final String LOAD_RESULT = "AVAILABLE";
    private static final int FIRST_FAILURE_ROUND = 8;
    private static final int FAILURE_CYCLE = 60;
    private final ScheduledExecutorService executor =
            Easy4jThreads.newSingleThreadScheduledExecutor("console-redis-demo-", true);
    private final ApplicationContext context;
    private final RedisEasy4jCache products;
    private final RedisCacheWithFallback<String> orders;
    private final RedisCacheWithFallback<String> inventory;
    private long round;

    /**
     * 使用应用已有的普通缓存和模板构造两套独立的降级缓存。
     *
     * @param context 当前示例的 Spring 上下文，用于绑定后台线程
     * @param products 默认普通 Redis 缓存
     * @param template Easy4j 配置的 Redis 模板
     */
    RedisMonitorDemo(ApplicationContext context, RedisEasy4jCache products,
                     @Qualifier(SysConstant.REDIS_TEMPLATE_BEAN) RedisTemplate<String, Object> template) {
        this.context = context;
        this.products = products;
        this.orders = new RedisCacheWithFallback<>(template,
                key -> key.equals("missing") ? List.of() : List.of(loadProduct()),
                key -> key, PREFIX + ":orders", Duration.ofSeconds(12));
        this.inventory = new RedisCacheWithFallback<>(template, key -> loadProduct(),
                key -> key, INVENTORY_PREFIX, Duration.ofSeconds(20));
    }

    /**
     * 容器完成启动后，每秒执行一次演示。
     *
     * @param args Spring Boot 传入的启动参数
     */
    @Override
    public void run(ApplicationArguments args) {
        executor.scheduleWithFixedDelay(this::sample, 0, 1, TimeUnit.SECONDS);
    }

    /**
     * 在所属应用上下文中依次生成普通缓存、空结果与降级查询观测。
     */
    private void sample() {
        try (var scope = Easy4j.useApplicationContext(context)) {
            long cycle = round++;
            exerciseProducts(cycle);
            exerciseOrders(cycle);
            exerciseInventory(cycle);
        } catch (RuntimeException failure) {
            /*
             * 单轮失败后继续调度。临时关闭 Redis 时，后续轮次仍可演示回源和恢复。
             */
            LOG.debug("Redis 演示本轮执行失败，下一轮继续", failure);
        }
    }

    /**
     * 使用固定业务键反复读取，每六轮主动失效一次，产生新的加载和回填。
     *
     * @param cycle 从零开始的演示轮次
     */
    private void exerciseProducts(long cycle) {
        try {
            if (cycle % 6 == 0) {
                products.evict(PRODUCT_KEY);
            }
            products.get(PRODUCT_KEY, RedisMonitorDemo::loadProduct);
            products.get(PRODUCT_KEY);
        } catch (RuntimeException failure) {
            /*
             * 普通缓存读取失败时仍让后面的降级缓存执行真实回源。
             */
            LOG.debug("普通缓存暂不可用", failure);
        }
    }

    /**
     * 每轮同时读取有结果和无结果的订单，每四轮用一次强制刷新区分回源原因。
     *
     * @param cycle 从零开始的演示轮次
     */
    private void exerciseOrders(long cycle) {
        orders.get("normal");
        orders.get("missing");
        if (cycle % 4 == 0) {
            orders.setForceFlush(true);
            try {
                orders.get("normal");
            } finally {
                orders.setForceFlush(false);
            }
        }
    }

    /**
     * 对演示专用键短暂制造 Redis 类型错误，演示五次失败后的熔断及三十秒后的探测。
     * 故障键有独立 TTL，其他库存数据继续使用正常缓存键。
     *
     * @param cycle 从零开始的演示轮次
     */
    private void exerciseInventory(long cycle) {
        if (cycle % FAILURE_CYCLE == FIRST_FAILURE_ROUND) {
            try {
                inventory.saveHashWithExpireLua(FAULT_KEY, "demo", "wrong-type", 6L);
                for (int index = 0; index < 5; index++) {
                    inventory.get("fault");
                }
            } catch (RuntimeException failure) {
                /*
                 * Redis 已关闭时无法准备演示故障键，下面的业务读取仍会回源。
                 */
                LOG.debug("演示故障键暂不可写入", failure);
            }
        }
        inventory.get("snapshot");
    }

    /**
     * 模拟带短暂延迟的数据源查询，用于在控制台展示可见的加载耗时。
     *
     * @return 演示商品状态
     * @throws IllegalStateException 应用关闭并中断数据源查询时抛出
     */
    private static String loadProduct() {
        try {
            TimeUnit.MILLISECONDS.sleep(18);
            return LOAD_RESULT;
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("演示查询已中断", failure);
        }
    }

    /**
     * 随示例应用停止流量线程，Redis 演示键按各自的有效期清除。
     */
    @PreDestroy
    void stop() {
        executor.shutdownNow();
    }
}
