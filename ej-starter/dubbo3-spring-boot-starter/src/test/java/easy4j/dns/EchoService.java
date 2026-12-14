package easy4j.dns;

import easy4j.infra.common.header.EasyResult;

/**
 * 双进程测试共享的版本化契约。正常响应必须来自提供端的远程配置。
 */
public interface EchoService {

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
