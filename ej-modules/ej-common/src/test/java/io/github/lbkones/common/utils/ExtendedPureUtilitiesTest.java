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
package io.github.lbkones.common.utils;

import io.github.lbkones.pure.collection.ArrayUtil;
import io.github.lbkones.pure.core.Assert;
import io.github.lbkones.pure.time.DateUtil;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.bean.LambdaUtil;
import io.github.lbkones.pure.time.LocalDateTimeUtil;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import io.github.lbkones.pure.concurrent.NamedThreadFactory;
import io.github.lbkones.pure.net.NetUtil;
import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.pure.bean.SFunction;
import io.github.lbkones.pure.spring.SpringUtil;
import io.github.lbkones.pure.time.SystemClock;
import io.github.lbkones.pure.system.SystemUtil;
import io.github.lbkones.pure.collection.TupleUtil;
import io.github.lbkones.pure.collection.WeakKeyValueConcurrentMap;
import io.github.lbkones.pure.jdbc.Wrapper;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

import java.lang.ref.Reference;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 通过公开入口验证新增工具，覆盖日期时区、Spring 生命周期及弱引用缓存的并发边界。
 */
class ExtendedPureUtilitiesTest {

    /**
     * 验证同一日期的计算随指定时区的夏令时调整，且日期文本按明确格式解析。
     */
    @Test
    void calculatesDayBoundariesInExplicitZones() {
        ZoneId zone = ZoneId.of("America/New_York");
        Date noon = Date.from(Instant.parse("2024-03-10T16:00:00Z"));
        Date start = DateUtil.beginOfDay(noon, zone);
        Date end = DateUtil.endOfDay(noon, zone);
        assertThat(Duration.between(start.toInstant(), end.toInstant()).plusMillis(1)).isEqualTo(Duration.ofHours(23));
        assertThat(DateUtil.format(noon, "yyyy-MM-dd HH:mm:ss", zone)).isEqualTo("2024-03-10 12:00:00");
        assertThat(LocalDateTimeUtil.parse("2024-02-29 16:20:00")).isEqualTo(LocalDateTime.of(2024, 2, 29, 16, 20));
        assertThat(LocalDateTimeUtil.parseDate("2024/02/29", "uuuu/MM/dd")).isEqualTo(LocalDate.of(2024, 2, 29));
        assertThatThrownBy(() -> DateUtil.parse("2023-02-29")).isInstanceOf(DateTimeParseException.class);
    }

    /**
     * 验证 Spring 注册、属性读取、按类型取值和关闭后清理。
     */
    @Test
    void accessesSpringOnlyWhileContextIsRegistered() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(
                    new MapPropertySource("test-properties", Map.of("test.extended", "active")));
            context.register(SpringUtil.class);
            context.registerBean("sample", String.class, () -> "test-bean");
            context.refresh();
            assertThat(SpringUtil.getApplicationContext()).isSameAs(context);
            assertThat(SpringUtil.getBean("sample", String.class)).isEqualTo("test-bean");
            assertThat(SpringUtil.getBeansOfType(String.class)).containsEntry("sample", "test-bean");
            assertThat(SpringUtil.getProperty("test.extended")).isEqualTo("active");
        }
        assertThat(SpringUtil.getApplicationContext()).isNull();
        assertThatThrownBy(() -> SpringUtil.getBean(String.class)).isInstanceOf(IllegalStateException.class);
    }

    /**
     * 验证可变参数保留类型，元组保护成员数组，断言失败时才格式化。
     */
    @Test
    void handlesArraysTuplesAndAssertions() {
        assertThat(ArrayUtil.addAll(new String[]{"a"}, null, new String[]{"b"})).containsExactly("a", "b");
        assertThat(ArrayUtil.<Number>addAll(new Integer[]{1}, new Double[]{2.5})).containsExactly(1, 2.5);
        assertThat(ArrayUtil.append(new String[]{"a"}, "b", "c")).containsExactly("a", "b", "c");
        assertThat(ArrayUtil.get(new int[]{7, 8}, -1)).isEqualTo(8);
        Object[] input = {"name", null};
        TupleUtil.Tuple tuple = TupleUtil.of(input);
        input[0] = "changed";
        assertThat(tuple.toList()).containsExactly("name", null);
        assertThat(tuple).isEqualTo(TupleUtil.of("name", null));
        assertThatThrownBy(() -> tuple.toList().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThat(Assert.notBlank("data", "名称不能为空")).isEqualTo("data");
        assertThatThrownBy(() -> Assert.notEmpty(new int[0], "参数 {} 为空", "values"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("values");
    }

    /**
     * 验证 SQL 限定标识符和 IPv4 边界运算不会将特殊字符或地址溢出当成正常输入。
     */
    @Test
    void quotesIdentifiersAndValidatesIpv4Ranges() {
        Wrapper wrapper = new Wrapper('[', ']');
        assertThat(wrapper.wrap("schema.[with.dot].*")).isEqualTo("[schema].[with.dot].*");
        assertThat(wrapper.wrap("a]b")).isEqualTo("[a]]b]");
        assertThat(wrapper.wrap("[a]]b]")).isEqualTo("[a]]b]");
        assertThatThrownBy(() -> wrapper.wrap("[broken]]")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> wrapper.wrap("schema..table")).isInstanceOf(IllegalArgumentException.class);
        assertThat(NetUtil.ipv4ToLong("255.255.255.255")).isEqualTo(0xffff_ffffL);
        assertThat(NetUtil.longToIpv4(0xffff_ffffL)).isEqualTo("255.255.255.255");
        assertThat(NetUtil.isInRange("192.0.2.7", "192.0.2.0/28")).isTrue();
        assertThat(NetUtil.isInRange("192.0.2.16", "192.0.2.0/28")).isFalse();
        assertThat(NetUtil.isInRange("192.0.2.16", "0.0.0.0/0")).isTrue();
        assertThat(NetUtil.isIpv4("256.1.2.3")).isFalse();
    }

    /**
     * 验证 JavaBean 方法引用和线程工厂的公开行为，以及读到的 JVM 运行信息。
     */
    @Test
    void resolvesLambdaAndCreatesNamedThreads() {
        SFunction<Bean, String> reference = Bean::getURL;
        assertThat(LambdaUtil.getFieldName(reference)).isEqualTo("URL");
        assertThat(LambdaUtil.getMethodName(reference)).isEqualTo("getURL");
        assertThatThrownBy(() -> LambdaUtil.getFieldName((Bean bean) -> bean.getURL() + "!"))
                .isInstanceOf(IllegalArgumentException.class);
        NamedThreadFactory factory = new NamedThreadFactory("utility-test-", true);
        Thread first = factory.newThread(() -> {});
        Thread second = factory.newThread(() -> {});
        assertThat(first.getName()).startsWith("utility-test-").endsWith("-1");
        assertThat(second.getName()).endsWith("-2");
        assertThat(first.getState()).isEqualTo(Thread.State.NEW);
        assertThat(first.isDaemon()).isTrue();
        long before = System.currentTimeMillis();
        assertThat(SystemClock.now()).isBetween(before, System.currentTimeMillis());
        assertThat(SystemUtil.getCurrentPID()).isEqualTo(ProcessHandle.current().pid());
        assertThat(SystemUtil.getOsInfo().name()).isNotBlank();
    }

    /**
     * 验证默认工厂在支持的 JVM 上遵循虚拟线程开关，显式平台工厂始终保留线程组与守护属性。
     * 两种线程均应使用配置的异常处理器，同一前缀下的多个工厂也应生成不同名称。
     *
     * @throws ReflectiveOperationException 在支持虚拟线程的 JVM 上读取线程类型失败
     */
    @Test
    void namedFactoryFollowsTheJvmSwitchAndSupportsExplicitPlatformThreads() throws ReflectiveOperationException {
        ThreadGroup group = Thread.currentThread().getThreadGroup();
        Thread.UncaughtExceptionHandler handler = (thread, failure) -> {};
        var adaptive = new NamedThreadFactory("named-", group, false, handler);
        Thread first = adaptive.newThread(() -> {});
        Thread second = adaptive.newThread(() -> {});
        Thread platform = NamedThreadFactory.platform("named-", group, false, handler).newThread(() -> {});

        assertThat(first.getName()).startsWith("named-").endsWith("-1");
        assertThat(second.getName()).endsWith("-2");
        assertThat(platform.getName()).startsWith("named-").endsWith("-1").isNotEqualTo(first.getName());
        assertThat(first.getUncaughtExceptionHandler()).isSameAs(handler);
        assertThat(platform.getUncaughtExceptionHandler()).isSameAs(handler);
        assertThat(platform.getClass()).isEqualTo(Thread.class);
        assertThat(platform.getThreadGroup()).isSameAs(group);
        assertThat(platform.isDaemon()).isFalse();
        if (Easy4jThreads.isNotSupportVirtual()) {
            assertThat(first.getClass()).isEqualTo(Thread.class);
            assertThat(first.getThreadGroup()).isSameAs(group);
            assertThat(first.isDaemon()).isFalse();
        } else {
            assertThat((Boolean) Thread.class.getMethod("isVirtual").invoke(first)).isTrue();
            assertThat(first.isDaemon()).isTrue();
        }
    }

    /**
     * 验证同键并发计算只生效一次，以及已替换的值被清理后仍保留新映射。
     *
     * @throws Exception 测试线程发送或等待失败时抛出
     */
    @Test
    void keepsNewWeakValueWhenOldReferenceIsEnqueued() throws Exception {
        WeakKeyValueConcurrentMap<String, Object> map = new WeakKeyValueConcurrentMap<>();
        String key = new String("cache");
        Object oldValue = new Object();
        Object newValue = new Object();
        AtomicInteger computes = new AtomicInteger();
        ExecutorService workers = Easy4jThreads.newFixedThreadPool(2, "weak-map-test-");
        try {
            Callable<Object> lookup = () -> map.computeIfAbsent(key, ignored -> {
                computes.incrementAndGet();
                return oldValue;
            });
            List<Future<Object>> results = workers.invokeAll(List.of(lookup, lookup, lookup, lookup));
            for (Future<Object> result : results) {
                assertThat(result.get()).isSameAs(oldValue);
            }
            assertThat(computes).hasValue(1);

            /*
             * 显式入队旧值引用，复现旧值回收通知迟于替换的顺序，避免依赖 JVM 回收时机。
             */
            Map<?, ?> backing = (Map<?, ?>) ReflectUtil.getFieldValue(map, "data");
            Reference<?> stale = (Reference<?>) backing.values().iterator().next();
            assertThat(map.replace(key, oldValue, newValue)).isTrue();
            stale.clear();
            stale.enqueue();
            assertThat(map.get(new String("cache"))).isSameAs(newValue);
            assertThat(map.entrySet().remove(Map.entry(key, newValue))).isTrue();
            assertThat(map).isEmpty();

            map.put(key, oldValue);
            Reference<?> expiredKey = (Reference<?>) backing.keySet().iterator().next();
            expiredKey.clear();
            expiredKey.enqueue();
            assertThat(map).isEmpty();
        } finally {
            workers.shutdownNow();
            Reference.reachabilityFence(key);
            Reference.reachabilityFence(newValue);
            Reference.reachabilityFence(oldValue);
        }
    }

    /**
     * 提供包含标准 JavaBean 缩写的测试对象。
     */
    private static final class Bean {
        /**
         * 返回用于验证 getter 名称解析的文本。
         *
         * @return 地址文本
         */
        private String getURL() {
            return "example";
        }
    }
}
