package easy4j.infra.common.utils.servletmvc;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 将 URL 模板中捕获的路径段绑定到控制器方法参数。
 */
@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.RUNTIME)
public @interface UPath {

    /**
     * 名称。省略时使用 Java 方法参数名。
     */
    String value() default "";
}
