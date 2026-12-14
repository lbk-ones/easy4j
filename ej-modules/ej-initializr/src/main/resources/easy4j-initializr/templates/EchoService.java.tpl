package {{package}}.api;

/**
 * 演示可供消费者引用的 Dubbo 服务契约。
 */
public interface EchoService {

    /**
     * 回显请求以便验证远程调用。
     *
     * @param message 输入文本
     * @return 原始文本
     */
    String echo(String message);
}
