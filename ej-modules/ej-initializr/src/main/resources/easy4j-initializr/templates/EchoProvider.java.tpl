package {{package}}.service.impl;

import {{package}}.api.EchoService;
import org.apache.dubbo.config.annotation.DubboService;

/**
 * 提供无状态回显服务，由 Dubbo 负责发布和下线。
 */
@DubboService
public class EchoProvider implements EchoService {

    /**
     * 直接返回调用参数，不保存请求数据。
     *
     * @param message 请求文本
     * @return 原始文本
     */
    @Override
    public String echo(String message) {
        return message;
    }
}
