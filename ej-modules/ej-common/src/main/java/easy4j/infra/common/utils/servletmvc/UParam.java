package easy4j.infra.common.utils.servletmvc;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 将查询或表单参数绑定到控制器方法参数，数组和集合可接收同名的多个值。
 */
@Target({ElementType.PARAMETER, ElementType.FIELD})
@Retention(RetentionPolicy.RUNTIME)
public @interface UParam {

    /**
     * 请求参数名。省略时使用 Java 方法参数名，由 -parameters 编译选项保留。
     */
    String value() default "";

    /**
     * 是否要求请求中提供该参数。基本类型参数始终要求有值。
     */
    boolean required() default false;
}
