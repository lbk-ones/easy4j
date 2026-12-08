package easy4j.infra.common.utils.servletmvc;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 将现有会话的属性绑定到控制器方法参数。
 */
@Target({ElementType.PARAMETER, ElementType.FIELD})
@Retention(RetentionPolicy.RUNTIME)
public @interface USession {

    /**
     * 属性名称。省略时需要使用 -parameters 保留 Java 参数名。
     */
    String value() default "";

    /**
     * 是否要求现有会话中包含该属性。基本类型参数始终要求有值。
     */
    boolean required() default false;
}
