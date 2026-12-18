package io.github.lbkones.dubbo3starter.dns;

import io.github.lbkones.common.header.EasyResult;

/**
 * 双进程测试共享的版本化契约。正常响应必须来自提供端的远程配置。
 */
public interface EchoService {

    /**
     * 通过相同契约核对两个协议的远端版本、中文参数和长整数精度。
     *
     * @param label 消费端写入的测试标记
     * @param id 超出 JavaScript 安全整数范围的标识
     * @return 提供端实际运行的 Spring Boot 版本、原标记与十进制标识
     */
    String runtime(String label, long id);

    /**
     * 读取提供方当前生效的配置。
     *
     * @return 应用值或回退的公共值
     */
    String echo();

    /**
     * 触发服务端业务异常，验证错误映射和消费端处理。
     *
     * @return 契约声明的业务结果
     */
    EasyResult<String> fail();
}
