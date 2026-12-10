package example.rpc;

import easy4j.infra.rpc.integrated.spring.annotations.RpcService;

/**
 * 支付 RPC 示例，提供混合成功和失败的 HTTP 调用序列。
 */
@RpcService(serviceName = "payment-demo")
public class PaymentDemo implements PaymentDemoApi {
    /**
     * 模拟支付状态查询，周期性产生服务端调用异常。
     *
     * @param sequence 本次演示交易号
     * @return 演示支付状态
     * @throws IllegalStateException 演示拒绝条件命中
     */
    @Override
    public String check(int sequence) {
        if (sequence % 7 == 0) {
            throw new IllegalStateException("演示支付未通过审核");
        }
        return "已支付";
    }
}

/**
 * 支付演示的 RPC 契约。
 */
interface PaymentDemoApi {
    /**
     * 查询演示支付状态。
     *
     * @param sequence 演示交易号
     * @return 当前支付状态
     */
    String check(int sequence);
}
