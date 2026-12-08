package easy4j.infra.common.utils.servletmvc;

public enum MethodType {

    POST,
    GET,
    PUT,
    DELETE,
    OPTIONS,
    PATCH,
    /**
     * 仅用于映射，匹配枚举中声明的所有 HTTP 方法。
     */
    ANY
}
