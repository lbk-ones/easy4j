package io.github.lbkones.schedule;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 声明可按业务名称调用的处理器。类需实现 TaskHandler，方法可无参或仅接收 TaskContext。
 * 扫描范围由 EnableEasy4jSchedule 决定，实例由 Spring 管理，处理器需支持并发调用。
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface Easy4jTaskHandler {

    /**
     * 指定任务分发使用的唯一标识，在一个节点内不可重复。
     *
     * @return 区分大小写的非空业务名称
     */
    String value();
}
