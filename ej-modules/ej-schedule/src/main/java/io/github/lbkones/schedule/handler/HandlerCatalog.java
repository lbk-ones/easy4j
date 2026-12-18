package io.github.lbkones.schedule.handler;

import io.github.lbkones.schedule.Easy4jTaskHandler;
import io.github.lbkones.schedule.ScheduleConstants;
import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.pure.text.StrUtil;
import org.springframework.aop.support.AopUtils;
import org.springframework.context.ApplicationContext;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * 保存当前容器已扫描的业务处理器。启动时校验名称和签名，完成后只读，
 * 执行端不能根据网络传入的名称加载任意类或方法。
 */
public final class HandlerCatalog {

    private final Map<String, TaskHandler> handlers = new HashMap<>();

    /**
     * 解析容器内的处理器，方法调用通过 Spring 代理保留切面。
     *
     * @param application 当前应用容器
     * @param types 去重后的处理器声明类型
     * @throws IllegalArgumentException 名称重复、类未实现接口或方法签名非法
     */
    public HandlerCatalog(ApplicationContext application, Collection<Class<?>> types) {
        for (Class<?> type : types) {
            Object bean = application.getBean(type);
            Easy4jTaskHandler annotation = type.getAnnotation(Easy4jTaskHandler.class);
            if (annotation != null) {
                if (!(bean instanceof TaskHandler handler)) {
                    throw new IllegalArgumentException("类处理器必须实现 TaskHandler " + type.getName());
                }
                add(annotation, handler);
            }
            for (Method method : type.getDeclaredMethods()) {
                Easy4jTaskHandler tag = method.getAnnotation(Easy4jTaskHandler.class);
                if (tag == null || method.isBridge() || method.isSynthetic()) {
                    continue;
                }
                if (method.getParameterCount() > 1 || (method.getParameterCount() == 1
                        && method.getParameterTypes()[0] != TaskContext.class)) {
                    throw new IllegalArgumentException("处理器只允许无参或一个 TaskContext 参数 " + method);
                }
                Method target = ReflectUtil.setAccessible(AopUtils.selectInvocableMethod(method, bean.getClass()));
                add(tag, task -> {
                    try {
                        if (target.getParameterCount() == 0) {
                            /*
                             * 无参入口无法区分各片，拒绝执行以免把整批业务重复运行多次。
                             */
                            if (task.getShardCount() > 1) {
                                throw new IllegalArgumentException("分片处理器必须接收 TaskContext " + method);
                            }
                            target.invoke(bean);
                        } else {
                            target.invoke(bean, task);
                        }
                    } catch (InvocationTargetException failure) {
                        if (failure.getCause() instanceof Exception cause) {
                            throw cause;
                        }
                        throw failure;
                    }
                });
            }
        }
    }

    /**
     * 校验处理器名称，避免同一节点内相同名称的路由受扫描顺序影响。
     *
     * @param tag 类或方法上的声明
     * @param handler 已绑定到容器实例的执行入口
     * @throws IllegalArgumentException 名称为空、过长或重复
     */
    private void add(Easy4jTaskHandler tag, TaskHandler handler) {
        String name = tag.value().trim();
        if (StrUtil.isBlank(name) || name.length() > ScheduleConstants.MAX_HANDLER_LENGTH
                || handlers.putIfAbsent(name, handler) != null) {
            throw new IllegalArgumentException("任务处理器名称无效或重复 [" + name + "]");
        }
    }

    /**
     * 返回可用于注册心跳的业务名称。
     *
     * @return 名称的不可变快照
     */
    public Set<String> names() {
        return Set.copyOf(handlers.keySet());
    }

    /**
     * 查询本机执行入口，不存在时由中心或节点决定如何处理。
     *
     * @param name 区分大小写的处理器名
     * @return 匹配的处理器，缺省时返回空
     */
    public TaskHandler find(String name) {
        return handlers.get(name);
    }
}
