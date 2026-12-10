package example.rpc;

import easy4j.infra.rpc.integrated.spring.annotations.RpcService;

/**
 * 订单查询示例，提供稳定成功的 Easy4j 二进制调用基线。
 */
@RpcService(serviceName = "order-demo")
public class OrderDemo implements OrderDemoApi {
    /**
     * 返回指定订单的演示状态。
     *
     * @param orderId 已生成的演示订单号
     * @return 带订单号的状态描述
     */
    @Override
    public String status(int orderId) {
        return "已确认 " + orderId;
    }
}

/**
 * 订单演示的 RPC 契约。
 */
interface OrderDemoApi {
    /**
     * 查询订单状态。
     *
     * @param orderId 已生成的演示订单号
     * @return 当前状态
     */
    String status(int orderId);
}
