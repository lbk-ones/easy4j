package easy4j.infra.common.utils.servletmvc;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 从请求 Cookie 读取值并绑定到控制器方法参数。
 */
@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.RUNTIME)
public @interface UCookie {

    /**
     * 名称。省略时使用 Java 方法参数名。
     */
    String value() default "";

    /**
     * 是否要求该 Cookie 存在。基本类型参数始终要求有值。
     */
    boolean required() default false;
}
