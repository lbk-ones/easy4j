package easy4j.infra.common.utils.servletmvc;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Target(value = {ElementType.METHOD,ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface UMapping {


    /**
     * 路径按段匹配，可用 {name} 捕获单个路径段。
     */
    String url() default "";

    /**
     * 匹配请求方法。省略时匹配 MethodType 声明的所有 HTTP 方法。
     */
    MethodType method() default MethodType.ANY;

    /**
     * 返回content-type 默认 json
     */
    MimeType returnContentType() default MimeType.APPLICATION_JSON;



}
