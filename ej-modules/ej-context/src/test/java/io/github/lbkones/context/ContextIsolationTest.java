package io.github.lbkones.context;

import com.alibaba.ttl.TtlRunnable;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.pure.concurrent.Easy4jThreads;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.event.ContextRefreshedEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证进程内多容器注册、线程身份传递与异常清理的边界。
 * 每个测试持有独立的组件表，结束时清除当前测试线程的数据。
 */
class ContextIsolationTest {

    private final Easy4jContext context = new SingleEasy4J4jContext();

    /**
     * 即使断言失败也不将当前身份留给复用同一线程的后续用例。
     */
    @AfterEach
    void clear() {
        context.clearHash();
    }

    /**
     * 自定义名称冲突时禁止留下另一类型的默认名，调用方也不能通过数组修改类型索引。
     */
    @Test
    void registrationIsAtomicAndNamesAreDefensive() {
        context.register("item", "first");
        assertThrows(EasyException.class, () -> context.register("item", 42));
        assertTrue(context.getMapOfType(Integer.class).isEmpty());
        assertThrows(EasyException.class, () -> context.get("integer"));
        context.getNamesOfType(String.class)[0] = "changed";
        assertArrayEquals(new String[]{"string"}, context.getNamesOfType(String.class));
        assertEquals("first", context.get(String.class));
    }

    /**
     * 内容相同的实例应独立计数，同一实例的别名只计一次，类型默认名称可消除歧义。
     */
    @Test
    void namedInstancesRetainIdentityAndOrder() {
        List<String> first = new ArrayList<>();
        List<String> second = new ArrayList<>();
        context.register("one", first);
        assertSame(first, context.get(List.class));
        context.register("two", second);
        assertThrows(EasyException.class, () -> context.get(List.class));
        context.register("list", second);
        assertSame(second, context.get(List.class));
        assertSame(first, context.get(ArrayList.class));
        assertArrayEquals(new String[]{"arrayList", "two"}, context.getNamesOfType(List.class));
        assertSame(second, context.getMapOfType(List.class).get("two"));
    }

    /**
     * 父子容器声明同名服务时各自注册一次，重复刷新和冒泡事件不得再次注册。
     */
    @Test
    void refreshBelongsToOneContainer() {
        AtomicInteger count = new AtomicInteger();
        try (var parent = new AnnotationConfigApplicationContext();
             var child = new AnnotationConfigApplicationContext()) {
            child.setParent(parent);
            for (var app : List.of(parent, child)) {
                app.register(Config.class);
                app.registerBean(AutoRegisterContext.class, () -> registry -> {
                    count.incrementAndGet();
                    registry.register("owner", app);
                });
                app.refresh();
                app.publishEvent(new ContextRefreshedEvent(app));
            }
            assertSame(parent, parent.getBean(Easy4jContext.class).get("owner"));
            assertSame(child, child.getBean(Easy4jContext.class).get("owner"));
            assertEquals(2, count.get());
        }
    }

    /**
     * 子线程继承两层缓存，修改或删除时不能改动父线程身份。
     * TTL 回放结束后还应恢复执行线程原来的值。
     *
     * @throws Exception 子线程执行失败或超时
     */
    @Test
    void childrenAndCapturedTasksHaveIndependentGroups() throws Exception {
        context.registerThreadHash("auth", "user", "parent");
        FutureTask<Void> child = new FutureTask<>(() -> {
            assertEquals("parent", context.getThreadHashValue("auth", "user").orElseThrow());
            context.registerThreadHash("auth", "user", "child");
            context.registerThreadHash("auth", "extra", true);
            return null;
        });
        Easy4jThreads.startThread(child, "context-child", true);
        child.get(5, TimeUnit.SECONDS);
        assertEquals("parent", context.getThreadHashValue("auth", "user").orElseThrow());
        assertTrue(context.getThreadHashValue("auth", "extra").isEmpty());
        Runnable captured = TtlRunnable.get(() -> {
            assertEquals("parent", context.getThreadHashValue("auth", "user").orElseThrow());
            context.registerThreadHash("auth", "user", null);
            assertTrue(context.getThreadHash("auth").isEmpty());
        });
        context.registerThreadHash("auth", "user", "worker");
        captured.run();
        assertEquals("worker", context.getThreadHashValue("auth", "user").orElseThrow());
    }

    /**
     * 嵌套调用抛出异常后逐层恢复身份，清除最后一项时撤销整个分组。
     */
    @Test
    void isolatedRestoresEachCaller() {
        context.registerThreadHash("auth", "user", "first");
        ThreadEasy4jContext.isolated(() -> {
            assertTrue(context.getThreadHash("auth").isEmpty());
            context.registerThreadHash("auth", "user", "second");
            assertThrows(IllegalStateException.class, () -> ThreadEasy4jContext.isolated(() -> {
                context.registerThreadHash("auth", "user", "third");
                throw new IllegalStateException();
            }));
            assertEquals("second", context.getThreadHashValue("auth", "user").orElseThrow());
            return null;
        });
        assertEquals("first", context.getThreadHashValue("auth", "user").orElseThrow());
        context.clearThreadHash("auth", "user");
        assertTrue(context.getThreadHash("auth").isEmpty());
    }
}
