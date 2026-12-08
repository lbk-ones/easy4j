package easy4j.infra.common.utils.servletmvc;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 按控制器方法参数的类型解析 JSON 请求体。
 */
@Target({ElementType.PARAMETER, ElementType.FIELD})
@Retention(RetentionPolicy.RUNTIME)
public @interface UBody {

    /**
     * 是否要求非空的 JSON 请求体。
     */
    boolean required() default false;
}
