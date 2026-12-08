package easy4j.infra.common.utils.servletmvc;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 将请求属性绑定到控制器方法参数。
 */
@Target({ElementType.PARAMETER, ElementType.FIELD})
@Retention(RetentionPolicy.RUNTIME)
public @interface UAttr {

    /**
     * 属性名称。省略时需要使用 -parameters 保留 Java 参数名。
     */
    String value() default "";

    /**
     * 是否要求属性存在。基本类型参数始终要求有值。
     */
    boolean required() default false;
}
